// Traced child-process runners shared by the backend modules that run git.
// Run git only through these (git-exec.test.ts checks): in a worktree a Docker
// agent could write, they add the options that keep git from running anything
// the agent planted, give git the git dirs the worktree had before the agent
// ran, and refuse when the worktree no longer leads to them (see
// sandboxed-worktrees.ts). gh, which runs git there itself, gets the same git
// dirs and settings through its environment.

import {
  execFile,
  execFileSync as _execFileSync,
  spawn,
  type ChildProcess,
  type SpawnOptions,
} from 'child_process';
import { fileURLToPath } from 'url';
import { promisify } from 'util';
import { Worker } from 'worker_threads';
import { debug as logDebug } from '../log.js';
import { sandboxedGitRun, sandboxedToolEnv } from './sandboxed-worktrees.js';

// Starting a process is a blocking call on the thread that makes it, and on
// Windows it costs 0.5-1 s here (endpoint-security scanning). Run on the main
// thread, every git call froze input routing for that long. These helpers move
// the launch to worker threads and drop calls whose answer cannot have changed.

export interface ExecResult {
  stdout: string;
  stderr: string;
}

export type ExecFn = (cmd: string, args: string[], options?: unknown) => Promise<ExecResult>;

const POOL_SIZE = 4;

// Plain CommonJS, evaluated as the worker body so nothing has to be resolved
// from inside the asar archive.
const WORKER_SOURCE = `
const { parentPort } = require('node:worker_threads');
const { execFile } = require('node:child_process');
parentPort.on('message', ({ id, cmd, args, options }) => {
  const reply = (message) => parentPort.postMessage({ id, ...message });
  try {
    execFile(cmd, args, { windowsHide: true, ...options }, (error, stdout, stderr) => {
      if (!error) return reply({ stdout, stderr });
      reply({
        error: {
          message: error.message,
          code: error.code,
          killed: error.killed,
          signal: error.signal,
          cmd: error.cmd,
        },
        stdout,
        stderr,
      });
    });
  } catch (e) {
    reply({ error: { message: String((e && e.message) || e), code: e && e.code }, stdout: '', stderr: '' });
  }
});
`;

interface WireError {
  message: string;
  code?: string | number;
  killed?: boolean;
  signal?: string;
  cmd?: string;
}

interface WireReply {
  id: number;
  stdout?: string;
  stderr?: string;
  error?: WireError;
}

interface Pending {
  resolve: (result: ExecResult) => void;
  reject: (error: Error) => void;
}

interface Slot {
  worker: Worker;
  pending: Map<number, Pending>;
}

const slots: Slot[] = [];
let nextId = 1;

function failAll(slot: Slot, reason: Error): void {
  for (const pending of slot.pending.values()) pending.reject(reason);
  slot.pending.clear();
  const index = slots.indexOf(slot);
  if (index >= 0) slots.splice(index, 1);
}

function createSlot(): Slot {
  const worker = new Worker(WORKER_SOURCE, { eval: true });
  worker.unref();
  const slot: Slot = { worker, pending: new Map() };
  worker.on('message', (reply: WireReply) => {
    const pending = slot.pending.get(reply.id);
    if (!pending) return;
    slot.pending.delete(reply.id);
    if (!reply.error) {
      pending.resolve({ stdout: reply.stdout ?? '', stderr: reply.stderr ?? '' });
      return;
    }
    // Same shape `promisify(execFile)` rejects with, so callers keep reading
    // `code`, `stdout` and `stderr` from the error.
    pending.reject(
      Object.assign(new Error(reply.error.message), reply.error, {
        stdout: reply.stdout ?? '',
        stderr: reply.stderr ?? '',
      }),
    );
  });
  worker.on('error', (err: unknown) =>
    failAll(slot, err instanceof Error ? err : new Error(String(err))),
  );
  worker.on('exit', () => failAll(slot, new Error('git worker exited')));
  slots.push(slot);
  return slot;
}

function pickSlot(): Slot {
  const idle = slots.find((s) => s.pending.size === 0);
  if (idle) return idle;
  if (slots.length < POOL_SIZE) return createSlot();
  return slots.reduce((best, s) => (s.pending.size < best.pending.size ? s : best));
}

/** `execFile`, with the process launch done on a worker thread. */
export const execFileInWorker: ExecFn = (cmd, args, options) =>
  new Promise<ExecResult>((resolve, reject) => {
    const slot = pickSlot();
    const id = nextId++;
    slot.pending.set(id, { resolve, reject });
    try {
      slot.worker.postMessage({ id, cmd, args, options });
    } catch (err) {
      // Options that cannot be cloned (an AbortSignal, say) never reach the worker.
      slot.pending.delete(id);
      reject(err instanceof Error ? err : new Error(String(err)));
    }
  });

/** Ends the worker threads. Tests call this; the app lets them die with the process. */
export async function stopGitWorkers(): Promise<void> {
  await Promise.all(slots.splice(0).map((s) => s.worker.terminate()));
}

// --- Dropping calls that cannot have a new answer ---

const HEX40 = /^[0-9a-f]{40}$/;
/** `<sha>`, `^<sha>`, `<sha>..<sha>` and `<sha>...<sha>` — revisions that name only commit ids. */
const SHA_REVISION = /^\^?[0-9a-f]{40}(?:\.{2,3}[0-9a-f]{40})?$/;

/**
 * Whether git's answer depends only on commit ids, so it never changes. Commit
 * ancestry is fixed once a commit exists; a branch name, by contrast, moves.
 * Only the queries the diff-base logic repeats are listed.
 */
export function isImmutableGitQuery(args: string[]): boolean {
  const rest = args[0] === '-c' ? args.slice(2) : args;
  const [sub, ...params] = rest;
  const revisions = params.filter((p) => !p.startsWith('--'));
  const flags = params.filter((p) => p.startsWith('--'));
  if (revisions.length === 0 || !revisions.every((p) => SHA_REVISION.test(p) || HEX40.test(p))) {
    return false;
  }
  if (sub === 'merge-base') return flags.every((f) => f === '--is-ancestor' || f === '--octopus');
  if (sub === 'rev-list') {
    return (
      flags.length > 0 &&
      flags.every((f) => ['--count', '--no-merges', '--cherry-pick', '--right-only'].includes(f))
    );
  }
  return false;
}

/** Git subcommands that only read, so identical simultaneous calls can share one run. */
const READ_ONLY = new Set([
  'status',
  'rev-parse',
  'merge-base',
  'rev-list',
  'log',
  'reflog',
  'diff',
  'symbolic-ref',
  'for-each-ref',
  'cat-file',
  'ls-files',
  'show',
]);

function isReadOnly(args: string[]): boolean {
  const rest = [...args];
  while (rest[0] === '-c') rest.splice(0, 2);
  while (rest[0] === '--no-optional-locks') rest.shift();
  const sub = rest[0];
  // `symbolic-ref <name> <ref>` writes; a lone name (optionally `--short`) only reads.
  if (sub === 'symbolic-ref') return rest.slice(1).filter((a) => !a.startsWith('-')).length === 1;
  if (sub === 'reflog') return rest[1] === 'show';
  return sub !== undefined && READ_ONLY.has(sub);
}

const MEMO_LIMIT = 5000;

function cwdOf(options: unknown): string {
  const cwd = (options as { cwd?: unknown } | undefined)?.cwd;
  return typeof cwd === 'string' ? cwd : '';
}

/**
 * Wraps `run` for git: answers that depend only on commit ids are remembered
 * for the life of the process (a "no" from `--is-ancestor` included), and
 * identical read-only calls already running share one process.
 */
export function withGitMemo(run: ExecFn): ExecFn {
  const remembered = new Map<string, ExecResult | { exitOne: ExecResult }>();
  const inFlight = new Map<string, Promise<ExecResult>>();

  return (cmd, args, options) => {
    if (cmd !== 'git') return run(cmd, args, options);
    const key = `${cwdOf(options)}\0${args.join('\0')}`;

    if (isImmutableGitQuery(args)) {
      const hit = remembered.get(key);
      if (hit) {
        if ('exitOne' in hit) {
          return Promise.reject(
            Object.assign(new Error('Command failed'), { code: 1, ...hit.exitOne }),
          );
        }
        return Promise.resolve(hit);
      }
    }

    const shared = isReadOnly(args) ? inFlight.get(key) : undefined;
    if (shared) return shared;

    const call = run(cmd, args, options).then(
      (result) => {
        if (isImmutableGitQuery(args)) remember(key, result);
        return result;
      },
      (err: unknown) => {
        const e = err as { code?: unknown; stdout?: unknown; stderr?: unknown };
        // Exit status 1 is git's plain "no" for --is-ancestor; anything else may be transient.
        if (isImmutableGitQuery(args) && e.code === 1) {
          remember(key, {
            exitOne: {
              stdout: typeof e.stdout === 'string' ? e.stdout : '',
              stderr: typeof e.stderr === 'string' ? e.stderr : '',
            },
          });
        }
        throw err;
      },
    );

    if (isReadOnly(args)) {
      inFlight.set(key, call);
      const clear = (): void => {
        if (inFlight.get(key) === call) inFlight.delete(key);
      };
      call.then(clear, clear);
    }
    return call;
  };

  function remember(key: string, value: ExecResult | { exitOne: ExecResult }): void {
    if (remembered.size >= MEMO_LIMIT) {
      const oldest = remembered.keys().next().value;
      if (oldest !== undefined) remembered.delete(oldest);
    }
    remembered.set(key, value);
  }
}

/**
 * The exec used for git in the desktop app: worker-thread launches on Windows,
 * plus the memo. Anywhere else (unit tests, plain Node) `run` is returned as
 * given, so mocks of `child_process` keep working.
 */
export function createAppExec(run: ExecFn): ExecFn {
  if (!process.versions.electron) return run;
  return withGitMemo(process.platform === 'win32' ? execFileInWorker : run);
}

/**
 * `execFile` for the rest of the app (git, gh, docker, ...): on Windows the
 * process launch happens on a worker thread instead of freezing the main one.
 * Not for callers that need the child handle (stdin, streaming).
 */
const inProcessExec = promisify(execFile);

export const appExecFile: ExecFn = createAppExec(inProcessExec as unknown as ExecFn);

/** Windows git needs long-path support for deep worktree trees such as node_modules. */
function gitArgs(cmd: string, args: string[]): string[] {
  return cmd === 'git' && process.platform === 'win32'
    ? ['-c', 'core.longpaths=true', ...args]
    : args;
}

const _exec = appExecFile as unknown as typeof inProcessExec;

function execCwd(options: unknown): string | undefined {
  if (typeof options !== 'object' || options === null || !('cwd' in options)) return undefined;
  const { cwd } = options;
  if (typeof cwd === 'string') return cwd;
  return cwd instanceof URL ? fileURLToPath(cwd) : undefined;
}

/** The environment `options` set, or the app's when they set none. */
function envOf(options: unknown): NodeJS.ProcessEnv {
  const given: { env?: unknown } = typeof options === 'object' && options !== null ? options : {};
  return typeof given.env === 'object' && given.env !== null
    ? (given.env as NodeJS.ProcessEnv)
    : process.env;
}

/** `options` with `env` added to its environment, or to the app's when it sets none. */
function withEnv(options: unknown, env: Record<string, string>): object {
  const given = typeof options === 'object' && options !== null ? options : {};
  return { ...given, env: { ...envOf(options), ...env } };
}

/**
 * The arguments and options to run `cmd` with. A git command is traced (a
 * `debug` entry under category `git`, so verbose logs can reconstruct the
 * command stream) and hardened when it runs in a sandboxed worktree, as is the
 * git gh runs there; that may throw. On Windows git also gets long-path support.
 */
function prepare<O>(cmd: string, args: string[], options: O): [string[], O | object] {
  if (cmd === 'gh') {
    const env = sandboxedToolEnv(execCwd(options) ?? process.cwd(), envOf(options));
    return [args, env ? withEnv(options, env) : options];
  }
  if (cmd !== 'git') return [args, options];
  logDebug('git', args.join(' '));
  const run = sandboxedGitRun(args, execCwd(options));
  return [gitArgs('git', run.args), run.env ? withEnv(options, run.env) : options];
}

/** Run a command (git or any other `execFile` invocation); see `prepare`. */
export const exec: typeof _exec = ((cmd: string, args: string[], options?: unknown) => {
  let prepared: [string[], unknown];
  try {
    prepared = prepare(cmd, args, options);
  } catch (err) {
    // A rejection, not a throw: callers attach .catch() to the returned promise.
    return Promise.reject(err);
  }
  return (_exec as unknown as (...a: unknown[]) => unknown)(cmd, ...prepared);
}) as typeof _exec;

export const execFileSync: typeof _execFileSync = ((
  cmd: string,
  args: string[],
  options?: unknown,
) => {
  return (_execFileSync as unknown as (...a: unknown[]) => unknown)(
    cmd,
    ...prepare(cmd, args, options),
  );
}) as typeof _execFileSync;

/** Spawn git with streamed output, such as a push reporting its progress. */
export function spawnGit(args: string[], options: SpawnOptions): ChildProcess {
  const [finalArgs, finalOptions] = prepare('git', args, options);
  return spawn('git', finalArgs, finalOptions);
}

export const MAX_BUFFER = 10 * 1024 * 1024; // 10MB

/**
 * Environment additions for a git command that may reach a remote: the app
 * has no terminal to answer a prompt in, so the command fails instead of
 * hanging or popping a credential dialog. SSH_ASKPASS_REQUIRE stops ssh
 * popping a passphrase dialog without overriding the user's own ssh command
 * or config.
 */
export const NON_INTERACTIVE_ENV = {
  GIT_TERMINAL_PROMPT: '0',
  GCM_INTERACTIVE: 'never',
  SSH_ASKPASS_REQUIRE: 'never',
};

/**
 * `git diff` options for the plain unified patch the diff parsers read,
 * whatever the user's Git config says: `diff.noprefix` and
 * `diff.mnemonicPrefix` change the `a/` and `b/` path prefixes,
 * `color.ui = always` adds escape codes, `diff.external` (difftastic, for
 * one) replaces the patch altogether, and `diff.submodule` turns a submodule's
 * patch into a summary line or its files' own diffs. `pathPrefix` shows every
 * path under that directory, for a repo nested in a task's worktree.
 * (`diff.suppressBlankEmpty`, which has no option, is left to the parser.)
 */
export function plainPatchArgs(pathPrefix = ''): string[] {
  return [
    '--no-color',
    '--no-ext-diff',
    '--submodule=short',
    `--src-prefix=a/${pathPrefix}`,
    `--dst-prefix=b/${pathPrefix}`,
  ];
}
