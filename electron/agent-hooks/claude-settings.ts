import { PROJECT_CHAT_GUARD_MATCHER } from './project-chat-guard.js';

/**
 * Builds the `--settings` JSON handed to every Claude Code launch. Hooks from
 * a `--settings` file merge with the user's own hooks rather than replacing
 * them, so this never touches `~/.claude/settings.json`.
 */

import fs from 'fs';
import path from 'path';

/** Hook wall-clock budget. The script answers in milliseconds; this only caps a wedged curl. */
export const HOOK_TIMEOUT_SECONDS = 10;

/** Events that carry a `tool_name` and therefore need a matcher. */
const TOOL_EVENTS = ['PostToolUseFailure', 'PermissionRequest'];
/**
 * Every hook launches a shell, `cmd.exe` and `curl` on Windows, so firing one
 * for each tool call piles processes up across agents. Read-only lookups are
 * the most frequent calls and the least informative: they rarely prompt, and
 * the agent is already `working` from the events around them. Everything else
 * still reports.
 */
const QUIET_TOOLS = ['Read', 'Grep', 'Glob', 'LS', 'NotebookRead'];
export const BUSY_TOOL_MATCHER = `^(?!(?:${QUIET_TOOLS.join('|')})$).*`;
const BUSY_TOOL_EVENTS = ['PreToolUse', 'PostToolUse'];
const TURN_EVENTS = ['SessionStart', 'UserPromptSubmit', 'Stop', 'StopFailure'];
// Not status on their own: they tell a lead turn's end from a sub-agent still running.
const SUBAGENT_EVENTS = ['SubagentStart', 'SubagentStop'];
// idle_prompt is a turn boundary signal; the rest all mean "blocked on the human".
const NOTIFICATION_MATCHER =
  'permission_prompt|idle_prompt|agent_needs_input|elicitation_dialog|elicitation_url_dialog';

/** The shell Claude Code runs a hook command through on Windows. */
export type WindowsHookShell = 'bash' | 'powershell';

interface CommandHook {
  type: 'command';
  command: string;
  timeout: number;
  shell?: WindowsHookShell;
}

interface HookGroup {
  matcher?: string;
  hooks: CommandHook[];
}

/** The `statusLine` setting; the keys other than `command` are the user's and pass through. */
export interface StatusLineSetting {
  type: 'command';
  command: string;
  padding?: number;
  refreshInterval?: number;
  hideVimModeIndicator?: boolean;
}

export interface ClaudeHookSettings {
  hooks: Record<string, HookGroup[]>;
  statusLine?: StatusLineSetting;
}

function commandHook(scriptPath: string): CommandHook {
  return {
    type: 'command',
    command: `/bin/sh ${shellQuote(scriptPath)}`,
    timeout: HOOK_TIMEOUT_SECONDS,
  };
}

/** Quote for `/bin/sh` so a userData path with spaces survives. */
export function shellQuote(value: string): string {
  return `'${value.replace(/'/g, `'\\''`)}'`;
}

/**
 * The shell Claude Code will run hooks through on Windows, found the way
 * Claude Code finds it: `CLAUDE_CODE_GIT_BASH_PATH`, else the `bin\bash.exe`
 * of a Git for Windows install whose `git.exe` is on PATH. Scans PATH with
 * file checks rather than `where`, which would block the main process.
 */
export function detectWindowsHookShell(
  env: NodeJS.ProcessEnv = process.env,
  exists: (file: string) => boolean = fs.existsSync,
): WindowsHookShell {
  const configured = env.CLAUDE_CODE_GIT_BASH_PATH;
  if (configured) return exists(configured) ? 'bash' : 'powershell';
  const dirs = (env.PATH ?? env.Path ?? '').split(';').filter(Boolean);
  const found = dirs.some(
    (dir) =>
      exists(path.win32.join(dir, 'git.exe')) &&
      exists(path.win32.join(dir, '..', 'bin', 'bash.exe')),
  );
  return found ? 'bash' : 'powershell';
}

/**
 * Hook command that runs the hook script. POSIX uses `/bin/sh`. On Windows
 * Claude Code runs hook commands through Git Bash, or PowerShell without it;
 * the settings pin that shell and the command runs the batch script in it:
 *  - bash: Git Bash rewrites `/d` and `/c` into drive paths, which would start
 *    an interactive cmd.exe reading the hook payload as commands — the
 *    MSYS_NO_PATHCONV and MSYS2_ARG_CONV_EXCL prefixes turn that rewriting off.
 *  - powershell: `&` runs the quoted path. If bash ever gets this command it
 *    is a syntax error, so it fails closed rather than running anything.
 */
export function hookCommand(
  hookScriptPath: string,
  platform: NodeJS.Platform = process.platform,
  windowsShell: WindowsHookShell = 'powershell',
): string {
  if (platform === 'win32') {
    const quoted = `"${hookScriptPath}"`;
    return windowsShell === 'bash'
      ? `MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL='*' cmd.exe /d /c ${quoted}`
      : `& ${quoted}`;
  }
  return `/bin/sh ${shellQuote(hookScriptPath)}`;
}

/**
 * The app's status line, running the user's own one (if any) after it. A
 * `--settings` file replaces the user's `statusLine` outright, display options
 * and all, so those are carried over with the command.
 */
export function buildStatusLineSetting(
  scriptPath: string,
  user: StatusLineSetting | null,
  platform: NodeJS.Platform = process.platform,
): StatusLineSetting {
  // On Windows the command runs in Git Bash, where backslashes in a path only
  // survive by luck; forward slashes are the form every MSYS tool accepts.
  const file = platform === 'win32' ? scriptPath.split('\\').join('/') : scriptPath;
  const script = `/bin/sh ${shellQuote(file)}`;
  if (!user) return { type: 'command', command: script };
  return { ...user, command: `${script} ${shellQuote(user.command)}` };
}

export function buildClaudeHookSettings(
  hookScriptPath: string,
  guardScriptPath: string,
  platform: NodeJS.Platform = process.platform,
  windowsShell: WindowsHookShell = 'powershell',
  statusLine?: StatusLineSetting,
): ClaudeHookSettings {
  const hook: CommandHook = {
    type: 'command',
    command: hookCommand(hookScriptPath, platform, windowsShell),
    timeout: HOOK_TIMEOUT_SECONDS,
    ...(platform === 'win32' ? { shell: windowsShell } : {}),
  };
  const hooks: Record<string, HookGroup[]> = {};
  for (const event of [...TURN_EVENTS, ...SUBAGENT_EVENTS]) hooks[event] = [{ hooks: [hook] }];
  for (const event of TOOL_EVENTS) hooks[event] = [{ matcher: '*', hooks: [hook] }];
  for (const event of BUSY_TOOL_EVENTS) {
    hooks[event] = [{ matcher: BUSY_TOOL_MATCHER, hooks: [hook] }];
  }
  // Every launch gets the guard; it refuses edits only in Project chat's session.
  // The guard is a POSIX shell script: on Windows it only runs through Git Bash.
  if (platform !== 'win32' || windowsShell === 'bash') {
    const file = platform === 'win32' ? guardScriptPath.split('\\').join('/') : guardScriptPath;
    hooks.PreToolUse.push({
      matcher: PROJECT_CHAT_GUARD_MATCHER,
      hooks: [
        {
          ...commandHook(file),
          ...(platform === 'win32' ? { shell: windowsShell } : {}),
        },
      ],
    });
  }
  hooks.Notification = [{ matcher: NOTIFICATION_MATCHER, hooks: [hook] }];
  return statusLine ? { hooks, statusLine } : { hooks };
}
