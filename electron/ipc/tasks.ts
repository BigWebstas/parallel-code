import { randomUUID } from 'crypto';
import { createWorktree, removeWorktree, worktreePathFor } from './git.js';
import { endLeftovers, snapshotDescendants } from './agent-descendants.js';
import {
  forceKillSurvivingAgent,
  getAgentPid,
  killAgent,
  notifyAgentListChanged,
  requestAgentExit,
  waitForAgentExit,
} from './pty.js';
import { stopPlanWatcher, stopPlanWatchersForPath } from './plans.js';
import { elevatedHoldersError, findUnreachable, isBeyondReach } from './unreachable-processes.js';
import { verificationRunner } from './verify.js';
import { recordWorktreeIntent } from './worktree-intents.js';
import { isRemovalDeferred } from './deferred-worktree-removals.js';
import { debug as logDebug, warn as logWarn } from '../log.js';
import { waitForProcessTreeKills } from '../process-group.js';
import { localBranchExists, resolvePrCheckout } from '../github/pr-checkout.js';
import {
  buildWorktreeScriptEnv,
  describeWorktreeScriptFailure,
  runWorktreeScript,
  waitForWorktreeScripts,
} from './worktree-scripts.js';
import type { CreatePrTaskResult, DeleteTaskResult } from './shared-types.js';

const MAX_SLUG_LEN = 72;

function slug(name: string): string {
  let result = '';
  let prevWasHyphen = false;
  for (const c of name.toLowerCase()) {
    if (result.length >= MAX_SLUG_LEN) break;
    if (/[a-z0-9]/.test(c)) {
      result += c;
      prevWasHyphen = false;
    } else if (!prevWasHyphen) {
      result += '-';
      prevWasHyphen = true;
    }
  }
  return result.replace(/^-+|-+$/g, '');
}

function sanitizeBranchPrefix(prefix: string): string {
  const parts = prefix
    .split('/')
    .map(slug)
    .filter((p) => p.length > 0);
  return parts.length === 0 ? 'task' : parts.join('/');
}

export async function createTask(
  name: string,
  projectRoot: string,
  symlinkDirs: string[],
  branchPrefix: string,
  baseBranch?: string,
  snapshotCommit?: string,
  copyDirs: string[] = [],
): Promise<{ id: string; branch_name: string; worktree_path: string }> {
  const id = randomUUID();
  const prefix = sanitizeBranchPrefix(branchPrefix);
  const branchName = `${prefix}/${slug(name)}-${id.slice(0, 6)}`;
  // Before provisioning, so a crash before the task is saved leaves a trace.
  recordWorktreeIntent({
    worktreePath: worktreePathFor(projectRoot, branchName),
    branchName,
    projectRoot,
  });
  const worktree = await createWorktree(
    projectRoot,
    branchName,
    symlinkDirs,
    snapshotCommit ?? baseBranch,
    false,
    copyDirs,
  );
  return {
    id,
    branch_name: worktree.branch,
    worktree_path: worktree.path,
  };
}

/** Creates a task worktree on an open pull request's head commit. */
export async function createPrTask(
  projectRoot: string,
  prNumber: number,
  symlinkDirs: string[],
  branchPrefix: string,
  copyDirs: string[] = [],
): Promise<CreatePrTaskResult> {
  const pr = await resolvePrCheckout(projectRoot, prNumber);
  const id = randomUUID();
  // Same-repo PRs reuse the PR branch so a push updates the PR. Otherwise the
  // task gets its own name, and pushing creates a separate branch on origin:
  // fork PRs (pushing to them needs the fork as a remote), PRs fetched from a
  // remote other than origin (a push would land in origin, not the PR's repo),
  // PR branches that already exist locally (they may hold unpushed work), and
  // names we reject.
  const head = pr.isCrossRepository || pr.remote !== 'origin' ? null : pr.headRefName;
  const reuseHead = head !== null && !(await localBranchExists(projectRoot, head));
  const branchName = reuseHead
    ? head
    : `${sanitizeBranchPrefix(branchPrefix)}/pr-${prNumber}-${id.slice(0, 6)}`;
  recordWorktreeIntent({
    worktreePath: worktreePathFor(projectRoot, branchName),
    branchName,
    projectRoot,
  });
  const worktree = await createWorktree(
    projectRoot,
    branchName,
    symlinkDirs,
    pr.headSha,
    false,
    copyDirs,
  );
  return {
    id,
    branch_name: worktree.branch,
    worktree_path: worktree.path,
    pr_url: pr.url,
    // Diffs and merges compare against a local branch; empty lets the caller
    // fall back to its own base when the PR base isn't checked out locally.
    base_branch: (await localBranchExists(projectRoot, pr.baseRefName)) ? pr.baseRefName : '',
  };
}

interface DeleteTaskOpts {
  taskId?: string;
  agentIds: string[];
  branchName: string;
  deleteBranch: boolean;
  projectRoot: string;
  /** Real worktree location; the folder keeps its original branch-derived
   *  name even after the task adopts a branch the agent switched to. */
  worktreePath?: string;
  /** The project's teardown script, run in the worktree before it is removed. */
  teardownScript?: string;
  /** The project's environment variables, for the teardown script. */
  teardownEnv?: Record<string, string>;
  /** Windows: close the task even when its folder stays locked, whoever holds it. */
  keepLockedFolder?: boolean;
}

export async function deleteTask(opts: DeleteTaskOpts): Promise<DeleteTaskResult> {
  logDebug(
    'tasks',
    `deleteTask starting for task=${opts.taskId ?? 'unknown'} branch=${opts.branchName}`,
    {
      agentIds: opts.agentIds,
      deleteBranch: opts.deleteBranch,
      worktreePath: opts.worktreePath,
    },
  );
  if (opts.taskId) {
    verificationRunner.cancel(opts.taskId);
    stopPlanWatcher(opts.taskId);
  }
  const targetWorktree = opts.worktreePath ?? worktreePathFor(opts.projectRoot, opts.branchName);
  if (targetWorktree) {
    stopPlanWatchersForPath(targetWorktree);
  }
  const agentPids = opts.agentIds.flatMap((agentId) => getAgentPid(agentId) ?? []);
  const descendants = await snapshotDescendants(agentPids);
  // An agent running with higher rights than this app (privilege-management
  // software can start a CLI elevated) refuses every kill below, so let it quit
  // by itself first. This has to precede killAgent, which closes its console.
  const beyondReach = opts.agentIds.filter((agentId) => {
    const pid = getAgentPid(agentId);
    return pid !== undefined && isBeyondReach(pid);
  });
  if (beyondReach.length > 0) {
    logWarn('tasks', 'agent runs with rights this app lacks, asking it to exit', { beyondReach });
    await Promise.all(beyondReach.map((agentId) => requestAgentExit(agentId)));
  }
  for (const agentId of opts.agentIds) {
    try {
      killAgent(agentId);
    } catch {
      /* already dead */
    }
  }
  // A killed process tree releases its file handles asynchronously — on Windows
  // a ConPTY tree can hold the worktree's files for seconds after the kill.
  // Removing the worktree before the processes exit fails with EPERM/EBUSY and
  // leaves the task stuck in its closing state, so wait (bounded) first.
  await Promise.all(opts.agentIds.map((agentId) => waitForAgentExit(agentId)));
  // An agent still registered here survived the tree kill (taskkill blocked or
  // failed). End it directly rather than failing on its locked worktree.
  const survivors = opts.agentIds.filter((agentId) => forceKillSurvivingAgent(agentId));
  if (survivors.length > 0) {
    await Promise.all(survivors.map((agentId) => waitForAgentExit(agentId, 3000)));
  }
  // Windows ends process trees in the background; grandchildren can outlive the PTY.
  await waitForProcessTreeKills();
  // Helpers orphaned before the tree kill still run and still hold the worktree.
  if ((await endLeftovers(descendants)).length > 0) {
    await new Promise((resolve) => setTimeout(resolve, 500));
  }
  // Yield to the event loop macrotask queue so libuv can process uv_close callbacks
  // for any closed watchers and killed processes before attempting directory removal.
  await new Promise((resolve) => setTimeout(resolve, 50));
  logDebug(
    'tasks',
    `deleteTask: agents exited or timed out, removing worktree for branch=${opts.branchName}`,
  );
  // After the agents are gone (nothing writes into the worktree any more) and
  // before removal. A failing teardown is reported, not fatal: blocking the
  // close on it would trap the task behind a script the user may not control.
  let teardownWarning: string | undefined;
  const worktreePath = opts.worktreePath ?? worktreePathFor(opts.projectRoot, opts.branchName);
  if (opts.teardownScript) {
    const result = await runWorktreeScript({
      worktreePath,
      projectRoot: opts.projectRoot,
      script: opts.teardownScript,
      env: {
        ...opts.teardownEnv,
        ...buildWorktreeScriptEnv({
          projectRoot: opts.projectRoot,
          worktreePath,
          branchName: opts.branchName,
        }),
      },
    });
    teardownWarning = describeWorktreeScriptFailure('Teardown', result);
  }
  // A suspend or resume script may still run there, with or without a teardown.
  await waitForWorktreeScripts(worktreePath);
  try {
    await removeWorktree(opts.projectRoot, opts.branchName, opts.deleteBranch, opts.worktreePath, {
      // A holder this app cannot end is worth telling the user about (below);
      // anything else (an IDE, Explorer, a scan) should not keep the task open.
      deferIfLocked: async () =>
        opts.keepLockedFolder === true ||
        (await findUnreachable(agentPids, descendants)).length === 0,
    });
  } catch (err) {
    // Elevated processes hide from the holder scan and ignore a kill, so a failed
    // removal says nothing useful unless they are named.
    const stuck = await findUnreachable(agentPids, descendants);
    if (stuck.length === 0) throw err;
    logWarn('tasks', 'worktree removal blocked by processes this app cannot end', {
      processes: stuck.map((row) => `${row.name} (${row.pid})`),
    });
    throw elevatedHoldersError(targetWorktree, err, stuck);
  }
  const leftoverFolder = isRemovalDeferred(targetWorktree) ? targetWorktree : undefined;
  logDebug('tasks', `deleteTask: worktree removed successfully for branch=${opts.branchName}`, {
    leftoverFolder,
  });
  notifyAgentListChanged();
  return { leftoverFolder, ...(teardownWarning ? { teardownWarning } : {}) };
}
