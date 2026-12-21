// Task worktrees: creating and removing them, the symlinks and Claude sandbox
// files they get from the main checkout, the .git/info/exclude entries that
// keep those out of commits, and the per-worktree lock that serializes git
// operations on one worktree.

import fs from 'fs';
import path from 'path';
import { exec, execFileSync, MAX_BUFFER } from './git-exec.js';
import {
  detectRepoLockKey,
  findLocalBranchPrefixConflict,
  getCurrentBranchName,
} from './git-diff-base.js';
import { debug as logDebug, warn as logWarn } from '../log.js';
import { deferWorktreeRemoval } from './deferred-worktree-removals.js';
import { resolveGitCommonDirSync } from './git-refs.js';
import { WORKTREES_FOLDER, forgetSandboxedWorktree } from './sandboxed-worktrees.js';
import {
  appendGitInfoExcludeBlockAtPath,
  gitInfoExcludePath,
  normalizeExcludeLine,
  resolveGitInfoExcludePath,
  syncGitInfoExcludeEntriesAtPath,
} from './git-exclude.js';
import {
  findForeignOwnedEntries,
  foreignOwnedRemovalError,
  prepareTreeForRemoval,
  reclaimOwnership,
} from './worktree-cleanup.js';
import {
  ensureNodeModulesEntryLinks,
  isManagedNodeModules,
  linkNestedNodeModules,
  realpathOrNull,
} from './worktree-node-modules.js';
import { symlinkCrossPlatform, unlinkSymlinkCrossPlatform } from './symlink.js';
import {
  findWorktreeLockers,
  killWorktreeLockers,
  lockedRemovalError,
  partitionLockers,
} from './worktree-lockers.js';
import type { GitIgnoredEntry } from './shared-types.js';

const worktreeLocks = new Map<string, Promise<void>>();

const sandboxSetups = new Map<string, Promise<void>>();

const worktreeRemovals = new Map<string, Promise<void>>();

export function withWorktreeLock<T>(key: string, fn: () => Promise<T>): Promise<T> {
  const prev = worktreeLocks.get(key) ?? Promise.resolve();
  const next = prev.then(fn, fn);
  const voidNext = next.then(
    () => {},
    () => {},
  );
  worktreeLocks.set(key, voidNext);
  voidNext.then(() => {
    if (worktreeLocks.get(key) === voidNext) {
      worktreeLocks.delete(key);
    }
  });
  return next;
}

// --- Symlink candidates ---

const SYMLINK_CANDIDATES = [
  '.cursor',
  '.aider',
  '.copilot',
  '.codeium',
  '.continue',
  '.windsurf',
  '.env',
  'node_modules',
];

const DEFAULT_SYMLINK_CANDIDATES = new Set(SYMLINK_CANDIDATES);

/**
 * Entries inside `.claude/` that must NOT be seeded from the main repo's
 * `.claude/` into new worktrees (per-worktree-local state).
 */
// `steps.json` belonged to the retired Steps panel; old worktrees may still hold one.
// `worktrees` holds Claude Code's nested worktree checkouts. Their `.git` gitlink
// files survive the copy, so git commands in a seeded copy would write to the
// original worktree's index.
const CLAUDE_DIR_EXCLUDE = new Set(['plans', 'steps.json', 'worktrees']);

/**
 * Files Claude Code's sandbox (bwrap) read-only-binds on startup. They must
 * exist at the worktree path or the sandbox fails before Claude launches.
 */
const CLAUDE_REQUIRED_FILES = ['settings.json', 'settings.local.json'];

/** Content written for a missing sandbox settings file — and the "still a placeholder" check. */
const CLAUDE_SETTINGS_PLACEHOLDER = '{}\n';

const CLAUDE_SETTINGS_EXCLUDE_MARKER = '# parallel-code: claude settings placeholders';
const CLAUDE_SETTINGS_EXCLUDE_PATTERNS = CLAUDE_REQUIRED_FILES.map((file) => `/.claude/${file}`);

/**
 * Worktree-root filenames bwrap leaves behind as character-device placeholders
 * when it bind-mounts user-home dotfiles into the Claude Code sandbox. They
 * aren't project files and must not surface in `git status` / changed-files.
 * Mirrored into `.git/info/exclude` so the filter works on branches whose
 * committed `.gitignore` predates the fix. Patterns are root-anchored (`/`)
 * so a legitimate nested file with the same name (e.g. `subproj/.gitmodules`)
 * is still shown.
 */
const SANDBOX_EXCLUDE_PATTERNS = [
  '/.bash_profile',
  '/.bashrc',
  '/.gitconfig',
  '/.gitmodules',
  '/.mcp.json',
  '/.profile',
  '/.ripgreprc',
  '/.zprofile',
  '/.zshrc',
];

const INTERNAL_SYMLINK_EXCLUSIONS = new Set([
  '.claude',
  '.worktrees',
  ...SANDBOX_EXCLUDE_PATTERNS.map((pattern) => pattern.slice(1)),
]);

const SANDBOX_EXCLUDE_HEADER = '# parallel-code: sandbox bind-mount artifacts';

const seededSandboxExcludes = new Set<string>();

const WORKTREE_CONTAINER_EXCLUDE_HEADER = '# parallel-code: task worktree container';

const WORKTREE_CONTAINER_EXCLUDE = '/.worktrees/';

/**
 * Header written once per repo when symlink excludes are first added. Each
 * symlinked name is appended individually on subsequent calls so new names
 * added in later worktrees are also covered.
 */
const SYMLINK_EXCLUDE_HEADER = '# parallel-code: worktree symlinks';

/**
 * Single name-validation rule shared by the symlink producer
 * (`getSymlinkCandidates`) and consumer (`createWorktree`) — anything the
 * dialog can offer must be creatable, and anything creatable must pass here.
 * `..` is only rejected as a full name: as a substring (`foo..bar`) it is a
 * legal filename, not a traversal.
 */
export function isValidSymlinkName(name: string): boolean {
  if (name.length === 0 || name === '.' || name === '..') return false;
  if (name.includes('/') || name.includes('\\')) return false;
  // CR/LF would inject arbitrary rules when written to .git/info/exclude.
  if (name.includes('\n') || name.includes('\r')) return false;
  return true;
}

/** Escape a filename so it matches literally as a gitignore pattern. */
function escapeGitignoreLiteral(name: string): string {
  const escaped = name.replace(/[\\*?[\]]/g, '\\$&');
  const anchored = escaped.startsWith('!') || escaped.startsWith('#') ? `\\${escaped}` : escaped;
  // Gitignore strips unescaped trailing spaces — escape each so a name like
  // `foo ` matches itself instead of `foo`.
  return anchored.replace(/ +$/, (spaces) => '\\ '.repeat(spaces.length));
}

/** Whether the repo treats paths case-insensitively (macOS default). */
async function getCoreIgnoreCase(repoRoot: string): Promise<boolean> {
  try {
    // --bool normalizes yes/on/1 and case variants to true/false; an invalid
    // value exits non-zero and lands in the catch below.
    const { stdout } = await exec('git', ['config', '--bool', '--get', 'core.ignorecase'], {
      cwd: repoRoot,
    });
    return stdout.trim() === 'true';
  } catch {
    return false;
  }
}

/** Reserved/default names are all-lowercase; fold the candidate when the fs is case-insensitive. */
function isReservedSymlinkName(name: string, ignoreCase: boolean): boolean {
  return INTERNAL_SYMLINK_EXCLUSIONS.has(ignoreCase ? name.toLowerCase() : name);
}

function isDefaultSymlinkCandidate(name: string, ignoreCase: boolean): boolean {
  return DEFAULT_SYMLINK_CANDIDATES.has(ignoreCase ? name.toLowerCase() : name);
}

export function splitContentLines(content: string): string[] {
  if (content.length === 0) return [];
  const lines = content.split('\n');
  return content.endsWith('\n') ? lines.slice(0, -1) : lines;
}

/** True when something, even a dangling link, occupies `p`. */
function lexists(p: string): boolean {
  try {
    fs.lstatSync(p);
    return true;
  } catch {
    return false;
  }
}

function isLink(p: string): boolean {
  try {
    return fs.lstatSync(p).isSymbolicLink();
  } catch {
    return false;
  }
}

/** Whether the link at `link` resolves to `target`, the way the old seeding wrote them. */
function linksTo(link: string, target: string): boolean {
  try {
    const resolved = path.resolve(path.dirname(link), fs.readlinkSync(link));
    return resolved === target || safeRealpath(resolved) === safeRealpath(target);
  } catch {
    return false;
  }
}

export function safeRealpath(p: string): string {
  try {
    return fs.realpathSync(p);
  } catch {
    // A missing folder cannot be resolved; at least agree on separators, since
    // `git worktree list` prints forward slashes on Windows.
    return path.normalize(p);
  }
}

/**
 * Remove a worktree directory, trying progressively harder:
 * `git worktree remove` → direct removal (retried, because Docker Desktop's
 * VirtioFS bind-mount may still be releasing after the container exits) →
 * ownership reclaim for files a root container left behind.
 *
 * Throws with an actionable message when the leftovers need `sudo` to clear.
 */
async function forceRemoveWorktreeDir(repoRoot: string, worktreePath: string): Promise<void> {
  const key = safeRealpath(path.resolve(worktreePath));
  const existing = worktreeRemovals.get(key);
  if (existing) return existing;

  // Copies must settle before deletion; cancelling a PTY launch does not stop
  // its filesystem writes. Reject new setup requests while removal is pending.
  const removal = (async () => {
    await sandboxSetups.get(key);
    await removeWorktreeDir(repoRoot, worktreePath);
  })();
  worktreeRemovals.set(key, removal);
  try {
    await removal;
  } finally {
    worktreeRemovals.delete(key);
  }
}

async function removeWorktreeDir(repoRoot: string, worktreePath: string): Promise<void> {
  logDebug('git', `removeWorktreeDir starting for ${worktreePath}`);
  // On Windows, prepare the tree first by clearing read-only attributes and unlinking node_modules junctions
  // so git worktree remove does not fail on directory junctions or read-only files.
  if (process.platform === 'win32') await prepareTreeForRemoval(worktreePath);

  try {
    // Bounded: a git that never returns (a held handle, a stuck hook) would
    // otherwise keep the task in its closing state forever, and the direct
    // removal below never got its turn. A timeout falls through to it.
    await exec('git', ['worktree', 'remove', '--force', worktreePath], {
      cwd: repoRoot,
      timeout: GIT_REMOVE_TIMEOUT_MS,
    });
    logDebug('git', `removeWorktreeDir: git worktree remove succeeded for ${worktreePath}`);
    return;
  } catch (err) {
    logDebug(
      'git',
      `removeWorktreeDir: git worktree remove failed, falling back to direct removal for ${worktreePath}`,
      { err: String(err) },
    );
  }

  const rmError = await removeDirWithRetries(worktreePath);
  if (!rmError) {
    logDebug('git', `removeWorktreeDir: direct removal succeeded for ${worktreePath}`);
    return;
  }

  if (process.platform === 'win32') {
    await removeLockedWorktreeDir(worktreePath, rmError);
    return;
  }

  const uid = process.getuid?.() ?? -1;
  const gid = process.getgid?.() ?? -1;
  const foreign = findForeignOwnedEntries(worktreePath, uid);
  if (foreign.length === 0) throw rmError;

  const reclaimFailure = await reclaimOwnership(worktreePath, uid, gid);
  if (!reclaimFailure) {
    const retryError = await removeDirWithRetries(worktreePath);
    if (!retryError) return;
  }
  // Either the reclaim could not run, or it ran without freeing the files
  // (macOS bind mounts can drop the chown). Both need the same manual step.
  throw foreignOwnedRemovalError(
    worktreePath,
    foreign,
    reclaimFailure ?? 'ownership reclaim did not release the files',
  );
}

/** Delete a directory tree, retrying with backoff. Returns the last error, or undefined on success. */
async function removeDirWithRetries(dirPath: string): Promise<unknown> {
  // On Windows, killed processes, antivirus scanners, file watchers and Explorer can hold file
  // handles for seconds after the agents exit — retry with backoff.
  const delays =
    process.platform === 'win32' ? [150, 300, 600, 1200, 2000, 3000, 4000] : [0, 500, 1500, 3000];
  let lastErr: unknown;
  for (const [index, delay] of delays.entries()) {
    if (delay > 0) await new Promise((r) => setTimeout(r, delay));
    try {
      await prepareTreeForRemoval(dirPath);
      await fs.promises.rm(dirPath, {
        recursive: true,
        force: true,
        maxRetries: 3,
        retryDelay: 100,
      });
      if (!fs.existsSync(dirPath)) {
        logDebug('git', `removeDirWithRetries succeeded on attempt ${index + 1} for ${dirPath}`);
        return undefined;
      }
    } catch (e) {
      if (!fs.existsSync(dirPath)) return undefined;
      lastErr = e;
      logDebug('git', `removeDirWithRetries attempt ${index + 1} failed for ${dirPath}`, {
        err: e instanceof Error ? e.message : String(e),
      });
    }

    // On Windows, if fs.rmSync failed, try native Windows rmdir fallback
    if (process.platform === 'win32' && fs.existsSync(dirPath)) {
      try {
        // Separate args: execFile escapes embedded quotes as \", which cmd.exe
        // rejects ("syntax is incorrect") and so made this fallback never work.
        await exec('cmd.exe', ['/d', '/c', 'rmdir', '/s', '/q', dirPath], {
          timeout: GIT_REMOVE_TIMEOUT_MS,
        });
        if (!fs.existsSync(dirPath)) {
          logDebug(
            'git',
            `removeDirWithRetries native rmdir succeeded on attempt ${index + 1} for ${dirPath}`,
          );
          return undefined;
        }
      } catch (cmdErr) {
        logDebug(
          'git',
          `removeDirWithRetries native rmdir attempt ${index + 1} failed for ${dirPath}`,
          {
            err: cmdErr instanceof Error ? cmdErr.message : String(cmdErr),
          },
        );
      }
    }
  }
  return lastErr;
}

/**
 * Last resort on Windows when the worktree cannot be deleted: processes left
 * with their working directory inside it (an orphaned helper whose parent died,
 * which `taskkill /T` cannot reach) block the delete although no agent runs.
 * The task is being deleted, so end them and retry; anything protected, or
 * still holding on afterwards, goes into the error so the user can act on it.
 */
async function removeLockedWorktreeDir(worktreePath: string, rmError: unknown): Promise<void> {
  const { killable, kept } = partitionLockers(await findWorktreeLockers(worktreePath));
  logWarn('git', 'Worktree removal blocked', {
    worktreePath,
    err: rmError instanceof Error ? rmError.message : String(rmError),
    killable,
    kept,
  });
  if (killable.length === 0) throw lockedRemovalError(worktreePath, rmError, kept);

  await killWorktreeLockers(killable);
  const retryError = await removeDirWithRetries(worktreePath);
  if (!retryError) {
    logDebug('git', `removeWorktreeDir: removal succeeded after ending holders of ${worktreePath}`);
    return;
  }
  const remaining = await findWorktreeLockers(worktreePath);
  throw lockedRemovalError(worktreePath, retryError, remaining.length > 0 ? remaining : kept);
}

/** Where `createWorktree` puts the worktree for a branch. */
export function worktreePathFor(repoRoot: string, branchName: string): string {
  return path.join(repoRoot, WORKTREES_FOLDER, branchName);
}

export async function createWorktree(
  repoRoot: string,
  branchName: string,
  symlinkDirs: string[],
  baseBranch?: string,
  forceClean = false,
  /** Root-level entries copied in instead of symlinked (per-project include list). */
  copyDirs: string[] = [],
): Promise<{ path: string; branch: string }> {
  const worktreePath = worktreePathFor(repoRoot, branchName);

  if (forceClean) {
    // Clean up stale worktree/branch from a previous session that wasn't properly removed
    if (fs.existsSync(worktreePath)) {
      await forceRemoveWorktreeDir(repoRoot, worktreePath);
      await exec('git', ['worktree', 'prune'], { cwd: repoRoot }).catch((e) =>
        console.warn('git worktree prune failed:', e),
      );
    }

    // Delete stale branch ref if it still exists
    try {
      await exec('git', ['branch', '-D', branchName], { cwd: repoRoot });
    } catch {
      // Branch doesn't exist — fine
    }
  }

  // Validate the start-point ref exists before attempting worktree creation
  const startRef = baseBranch || 'HEAD';
  try {
    await exec('git', ['rev-parse', '--verify', startRef], { cwd: repoRoot });
  } catch {
    const isEmptyRepo = await exec('git', ['rev-list', '-n1', '--all'], { cwd: repoRoot })
      .then(({ stdout }) => !stdout.trim())
      .catch(() => true);
    if (isEmptyRepo) {
      throw new Error(
        'Cannot create a worktree in a repository with no commits. ' +
          'Please make an initial commit first.',
      );
    }
    throw new Error(
      `Branch "${startRef}" does not exist. ` +
        'Please select a valid base branch or create the branch first.',
    );
  }

  // Create fresh worktree with new branch
  const conflictingBranch = await findLocalBranchPrefixConflict(repoRoot, branchName);
  if (conflictingBranch) {
    throw new Error(
      `Cannot create branch "${branchName}" because local branch "${conflictingBranch}" already exists. ` +
        `Choose a branch prefix other than "${conflictingBranch}" or "${conflictingBranch}/...".`,
    );
  }

  // Before `worktree add`: a `git status` racing creation must never see it.
  ensureWorktreeContainerExclude(repoRoot);

  const worktreeArgs = ['worktree', 'add', '-b', branchName, worktreePath];
  if (baseBranch) worktreeArgs.push(baseBranch);
  await exec('git', worktreeArgs, { cwd: repoRoot });

  // Symlink selected directories. Reserved names (`.claude`, the `.worktrees`
  // container, sandbox bind-mount artifacts) are rejected here as a defensive
  // backstop — the backend does not trust the UI's candidate list. `.claude`
  // in particular can never be a symlink: Claude Code's bwrap sandbox binds
  // specific entries inside it and refuses to bind-mount at symlink paths.
  // Comparisons fold case when the repo's core.ignorecase says the filesystem
  // is case-insensitive, so `.WORKTREES`/`.CLAUDE` variants can't slip through.
  const ignoreCase = await getCoreIgnoreCase(repoRoot);
  // A name in both lists is copied: copying is the deliberate, isolating choice.
  const copySet = new Set(copyDirs);
  const createdSymlinks: string[] = [];
  for (const name of copyDirs) {
    if (!isValidSymlinkName(name) || isReservedSymlinkName(name, ignoreCase)) continue;
    await copyIntoWorktree(path.join(repoRoot, name), path.join(worktreePath, name), name);
  }
  for (const name of symlinkDirs) {
    if (copySet.has(name)) continue;
    // Reject names that could escape the worktree directory or inject rules
    // into .git/info/exclude
    if (!isValidSymlinkName(name)) continue;
    if (isReservedSymlinkName(name, ignoreCase)) continue;
    const source = path.join(repoRoot, name);
    const target = path.join(worktreePath, name);
    try {
      if (!fs.existsSync(source)) continue;
      if (fs.existsSync(target)) continue;
      if (name === 'node_modules') {
        // Not a whole-dir symlink: per-entry links, so root-level cache writes
        // (vite's `.vite-temp`/`.vite`, `.cache`) land inside the worktree —
        // the only path agent sandboxes allow writes to.
        if (!ensureNodeModulesEntryLinks(source, target)) continue;
        linkNestedNodeModules(repoRoot, worktreePath);
      } else {
        symlinkCrossPlatform(source, target);
      }
      createdSymlinks.push(name);
    } catch (err) {
      console.warn(`Failed to symlink directory '${name}' into worktree:`, err);
    }
  }

  await ensureClaudeSandboxFiles(worktreePath, repoRoot);
  ensureSandboxExcludes(worktreePath);
  ensureSymlinkExcludes(worktreePath, createdSymlinks);

  return { path: worktreePath, branch: branchName };
}

/**
 * Copy one root-level ignored entry from the main checkout into a new
 * worktree. Symlinks inside are copied as links, never followed, so the copy
 * cannot pull in (or later let cleanup reach) anything outside the source.
 * Failures are logged and skipped like symlink failures: a missing copy must
 * not fail task creation.
 */
async function copyIntoWorktree(source: string, target: string, name: string): Promise<void> {
  let from = source;
  try {
    // The entry itself may be a link (`.env -> ../shared/.env`); copied as a
    // link it would dangle in the worktree, so copy what it points at. Links
    // inside a copied directory stay links.
    if ((await fs.promises.lstat(source)).isSymbolicLink())
      from = await fs.promises.realpath(source);
  } catch {
    return; // nothing to copy, or a dangling link
  }
  try {
    await fs.promises.lstat(target);
    return; // tracked or already present: never overwrite the checkout
  } catch {
    // Target is free.
  }
  try {
    await fs.promises.cp(from, target, {
      recursive: true,
      dereference: false,
      verbatimSymlinks: true,
      errorOnExist: false,
      force: false,
      preserveTimestamps: true,
    });
  } catch (err) {
    console.warn(`Failed to copy '${name}' into worktree:`, err);
  }
}

/**
 * Ensure the worktree's `.claude/` is bwrap-safe and seeded from the main
 * repo's `.claude/`, matching Claude Code's `/worktree` model: each worktree
 * gets an independent real `.claude/` directory (no symlinks), one-time
 * copied from the source at creation. bwrap's `create_file` cannot place a
 * bind-mount placeholder at a symlink destination — it fails with
 * "Can't create file at … .claude/X: No such file or directory" — so every
 * entry must be a real file or directory.
 *
 * Also runs as a backfill on agent spawn: deletes any symlinks left over
 * from the previous shallow-symlink behavior and seeds any newly-missing
 * entries from the source.
 */
export async function ensureClaudeSandboxFiles(
  worktreePath: string,
  repoRoot?: string | null,
): Promise<void> {
  const key = safeRealpath(path.resolve(worktreePath));
  if (worktreeRemovals.has(key)) throw new Error('Worktree is being removed');
  const existing = sandboxSetups.get(key);
  if (existing) return existing;

  // AI and shell agents can start together. A destination directory existing
  // during a recursive copy does not mean its contents are ready yet.
  const setup = seedClaudeSandboxFiles(worktreePath, repoRoot);
  sandboxSetups.set(key, setup);
  try {
    await setup;
  } finally {
    sandboxSetups.delete(key);
  }
}

async function seedClaudeSandboxFiles(
  worktreePath: string,
  repoRoot?: string | null,
): Promise<void> {
  const claudeDir = path.join(worktreePath, '.claude');
  // A linked .claude would carry every write below out of the checkout.
  if (isLink(claudeDir)) {
    console.warn(`${claudeDir} is a symbolic link; leaving it as it is`);
    return;
  }
  try {
    fs.mkdirSync(claudeDir, { recursive: true });
  } catch (err) {
    console.warn(`Failed to create ${claudeDir}:`, err);
    return;
  }
  const root = repoRoot === undefined ? detectRepoRoot(worktreePath) : repoRoot;

  // Remove the links the old shallow-symlink behavior left here, which point at
  // the same entry in the main checkout's .claude/: bwrap cannot bind to them.
  // Links the repository holds stay, as do real files and directories (which
  // may contain worktree-local edits).
  let existing: fs.Dirent[] = [];
  try {
    existing = fs.readdirSync(claudeDir, { withFileTypes: true });
  } catch (err) {
    console.warn(`Failed to readdir ${claudeDir}:`, err);
  }
  for (const entry of existing) {
    if (!entry.isSymbolicLink() || !root || root === worktreePath) continue;
    const link = path.join(claudeDir, entry.name);
    if (!linksTo(link, path.join(root, '.claude', entry.name))) continue;
    try {
      unlinkSymlinkCrossPlatform(link);
    } catch (err) {
      console.warn(`Failed to unlink ${link}:`, err);
    }
  }

  // Seed missing entries from the main repo's .claude/. Dereferences any
  // symlinks in the source so the copy is pure real files (bwrap-safe).
  if (root && root !== worktreePath) {
    const source = path.join(root, '.claude');
    if (fs.existsSync(source)) {
      let srcEntries: fs.Dirent[] = [];
      try {
        srcEntries = fs.readdirSync(source, { withFileTypes: true });
      } catch (err) {
        console.warn(`Failed to readdir ${source}:`, err);
      }
      for (const entry of srcEntries) {
        if (CLAUDE_DIR_EXCLUDE.has(entry.name)) continue;
        const dst = path.join(claudeDir, entry.name);
        // A dangling link counts as present: copying onto it would write where it points.
        if (lexists(dst)) continue;
        try {
          // Recursive copies can be large; never block Electron's main thread.
          await fs.promises.cp(path.join(source, entry.name), dst, {
            recursive: true,
            dereference: true,
          });
        } catch (err) {
          console.warn(`Failed to seed ${dst} from source:`, err);
        }
      }
    }
  }

  // Ensure required settings placeholders exist — bwrap binds them even when
  // absent from both worktree and source.
  for (const file of CLAUDE_REQUIRED_FILES) {
    const p = path.join(claudeDir, file);
    if (lexists(p)) continue;
    try {
      // Exclusive creation never follows a link put there in the meantime.
      fs.writeFileSync(p, CLAUDE_SETTINGS_PLACEHOLDER, { flag: 'wx' });
    } catch (err) {
      console.warn(`Failed to create placeholder ${p}:`, err);
    }
  }

  syncClaudeSettingsExcludes(worktreePath, root);
}

/**
 * Keep the seeded `.claude/` settings placeholders out of `git status` and
 * `git add -A`, but only while they still hold the placeholder `{}`. A
 * settings file with real content — written by the user, the agent, or
 * seeded from the source checkout — gets its exclude entry removed so it
 * surfaces like any other change instead of needing `git add -f` for no
 * visible reason. The exclude file is shared by every checkout of the repo,
 * so a pattern stays desired only while NO checkout sharing it holds
 * non-placeholder content — otherwise a spawn in a checkout still holding
 * the placeholder would re-hide real files elsewhere. `repoRoot === null`
 * means the caller already determined the path is not in a repo.
 */
function syncClaudeSettingsExcludes(worktreePath: string, repoRoot: string | null): void {
  // Not in a repo at all (caller already probed): no exclude file exists.
  if (repoRoot === null) return;

  // Resolve the shared exclude file without a subprocess when the main
  // checkout root is known (`.git` is a real directory there); a linked
  // worktree root holds a gitfile instead, so fall back to `git rev-parse`.
  let excludePath: string | null = null;
  if (repoRoot) {
    try {
      const gitDir = path.join(repoRoot, '.git');
      if (fs.statSync(gitDir).isDirectory()) excludePath = gitInfoExcludePath(gitDir);
    } catch {
      /* fall through to rev-parse */
    }
  }
  excludePath ??= resolveGitInfoExcludePath(worktreePath);
  if (!excludePath) return;

  // Every checkout sharing this exclude file: the main checkout, this
  // worktree, and each linked worktree registered at
  // <commonDir>/worktrees/<id>/gitdir — that file holds the worktree's own
  // .git path, so enumeration needs no `git` subprocess.
  const commonDir = path.dirname(path.dirname(excludePath));
  const checkoutRoots = new Set<string>();
  const addRoot = (root: string): void => {
    checkoutRoots.add(realpathOrNull(root) ?? path.resolve(root));
  };
  addRoot(worktreePath);
  addRoot(path.dirname(commonDir));
  try {
    const worktreesDir = path.join(commonDir, 'worktrees');
    for (const entry of fs.readdirSync(worktreesDir, { withFileTypes: true })) {
      if (!entry.isDirectory()) continue;
      try {
        const raw = fs.readFileSync(path.join(worktreesDir, entry.name, 'gitdir'), 'utf8').trim();
        const gitfile = path.isAbsolute(raw)
          ? raw
          : path.resolve(path.join(worktreesDir, entry.name), raw);
        addRoot(path.dirname(gitfile));
      } catch {
        /* unreadable entry — nothing verifiable to add */
      }
    }
  } catch {
    /* no linked worktrees registered */
  }

  const desired: string[] = [];
  for (const [i, file] of CLAUDE_REQUIRED_FILES.entries()) {
    let allPlaceholder = true;
    for (const root of checkoutRoots) {
      try {
        if (
          fs.readFileSync(path.join(root, '.claude', file), 'utf8') !== CLAUDE_SETTINGS_PLACEHOLDER
        ) {
          allPlaceholder = false;
          break;
        }
      } catch (err) {
        if ((err as NodeJS.ErrnoException).code === 'ENOENT') continue;
        // Present but unreadable — can't prove it's a placeholder.
        allPlaceholder = false;
        break;
      }
    }
    if (allPlaceholder) desired.push(CLAUDE_SETTINGS_EXCLUDE_PATTERNS[i]);
  }

  syncGitInfoExcludeEntriesAtPath(
    excludePath,
    CLAUDE_SETTINGS_EXCLUDE_MARKER,
    CLAUDE_SETTINGS_EXCLUDE_PATTERNS,
    desired,
    (err) => console.warn(`Failed to update ${excludePath}:`, err),
  );
}

/**
 * Keep the worktree container out of the project's `git status`. `.worktrees/`
 * sits inside the repo's own working tree, so in a project whose `.gitignore`
 * doesn't list it every task leaves the root dirty — and merging then fails on
 * the clean-tree guard with "Working tree has uncommitted changes". Writing to
 * `.git/info/exclude` leaves a tracked `.gitignore` alone; the leading `/`
 * keeps a nested `foo/.worktrees/` visible. Also runs as a backfill on agent
 * spawn, for worktrees created before this rule existed. `pathInRepo` may be
 * the repo root or any worktree — both resolve to the shared exclude file.
 * Memoized per common git dir so agent spawn avoids redundant subprocesses.
 */
const seededWorktreeContainerExcludes = new Set<string>();
export function ensureWorktreeContainerExclude(pathInRepo: string): void {
  const excludePath = worktreeExcludePath(pathInRepo);
  if (excludePath) ensureWorktreeContainerExcludeAt(excludePath);
}

/** `ensureWorktreeContainerExclude` for a caller that already resolved the exclude file. */
export function ensureWorktreeContainerExcludeAt(excludePath: string): void {
  if (seededWorktreeContainerExcludes.has(excludePath)) return;
  const result = appendGitInfoExcludeBlockAtPath(
    excludePath,
    WORKTREE_CONTAINER_EXCLUDE,
    `${WORKTREE_CONTAINER_EXCLUDE_HEADER}\n${WORKTREE_CONTAINER_EXCLUDE}\n`,
    (err) => console.warn(`Failed to git-exclude ${WORKTREE_CONTAINER_EXCLUDE}:`, err),
  );
  if (result === 'appended' || result === 'present') {
    seededWorktreeContainerExcludes.add(excludePath);
  }
}

/**
 * Append `SANDBOX_EXCLUDE_PATTERNS` to the shared `.git/info/exclude` so the
 * bwrap-left char-device placeholders at the worktree root are filtered out
 * of `git status` / `git ls-files` regardless of what the branch's committed
 * `.gitignore` looks like. Uses the header line as an idempotency marker;
 * safe to call on every agent spawn. Memoized per common git dir for the
 * process lifetime.
 */
export function ensureSandboxExcludes(worktreePath: string): void {
  const excludePath = worktreeExcludePath(worktreePath);
  if (excludePath) ensureSandboxExcludesAt(excludePath);
}

/** `ensureSandboxExcludes` for a caller that already resolved the exclude file. */
export function ensureSandboxExcludesAt(excludePath: string): void {
  if (seededSandboxExcludes.has(excludePath)) return;
  const result = appendGitInfoExcludeBlockAtPath(
    excludePath,
    SANDBOX_EXCLUDE_HEADER,
    `${SANDBOX_EXCLUDE_HEADER}\n${SANDBOX_EXCLUDE_PATTERNS.join('\n')}\n`,
    (err) => console.warn(`Failed to append to ${excludePath}:`, err),
  );
  if (result === 'appended' || result === 'present') seededSandboxExcludes.add(excludePath);
}

/**
 * Add root-anchored exclude entries for symlinked directory names to
 * `.git/info/exclude`. This ensures the symlink is invisible to git even when
 * the project's `.gitignore` uses a trailing-slash form (e.g. `node_modules/`)
 * which only matches real directories, not symlinks. Entries are added
 * incrementally — new names from later worktrees are appended without
 * duplicating already-present entries.
 */
export function ensureSymlinkExcludes(worktreePath: string, symlinkNames: string[]): void {
  // Names containing CR/LF would inject arbitrary ignore rules — refuse them
  // outright rather than writing a corrupted exclude file.
  const validNames = symlinkNames.filter((name) => {
    if (isValidSymlinkName(name)) return true;
    console.warn(`Refusing to exclude invalid symlink name: ${JSON.stringify(name)}`);
    return false;
  });
  if (validNames.length === 0) return;

  const excludePath = worktreeExcludePath(worktreePath);
  if (!excludePath) return;
  let existing = '';
  try {
    existing = fs.readFileSync(excludePath, 'utf8');
  } catch (err) {
    const code = (err as NodeJS.ErrnoException).code;
    if (code !== 'ENOENT') {
      console.warn(`Failed to read ${excludePath}:`, err);
      return;
    }
  }

  // Root-anchored, no trailing slash — matches the symlink file itself, not
  // just directories, so `node_modules/` gitignore entries can't sneak through.
  // Names are escaped to gitignore literals so `*`/`?` in a filename can't act
  // as wildcards against unrelated files. Dedup compares Git-normalized lines
  // (CRLF and unescaped trailing ASCII spaces stripped) — exact match would
  // rewrite a hand-written `/foo ` line, and substring matching would let an
  // existing `/foobar` swallow a needed `/foo`.
  const existingLines = new Set(splitContentLines(existing).map(normalizeExcludeLine));
  const toAdd = validNames
    .map((name) => `/${escapeGitignoreLiteral(name)}`)
    .filter((pattern) => !existingLines.has(pattern));

  if (toAdd.length === 0) return;

  const needsHeader = !existing.includes(SYMLINK_EXCLUDE_HEADER);
  const header = needsHeader ? SYMLINK_EXCLUDE_HEADER + '\n' : '';
  appendGitInfoExcludeBlockAtPath(
    excludePath,
    toAdd[0],
    `${header}${toAdd.join('\n')}\n`,
    (err) => console.warn(`Failed to append to ${excludePath}:`, err),
    existing,
    // `toAdd` already holds exactly the missing lines — the helper's
    // single-marker recheck must not gate this multi-line block.
    true,
  );
}

// A worktree's repository never changes, and the lookup is a blocking subprocess
// on every agent launch. Only found directories are remembered.
const commonDirs = new Map<string, string>();

/** Absolute `git rev-parse --git-common-dir` for a worktree, or null outside a repo. */
function gitCommonDir(worktreePath: string): string | null {
  const known = commonDirs.get(worktreePath);
  if (known !== undefined) return known;
  const direct = resolveGitCommonDirSync(worktreePath);
  if (direct) {
    commonDirs.set(worktreePath, direct);
    return direct;
  }
  try {
    const out = execFileSync('git', ['rev-parse', '--git-common-dir'], {
      cwd: worktreePath,
      encoding: 'utf8',
      stdio: ['ignore', 'pipe', 'ignore'],
      timeout: 3000,
    }).trim();
    const abs = path.isAbsolute(out) ? out : path.join(worktreePath, out);
    commonDirs.set(worktreePath, abs);
    return abs;
  } catch {
    return null;
  }
}

function worktreeExcludePath(worktreePath: string): string | null {
  const commonDir = gitCommonDir(worktreePath);
  return commonDir ? gitInfoExcludePath(commonDir) : null;
}

/**
 * Find the main repository root for a worktree via `git rev-parse
 * --git-common-dir`. Returns null when the cwd isn't inside a git repo.
 */
export function detectRepoRoot(worktreePath: string): string | null {
  return detectRepoGitPaths(worktreePath)?.repoRoot ?? null;
}

/**
 * The main repository root and the shared `.git/info/exclude` file from one
 * lookup of the git common dir (cached per worktree). Agent spawn needs both.
 */
export function detectRepoGitPaths(
  worktreePath: string,
): { repoRoot: string; excludePath: string } | null {
  const commonDir = gitCommonDir(worktreePath);
  return commonDir
    ? { repoRoot: path.dirname(commonDir), excludePath: gitInfoExcludePath(commonDir) }
    : null;
}

/**
 * Spawn-time backfill for a worktree's `node_modules`: converts the legacy
 * whole-dir symlink to per-entry links and tops up links for packages
 * installed in the main checkout since the worktree was created, including
 * workspace packages' own installs. Only acts on
 * a `node_modules` this app manages (`isManagedNodeModules`) — the main
 * checkout's real install, a worktree's own install (`npm ci`, or even a
 * `pnpm add` that leaves other links in place), and a foreign symlink are all
 * left untouched. The ownership check also backstops the main-repo
 * path guard: a real install has no entry links into itself, and one without
 * them only counts as managed when it holds no packages, so a refresh has
 * nothing to change in it.
 *
 * Pass `repoRoot` when the caller already resolved it (null meaning "not a
 * repo") to avoid a redundant `git rev-parse` subprocess.
 */
// Remember when a worktree's node_modules was last synchronized against the source
// directory mtime, so repeated agent/terminal spawns in the same worktree don't
// readdir and relink hundreds of packages synchronously when nothing changed.
const nodeModulesLastSync = new Map<string, number>();

export function refreshWorktreeNodeModules(worktreePath: string, repoRoot?: string | null): void {
  const root = repoRoot === undefined ? detectRepoRoot(worktreePath) : repoRoot;
  if (!root) return;
  // Realpath comparison so a symlinked alias of the main checkout can't slip
  // past the same-directory guard.
  const rootReal = realpathOrNull(root) ?? path.resolve(root);
  const worktreeReal = realpathOrNull(worktreePath) ?? path.resolve(worktreePath);
  if (rootReal === worktreeReal) return;
  const source = path.join(root, 'node_modules');
  const target = path.join(worktreePath, 'node_modules');
  if (!isManagedNodeModules(source, target)) return;

  try {
    const sourceMtime = fs.statSync(source).mtimeMs;
    if (nodeModulesLastSync.get(target) !== sourceMtime) {
      ensureNodeModulesEntryLinks(source, target);
      nodeModulesLastSync.set(target, sourceMtime);
    }
  } catch {
    ensureNodeModulesEntryLinks(source, target);
  }
  linkNestedNodeModules(root, worktreePath);
}

export interface RemoveWorktreeOptions {
  /**
   * Windows only. Asked when the folder could not be deleted; answering true
   * closes the task anyway and leaves the folder to a background retry.
   */
  deferIfLocked?: (err: unknown) => Promise<boolean>;
  /** Windows: stop waiting for the folder after this long (default 25 s). Tests only. */
  budgetMs?: number;
}

/**
 * The delete ladder (retries, holder scans, kills) can run for minutes, and the
 * task shows "Closing..." the whole time. Past this budget the close gives up
 * waiting; the ladder keeps going in the background and may still succeed.
 */
const REMOVAL_BUDGET_MS = 25_000;
/** Longest a single git or rmdir call may run while removing a worktree. */
const GIT_REMOVE_TIMEOUT_MS = 20_000;

async function withRemovalBudget(
  removal: Promise<void>,
  worktreePath: string,
  budgetMs: number,
): Promise<void> {
  if (process.platform !== 'win32' || budgetMs <= 0) return removal;
  let timer: ReturnType<typeof setTimeout> | undefined;
  const expired = new Promise<never>((_, reject) => {
    timer = setTimeout(() => {
      reject(
        new Error(
          `EBUSY: resource busy or locked, still waiting after ${Math.round(budgetMs / 1000)} s: '${worktreePath}'`,
        ),
      );
    }, budgetMs);
  });
  // The ladder may fail after we stopped listening; that must not be unhandled.
  removal.catch(() => undefined);
  try {
    await Promise.race([removal, expired]);
  } finally {
    if (timer) clearTimeout(timer);
  }
}

/**
 * Let a close succeed although Windows keeps the worktree folder locked: take it
 * out of git's list (so the branch can go), queue the folder for deletion in the
 * background, and report whether that happened.
 */
async function deferLockedRemoval(
  target: { repoRoot: string; worktreePath: string; branchName?: string; err: unknown },
  opts: RemoveWorktreeOptions | undefined,
): Promise<boolean> {
  if (process.platform !== 'win32' || !opts?.deferIfLocked) return false;
  if (!(await opts.deferIfLocked(target.err))) return false;
  const queued = deferWorktreeRemoval({
    worktreePath: target.worktreePath,
    projectRoot: target.repoRoot,
    branchName: target.branchName,
    reason: target.err instanceof Error ? target.err.message : String(target.err),
  });
  if (!queued) return false;
  logWarn('git', 'Worktree folder is locked; task closed, folder queued for removal', {
    worktreePath: target.worktreePath,
    err: target.err instanceof Error ? target.err.message : String(target.err),
  });
  // Without its `.git` pointer file the folder is no longer a worktree, so
  // `git worktree prune` drops it. Only ever a file: a `.git` directory is a repository.
  const dotGit = path.join(target.worktreePath, '.git');
  try {
    if (fs.lstatSync(dotGit).isFile()) await fs.promises.rm(dotGit, { force: true });
  } catch {
    /* already gone, or locked too; the retry handles it */
  }
  return true;
}

/**
 * One light attempt at a queued folder: no holder scan and no killing, since it
 * runs unattended. True once the folder, its worktree entry and its branch are gone.
 */
export async function retryDeferredWorktreeRemoval(entry: {
  worktreePath: string;
  projectRoot: string;
  branchName?: string;
}): Promise<boolean> {
  if (!fs.existsSync(entry.projectRoot)) return true;
  if (fs.existsSync(entry.worktreePath)) {
    try {
      await prepareTreeForRemoval(entry.worktreePath);
      await fs.promises.rm(entry.worktreePath, {
        recursive: true,
        force: true,
        maxRetries: 2,
        retryDelay: 100,
      });
    } catch {
      /* still locked */
    }
    if (fs.existsSync(entry.worktreePath)) return false;
  }
  await exec('git', ['worktree', 'prune'], { cwd: entry.projectRoot }).catch(() => undefined);
  if (entry.branchName) {
    await exec('git', ['branch', '-D', '--', entry.branchName], { cwd: entry.projectRoot }).catch(
      () => undefined,
    );
  }
  return true;
}

export async function removeWorktree(
  repoRoot: string,
  branchName: string,
  deleteBranch: boolean,
  explicitWorktreePath?: string,
  opts?: RemoveWorktreeOptions,
): Promise<void> {
  // After the user adopts a branch the agent switched the worktree to, the
  // folder keeps its original branch-derived name — callers that know the real
  // path must pass it, deriving from branchName is only a fallback.
  const worktreePath = explicitWorktreePath ?? worktreePathFor(repoRoot, branchName);

  if (!fs.existsSync(repoRoot)) return;

  const resolvedWorktree = path.resolve(worktreePath);
  const resolvedRepo = path.resolve(repoRoot);
  if (resolvedWorktree === resolvedRepo || resolvedWorktree === path.resolve(process.cwd())) {
    return;
  }

  let deferred = false;
  if (fs.existsSync(worktreePath)) {
    try {
      await withRemovalBudget(
        forceRemoveWorktreeDir(repoRoot, worktreePath),
        worktreePath,
        opts?.deferIfLocked ? (opts.budgetMs ?? REMOVAL_BUDGET_MS) : 0,
      );
    } catch (err) {
      deferred = await deferLockedRemoval(
        { repoRoot, worktreePath, branchName: deleteBranch ? branchName : undefined, err },
        opts,
      );
      if (!deferred) throw err;
    }
    nodeModulesLastSync.delete(path.join(worktreePath, 'node_modules'));
  }
  forgetSandboxedWorktree(worktreePath);

  // Prune stale worktree entries
  try {
    await exec('git', ['worktree', 'prune'], { cwd: repoRoot });
  } catch {
    /* ignore */
  }

  if (deleteBranch) {
    // The main checkout's own branch belongs to the user; git refuses to
    // delete it, and that refusal must not block closing the task.
    const mainBranch = await getCurrentBranchName(repoRoot).catch(() => '');
    if (mainBranch === branchName) {
      logWarn('git', 'Kept task branch checked out in the main checkout', { branchName });
      return;
    }
    try {
      const { stdout: rootBranch } = await exec('git', ['symbolic-ref', '--short', '-q', 'HEAD'], {
        cwd: repoRoot,
      }).catch(() => ({ stdout: '' }));
      if (rootBranch.trim() && rootBranch.trim() === branchName) {
        logDebug(
          'git',
          `Skipping branch deletion for '${branchName}' because it is checked out in repoRoot`,
        );
        return;
      }
      await exec('git', ['branch', '-D', '--', branchName], { cwd: repoRoot });
    } catch (e: unknown) {
      const msg = String(e);
      const lower = msg.toLowerCase();
      if (lower.includes('not found')) {
        return;
      }
      // If git refuses because the branch is checked out in repoRoot (e.g. main/windows),
      // skip deletion cleanly without failing the task removal. Other worktree leaks still throw.
      if (lower.includes('used by worktree') || lower.includes('checked out at')) {
        const match = msg.match(/used by worktree at ['"]?([^'"\r\n]+)['"]?/i);
        if (match) {
          const usedPath = safeRealpath(path.resolve(match[1].trim()));
          const rootPath = safeRealpath(path.resolve(repoRoot));
          if (usedPath.toLowerCase() === rootPath.toLowerCase()) {
            logDebug(
              'git',
              `Skipping branch deletion for '${branchName}' because it is checked out in repoRoot (${match[1]})`,
            );
            return;
          }
        }
      }
      if (deferred) {
        // The folder is still registered with git until it can be deleted; the
        // background retry deletes the branch once it is gone.
        logWarn('git', 'Kept task branch while its worktree folder is locked', { branchName });
        return;
      }
      throw e;
    }
  }
}

/**
 * `removeWorktree` under the repository's worktree lock, for a removal that
 * runs after a merge has released it (a merge whose teardown script ran first).
 */
export async function removeWorktreeLocked(
  repoRoot: string,
  branchName: string,
  deleteBranch: boolean,
  explicitWorktreePath?: string,
): Promise<void> {
  const lockKey = await detectRepoLockKey(repoRoot).catch(() => repoRoot);
  await withWorktreeLock(lockKey, () =>
    removeWorktree(repoRoot, branchName, deleteBranch, explicitWorktreePath),
  );
}

export async function getSymlinkCandidates(projectRoot: string): Promise<GitIgnoredEntry[]> {
  try {
    const ignoreCase = await getCoreIgnoreCase(projectRoot);
    // Single git call returning the full candidate set: root-level, ignored,
    // untracked. The `:(glob)` pathspec magic keeps `*` from crossing `/`, so
    // `:(glob)*` matches only root-level non-dot entries and `:(glob).*`
    // catches root-level dotfiles (glob `*` skips a leading dot). Output size
    // is bounded by the root entry count, nested ignored files inside tracked
    // directories never appear, and `--others` excludes tracked files — so no
    // per-candidate check-ignore re-verification is needed.
    const { stdout } = await exec(
      'git',
      [
        'ls-files',
        '-z',
        '--others',
        '--ignored',
        '--exclude-standard',
        '--directory',
        '--',
        ':(glob)*',
        ':(glob).*',
      ],
      { cwd: projectRoot, maxBuffer: MAX_BUFFER },
    );
    return stdout
      .split('\0')
      .filter(Boolean)
      .map((entry) => (entry.endsWith('/') ? entry.slice(0, -1) : entry))
      .filter((name) => isValidSymlinkName(name) && !isReservedSymlinkName(name, ignoreCase))
      .map((name) => ({ name, isDefault: isDefaultSymlinkCandidate(name, ignoreCase) }));
  } catch (err) {
    // Degrade, never fail: a missing git binary or broken repo must not block
    // task creation — the worktree is simply created without symlinks.
    console.warn(`Failed to probe symlink candidates in ${projectRoot}:`, err);
    return [];
  }
}

interface ListedWorktree {
  path: string;
  head: string | null;
  branchName: string | null;
  detached: boolean;
}

export function parseWorktreeList(output: string): ListedWorktree[] {
  const entries: ListedWorktree[] = [];
  let current: ListedWorktree | null = null;

  for (const rawLine of output.split('\n')) {
    const line = rawLine.trimEnd();
    if (!line) {
      if (current?.path) entries.push(current);
      current = null;
      continue;
    }

    if (line.startsWith('worktree ')) {
      if (current?.path) entries.push(current);
      current = {
        path: line.slice('worktree '.length).trim(),
        head: null,
        branchName: null,
        detached: false,
      };
      continue;
    }

    if (!current) continue;
    if (line.startsWith('HEAD ')) {
      current.head = line.slice('HEAD '.length).trim() || null;
      continue;
    }
    if (line.startsWith('branch ')) {
      const ref = line.slice('branch '.length).trim();
      const prefix = 'refs/heads/';
      current.branchName = ref.startsWith(prefix) ? ref.slice(prefix.length) : ref;
      continue;
    }
    if (line === 'detached') {
      current.detached = true;
    }
  }

  if (current?.path) entries.push(current);
  return entries;
}

/** Resolve an already checked-out local branch without creating or switching worktrees. */
export async function getBranchWorktreePath(
  projectRoot: string,
  branchName: string,
): Promise<{ path: string; head: string; headCommittedAt: string | null } | null> {
  const { stdout } = await exec('git', ['worktree', 'list', '--porcelain'], {
    cwd: projectRoot,
    maxBuffer: MAX_BUFFER,
  });
  const match = parseWorktreeList(stdout).find(
    (entry) => !entry.detached && entry.branchName === branchName,
  );
  if (!match?.path || !match.head) return null;
  try {
    const { stdout } = await exec('git', ['show', '-s', '--format=%cI', match.head], {
      cwd: match.path,
    });
    const timestamp = new Date(stdout.trim());
    return {
      path: match.path,
      head: match.head,
      headCommittedAt: Number.isNaN(timestamp.getTime()) ? null : timestamp.toISOString(),
    };
  } catch {
    return { path: match.path, head: match.head, headCommittedAt: null };
  }
}
