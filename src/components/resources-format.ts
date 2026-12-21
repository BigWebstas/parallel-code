import type { ResourceGroup, ResourceSnapshot } from '../ipc/types';

/** The store fields needed to name a PTY group. */
export interface GroupNameSource {
  tasks: Record<string, { name: string } | undefined>;
  agents: Record<string, { def: { name: string } } | undefined>;
  terminals: Record<string, { name: string; agentId: string } | undefined>;
}

/** Stable identity of a group across samples. */
export function groupKey(group: ResourceGroup): string {
  const id = group.documentRun?.runId ?? group.agentId ?? group.taskId ?? '';
  return `${group.kind}:${id}`;
}

/** Human label for a group: the task (or terminal) plus what runs in it. */
export function groupLabel(group: ResourceGroup, source: GroupNameSource): string {
  if (group.kind === 'app') return 'Parallel Code';
  if (group.kind === 'other') return 'Other subprocesses';
  if (group.kind === 'document-run') {
    const file = group.documentRun?.documentPath.split(/[\\/]/).pop();
    return `Document run · ${file || 'document'}`;
  }
  const task = group.taskId ? source.tasks[group.taskId] : undefined;
  const terminal = Object.values(source.terminals).find((t) => t?.agentId === group.agentId);
  const owner = task?.name ?? terminal?.name ?? 'Closed task';
  const agentName = group.agentId ? source.agents[group.agentId]?.def.name : undefined;
  // A task's checks, scripts and servers, which run outside its agents.
  if (group.kind === 'task') return `${owner} · commands`;
  const what = group.kind === 'shell' ? 'shell' : (agentName ?? 'agent');
  return `${owner} · ${what}`;
}

/**
 * Share of the whole machine. The backend reports percent of one core (top's
 * convention), which reads as 2400% on a busy 24-core machine.
 */
export function cpuShare(percentOfOneCore: number, cpuCount: number): number {
  return percentOfOneCore / Math.max(1, cpuCount);
}

export function formatCpu(percentOfOneCore: number, cpuCount: number): string {
  const share = cpuShare(percentOfOneCore, cpuCount);
  return `${share < 10 ? share.toFixed(1) : Math.round(share)}%`;
}

/** Everything the app and its agents use, summed over all groups. */
export function snapshotTotals(snapshot: ResourceSnapshot): {
  cpuPercent: number;
  memoryBytes: number;
} {
  return snapshot.groups.reduce(
    (sum, group) => ({
      cpuPercent: sum.cpuPercent + group.cpuPercent,
      memoryBytes: sum.memoryBytes + group.memoryBytes,
    }),
    { cpuPercent: 0, memoryBytes: 0 },
  );
}

/**
 * A normal agent tree is a few dozen processes. Past this, something inside it
 * (a looping script, a watcher that never waits for its last run) is starting
 * processes faster than they exit, which can swamp the machine.
 */
export const RUNAWAY_PROCESS_COUNT = 150;

/** The agent or shell tree with the most processes, when it is past the runaway limit. */
export function runawayGroup(
  snapshot: ResourceSnapshot,
  limit = RUNAWAY_PROCESS_COUNT,
): ResourceGroup | null {
  let worst: ResourceGroup | null = null;
  for (const group of snapshot.groups) {
    if (group.kind !== 'agent' && group.kind !== 'shell') continue;
    if (group.processes.length < limit) continue;
    if (!worst || group.processes.length > worst.processes.length) worst = group;
  }
  return worst;
}

export function formatBytes(bytes: number): string {
  const mb = bytes / 1024 ** 2;
  if (mb < 1024) return `${Math.round(mb)} MB`;
  return `${(mb / 1024).toFixed(1)} GB`;
}
