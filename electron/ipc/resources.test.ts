import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const { readProcessTable, readWindowsProcessTable, getAppMetrics, getChatProcessRoots } =
  vi.hoisted(() => ({
    readProcessTable: vi.fn(),
    readWindowsProcessTable: vi.fn(),
    getAppMetrics: vi.fn(() => [] as unknown[]),
    getChatProcessRoots: vi.fn(() => [] as unknown[]),
  }));

vi.mock('electron', () => ({ app: { getAppMetrics } }));
vi.mock('./windows-process-table.js', () => ({ readWindowsProcessTable }));
vi.mock('./pty.js', () => ({ getPtyProcessRoots: () => [] }));
vi.mock('../chat/sessions.js', () => ({ getChatProcessRoots }));
vi.mock('./process-stats.js', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./process-stats.js')>()),
  readProcessTable,
}));

function setPlatform(platform: NodeJS.Platform): void {
  Object.defineProperty(process, 'platform', { value: platform });
}

describe('getResourceSnapshot', () => {
  const originalPlatform = Object.getOwnPropertyDescriptor(process, 'platform');

  beforeEach(() => {
    vi.resetModules();
    setPlatform('linux');
    readProcessTable.mockReset().mockResolvedValue([]);
    getAppMetrics.mockReset().mockReturnValue([]);
    getChatProcessRoots.mockReset().mockReturnValue([]);
    readWindowsProcessTable.mockReset();
  });

  afterEach(() => {
    if (originalPlatform) Object.defineProperty(process, 'platform', originalPlatform);
  });

  it('on Windows groups the PowerShell process table, not just Electron metrics', async () => {
    setPlatform('win32');
    getAppMetrics.mockReturnValue([
      { pid: process.pid, type: 'Browser', name: 'Main', cpu: {}, memory: {} },
    ]);
    readWindowsProcessTable.mockResolvedValue([
      { pid: process.pid, ppid: 1, name: 'Parallel Code', memoryBytes: 5000, cpuSeconds: 1 },
      { pid: 77, ppid: process.pid, name: 'node', memoryBytes: 3000, cpuSeconds: 1 },
    ]);
    const { getResourceSnapshot } = await import('./resources.js');
    const snapshot = await getResourceSnapshot();
    expect(readProcessTable).not.toHaveBeenCalled();
    expect(snapshot.groups.find((group) => group.kind === 'app')?.processes).toMatchObject([
      { pid: process.pid, name: 'Main', memoryBytes: 5000 },
    ]);
    expect(snapshot.groups.find((group) => group.kind === 'other')?.processes).toMatchObject([
      { pid: 77, name: 'node', memoryBytes: 3000 },
    ]);
  });

  it('on Windows falls back to Electron metrics when the process table cannot be read', async () => {
    setPlatform('win32');
    readWindowsProcessTable.mockRejectedValue(new Error('no powershell'));
    getAppMetrics.mockReturnValue([
      {
        pid: process.pid,
        type: 'Browser',
        name: 'Main',
        cpu: { percentCPUUsage: 3 },
        memory: { workingSetSize: 2048 },
      },
    ]);
    const { getResourceSnapshot } = await import('./resources.js');
    const snapshot = await getResourceSnapshot();
    expect(snapshot.groups.find((group) => group.kind === 'app')?.processes).toEqual([
      { pid: process.pid, name: 'Main', cpuPercent: 3, memoryBytes: 2048 * 1024 },
    ]);
  });

  it('counts a chat agent and what it runs toward its task, not as other subprocesses', async () => {
    const row = (pid: number, ppid: number) => ({ pid, ppid, name: `p${pid}`, memoryBytes: 1 });
    readProcessTable.mockResolvedValue([
      row(500, process.pid),
      row(501, 500),
      row(600, process.pid),
    ]);
    getChatProcessRoots.mockReturnValue([
      { agentId: 'chat', taskId: 'task', isShell: false, pid: 500 },
    ]);
    const { getResourceSnapshot } = await import('./resources.js');
    const { groups } = await getResourceSnapshot();
    const pids = (kind: string) =>
      groups
        .find((g) => g.kind === kind)
        ?.processes.map((p) => p.pid)
        .sort();
    expect(groups.find((g) => g.kind === 'agent')).toMatchObject({
      agentId: 'chat',
      taskId: 'task',
    });
    expect(pids('agent')).toEqual([500, 501]);
    expect(pids('other')).toEqual([600]);
  });

  it('counts a process the app runs for a task, and its children, toward the task', async () => {
    const row = (pid: number, ppid: number) => ({ pid, ppid, name: `p${pid}`, memoryBytes: 1 });
    readProcessTable.mockResolvedValue([
      row(700, process.pid),
      row(701, 700),
      row(600, process.pid),
    ]);
    const { registerOwnedProcess } = await import('./process-owners.js');
    const unregister = registerOwnedProcess(700, { kind: 'task', taskId: 'task' });
    const { getResourceSnapshot } = await import('./resources.js');
    const { groups } = await getResourceSnapshot();
    unregister();
    const task = groups.find((g) => g.kind === 'task');
    expect(task).toMatchObject({ taskId: 'task', agentId: null });
    expect(task?.processes.map((p) => p.pid).sort()).toEqual([700, 701]);
    expect(groups.find((g) => g.kind === 'other')?.processes.map((p) => p.pid)).toEqual([600]);
  });

  it('shares one sample between overlapping and back-to-back callers', async () => {
    const { getResourceSnapshot } = await import('./resources.js');
    const [a, b] = await Promise.all([getResourceSnapshot(), getResourceSnapshot()]);
    const c = await getResourceSnapshot();
    expect(readProcessTable).toHaveBeenCalledTimes(1);
    expect(b).toBe(a);
    expect(c).toBe(a);
  });

  it('samples again once the minimum gap has passed', async () => {
    vi.useFakeTimers();
    const { getResourceSnapshot } = await import('./resources.js');
    await getResourceSnapshot();
    vi.advanceTimersByTime(600);
    await getResourceSnapshot();
    expect(readProcessTable).toHaveBeenCalledTimes(2);
    vi.useRealTimers();
  });
});
