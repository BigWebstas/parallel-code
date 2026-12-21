import fs from 'fs';
import os from 'os';
import path from 'path';
import type { CreditUsage, UsageResult, UsageWindow } from './shared-types.js';
import { warn as logWarn, errMessage } from '../log.js';
import { clampPercent, finite, parseResetsAt, requestUsage } from './usage-shared.js';

/**
 * The rate-limit windows Claude Code shows under `/usage`, as the CLI itself
 * reports them to the status line command the app registers (`rate_limits` in
 * the status line's stdin JSON). The CLI sends those numbers only to Pro/Max
 * logins (or behind a gateway with a spend limit), and only after a session's
 * first response. Chat sessions run no status line; they ask their CLI for its `/usage`
 * report on connect and after a turn instead (`recordClaudeUsageReport`).
 *
 * Enterprise logins get no `rate_limits`, yet have a dollar allotment of their
 * own. When no session has reported, `fetchClaudeUsage` falls back to the same
 * OAuth usage endpoint the CLI calls, using the login's access token from the
 * credentials file, and shows that allotment. A login that never needs the
 * fallback is never read.
 */

const USAGE_URL = 'https://api.anthropic.com/api/oauth/usage';

interface RateWindowJson {
  used_percentage?: unknown;
  resets_at?: unknown;
}

interface SpendLimitJson extends RateWindowJson {
  used_usd?: unknown;
  limit_usd?: unknown;
}

let latest: Extract<UsageResult, { status: 'ok' }> | null = null;
/** The last usage endpoint answer, kept for the stretch when the login token has lapsed. */
let lastFetched: Extract<UsageResult, { status: 'ok' }> | null = null;
let changeListeners = new Set<() => void>();
let lastNoticeAt = -Infinity;

// A repeat of the kept numbers still moves "Updated …" in the bar, but the status
// line repeats on every streamed update, so the renderer hears of that this often at most.
const CONFIRMED_NOTICE_MS = 60_000;

/** Calls `listener` whenever the kept windows change. Returns the unsubscribe. */
export function onClaudeUsageChanged(listener: () => void): () => void {
  changeListeners.add(listener);
  return () => changeListeners.delete(listener);
}

function parseWindow(value: unknown): UsageWindow | null {
  if (typeof value !== 'object' || value === null) return null;
  const raw = value as RateWindowJson;
  const usedPercent = finite(raw.used_percentage);
  if (usedPercent === null) return null;
  return { usedPercent: clampPercent(usedPercent), resetsAt: parseResetsAt(raw.resets_at) };
}

/** A gateway spend limit, once the CLI has its dollar figures; the percentage alone arrives first. */
function parseSpendLimit(value: unknown): CreditUsage | null {
  if (typeof value !== 'object' || value === null) return null;
  const raw = value as SpendLimitJson;
  const used = finite(raw.used_usd);
  if (used === null) return null;
  const percent = finite(raw.used_percentage);
  return {
    used,
    limit: finite(raw.limit_usd),
    currency: 'USD',
    usedPercent: percent !== null ? clampPercent(percent) : null,
  };
}

/** Reads the `rate_limits` of a status line payload. Null when it carries none. */
export function parseClaudeStatusLine(body: unknown, now = Date.now()): UsageResult | null {
  if (typeof body !== 'object' || body === null) return null;
  const limits = (body as { rate_limits?: unknown }).rate_limits;
  if (typeof limits !== 'object' || limits === null) return null;
  const raw = limits as { five_hour?: unknown; seven_day?: unknown; spend_limit?: unknown };
  const fiveHour = parseWindow(raw.five_hour);
  const sevenDay = parseWindow(raw.seven_day);
  const creditUsage = parseSpendLimit(raw.spend_limit);
  if (!fiveHour && !sevenDay && !creditUsage) return null;
  return {
    status: 'ok',
    fiveHour,
    sevenDay,
    ...(creditUsage ? { creditUsage } : {}),
    fetchedAt: now,
  };
}

function sameWindow(a: UsageWindow | null, b: UsageWindow | null): boolean {
  return a?.usedPercent === b?.usedPercent && a?.resetsAt === b?.resetsAt;
}

function sameCredit(a: CreditUsage | null | undefined, b: CreditUsage | null | undefined): boolean {
  return (
    a?.used === b?.used &&
    a?.limit === b?.limit &&
    a?.currency === b?.currency &&
    a?.usedPercent === b?.usedPercent
  );
}

// A window starts no earlier than the previous one resets and lasts at least five
// hours, so resets this close together are one window reported with some drift.
const SAME_WINDOW_MS = 60 * 60_000;

/**
 * The fresher of two reports of one window. Every session re-sends the numbers
 * from its own last answer whenever its status line re-runs, idle ones too (on
 * prompt-cache expiry, a mode change), so arrival order says nothing about age.
 * Usage only grows within a window and a later window resets later, so the
 * later window wins, then the higher share.
 * shortcut: no account identity in the payload, so after switching to a login
 * with less usage (or a mid-window reduction) the old numbers stay until their
 * window resets — key reports by session and age them out if that matters.
 */
function newerWindow(kept: UsageWindow | null, next: UsageWindow | null): UsageWindow | null {
  if (!kept || !next) return kept ?? next;
  // Without a reset time the order cannot be told; the newest arrival wins, as before.
  if (kept.resetsAt === null || next.resetsAt === null) return next;
  if (Math.abs(kept.resetsAt - next.resetsAt) > SAME_WINDOW_MS) {
    return kept.resetsAt > next.resetsAt ? kept : next;
  }
  return kept.usedPercent > next.usedPercent ? kept : next;
}

/** Whether a report repeats the kept numbers for every window it carries. */
function confirmsKept(report: UsageWindow | null, kept: UsageWindow | null): boolean {
  return report === null || sameWindow(report, kept);
}

/**
 * Records a status line payload, keeping per window the freshest numbers any
 * session has reported. Returns true, and tells the listeners, when the windows
 * changed or a confirmation makes a minute-old report current: the status line
 * re-runs on every update of a streaming session, almost always with the same numbers.
 */
export function recordClaudeStatusLine(body: unknown, now = Date.now()): boolean {
  const changed = record(parseClaudeStatusLine(body, now), now);
  if (changed) {
    lastNoticeAt = now;
    changeListeners.forEach((listener) => listener());
  }
  return changed;
}

function record(parsed: UsageResult | null, now: number): boolean {
  if (parsed?.status !== 'ok') return false;
  const fiveHour = newerWindow(latest?.fiveHour ?? null, parsed.fiveHour);
  const sevenDay = newerWindow(latest?.sevenDay ?? null, parsed.sevenDay);
  const merged = { ...parsed, fiveHour, sevenDay };
  if (
    !latest ||
    !sameWindow(latest.fiveHour, fiveHour) ||
    !sameWindow(latest.sevenDay, sevenDay) ||
    !sameCredit(latest.creditUsage, parsed.creditUsage)
  ) {
    latest = merged;
    return true;
  }
  // A session confirming the kept numbers makes them current; an older repeat does not.
  if (confirmsKept(parsed.fiveHour, fiveHour) && confirmsKept(parsed.sevenDay, sevenDay)) {
    latest = merged;
    return now - lastNoticeAt >= CONFIRMED_NOTICE_MS;
  }
  return false;
}

interface ReportWindowJson {
  utilization?: unknown;
  resets_at?: unknown;
}

function reportWindow(value: unknown): RateWindowJson | undefined {
  if (typeof value !== 'object' || value === null) return undefined;
  const raw = value as ReportWindowJson;
  return { used_percentage: raw.utilization, resets_at: raw.resets_at };
}

/**
 * Records the CLI's `/usage` report (the SDK's get-usage control reply) as if a
 * status line had sent it: the same windows, as percentages with ISO reset times.
 * A report without plan limits (API key, Bedrock, Vertex) records nothing.
 */
export function recordClaudeUsageReport(report: unknown, now = Date.now()): boolean {
  if (typeof report !== 'object' || report === null) return false;
  const limits = (report as { rate_limits?: unknown }).rate_limits;
  if (typeof limits !== 'object' || limits === null) return false;
  const raw = limits as { five_hour?: unknown; seven_day?: unknown };
  return recordClaudeStatusLine(
    {
      rate_limits: {
        five_hour: reportWindow(raw.five_hour),
        seven_day: reportWindow(raw.seven_day),
      },
    },
    now,
  );
}

// The report comes from the claude.ai usage endpoint; with many chats finishing
// turns at once, one fetch in this gap is current enough.
const REPORT_GAP_MS = 30_000;

/** Fetches and records a `/usage` report through one live chat; never rejects. */
type UsageFetcher = () => Promise<void>;

const fetchers = new Set<UsageFetcher>();
let lastFetchAt = -Infinity;
let catchUp: ReturnType<typeof setTimeout> | undefined;
let seeded = false;

/** The newest live chat. Any will do: chats share the app's Claude login. */
function newestFetcher(): UsageFetcher | undefined {
  return [...fetchers].pop();
}

function fetchNow(now: number): void {
  const fetcher = newestFetcher();
  if (!fetcher) return;
  lastFetchAt = now;
  void fetcher();
}

/** Offers a live chat to fetch reports through. Returns the withdrawal, for when it closes. */
export function addClaudeUsageFetcher(fetcher: UsageFetcher): () => void {
  fetchers.add(fetcher);
  return () => fetchers.delete(fetcher);
}

/**
 * Asks for a report after a turn: now if the gap allows, else one shared catch-up
 * at its end, so a turn that ends inside the gap still counts. The catch-up runs
 * through whichever chat is still live then, so closing a chat cannot drop it.
 */
export function requestClaudeUsageReport(now = Date.now()): void {
  if (catchUp) return;
  const wait = lastFetchAt + REPORT_GAP_MS - now;
  if (wait <= 0) {
    fetchNow(now);
    return;
  }
  catchUp = setTimeout(() => {
    catchUp = undefined;
    fetchNow(Date.now());
  }, wait);
}

/**
 * Fills an empty meter once, when the first chat connects, without using up the
 * gap: that chat's first turn would otherwise wait for the gap to end.
 */
export function seedClaudeUsageReport(): void {
  if (seeded || latest) return;
  seeded = true;
  const fetcher = newestFetcher();
  if (fetcher) void fetcher();
}

/** Forgets the last report, the fetch schedule and the listeners. For tests. */
export function resetClaudeUsage(): void {
  latest = null;
  lastFetched = null;
  changeListeners = new Set();
  lastNoticeAt = -Infinity;
  fetchers.clear();
  lastFetchAt = -Infinity;
  clearTimeout(catchUp);
  catchUp = undefined;
  seeded = false;
}

function current(window: UsageWindow | null, now: number): UsageWindow | null {
  // The CLI drops a window once it resets, so a passed reset means a stale number.
  return window && window.resetsAt !== null && window.resetsAt <= now ? null : window;
}

/** The last windows a Claude Code session reported, minus any that have since reset. */
export function readStatusLineUsage(now = Date.now()): UsageResult {
  if (!latest) {
    return { status: 'unavailable', reason: 'No Claude Code session has reported usage yet' };
  }
  const fiveHour = current(latest.fiveHour, now);
  const sevenDay = current(latest.sevenDay, now);
  if (!fiveHour && !sevenDay && !latest.creditUsage) {
    return { status: 'unavailable', reason: 'Claude Code usage windows have reset' };
  }
  return { ...latest, fiveHour, sevenDay };
}

// --- Dollar allotment from the usage endpoint (enterprise and other logins without rate limits) ---

interface RawSpendMinor {
  amount_minor?: unknown;
  currency?: unknown;
  exponent?: unknown;
}

interface RawSpend {
  used?: RawSpendMinor | null;
  limit?: RawSpendMinor | null;
  percent?: unknown;
  enabled?: unknown;
}

interface RawExtraUsage {
  is_enabled?: unknown;
  monthly_limit?: unknown;
  used_credits?: unknown;
  utilization?: unknown;
  currency?: unknown;
  decimal_places?: unknown;
}

/** Credits a login has spent against its monthly limit, from either spelling the endpoint uses. */
export function parseCreditUsage(body: unknown): CreditUsage | null {
  if (typeof body !== 'object' || body === null) return null;
  const raw = body as { extra_usage?: unknown; spend?: unknown };

  if (typeof raw.extra_usage === 'object' && raw.extra_usage !== null) {
    const eu = raw.extra_usage as RawExtraUsage;
    const divisor = 10 ** (typeof eu.decimal_places === 'number' ? eu.decimal_places : 2);
    const rawUsed = finite(eu.used_credits);
    const rawLimit = finite(eu.monthly_limit);
    const used = rawUsed !== null ? rawUsed / divisor : null;
    const limit = rawLimit !== null ? rawLimit / divisor : null;
    const percent = finite(eu.utilization);
    if (used !== null && (eu.is_enabled === true || used > 0)) {
      const calculated = limit !== null && limit > 0 ? clampPercent((used / limit) * 100) : null;
      return {
        used,
        limit,
        currency: typeof eu.currency === 'string' && eu.currency ? eu.currency : 'USD',
        usedPercent: percent !== null ? clampPercent(percent) : calculated,
      };
    }
  }

  if (typeof raw.spend === 'object' && raw.spend !== null) {
    const sp = raw.spend as RawSpend;
    const usedMinor = finite(sp.used?.amount_minor);
    const exponent = typeof sp.used?.exponent === 'number' ? sp.used.exponent : 2;
    const used = usedMinor !== null ? usedMinor / 10 ** exponent : null;
    const limitMinor = finite(sp.limit?.amount_minor);
    const limitExponent = typeof sp.limit?.exponent === 'number' ? sp.limit.exponent : exponent;
    const limit = limitMinor !== null ? limitMinor / 10 ** limitExponent : null;
    const percent = finite(sp.percent);
    if (used !== null && (sp.enabled === true || used > 0)) {
      const calculated = limit !== null && limit > 0 ? clampPercent((used / limit) * 100) : null;
      return {
        used,
        limit,
        currency:
          typeof sp.used?.currency === 'string' && sp.used.currency ? sp.used.currency : 'USD',
        usedPercent: percent !== null ? clampPercent(percent) : calculated,
      };
    }
  }
  return null;
}

/** The endpoint spells a window's percentage `utilization`; the status line spells it `used_percentage`. */
function parseEndpointWindow(value: unknown): UsageWindow | null {
  if (typeof value !== 'object' || value === null) return null;
  const raw = value as { utilization?: unknown; used_percentage?: unknown; resets_at?: unknown };
  const usedPercent = finite(raw.utilization) ?? finite(raw.used_percentage);
  if (usedPercent === null) return null;
  return { usedPercent: clampPercent(usedPercent), resetsAt: parseResetsAt(raw.resets_at) };
}

/** Parses the usage endpoint body. Null when it carries neither a window nor credits. */
export function parseClaudeUsageResponse(body: unknown, now = Date.now()): UsageResult | null {
  if (typeof body !== 'object' || body === null) return null;
  const raw = body as { five_hour?: unknown; seven_day?: unknown };
  const fiveHour = parseEndpointWindow(raw.five_hour);
  const sevenDay = parseEndpointWindow(raw.seven_day);
  const creditUsage = parseCreditUsage(body);
  if (!fiveHour && !sevenDay && !creditUsage) return null;
  return {
    status: 'ok',
    fiveHour,
    sevenDay,
    ...(creditUsage ? { creditUsage } : {}),
    fetchedAt: now,
  };
}

export function claudeConfigDir(env: NodeJS.ProcessEnv = process.env): string {
  return env.CLAUDE_CONFIG_DIR || path.join(os.homedir(), '.claude');
}

/** The login's access token and when it lapses, from a credentials JSON document. */
export function parseAccessToken(json: string): { token: string; expiresAt: number | null } | null {
  try {
    const parsed = JSON.parse(json) as {
      claudeAiOauth?: { accessToken?: unknown; expiresAt?: unknown };
    };
    const oauth = parsed?.claudeAiOauth;
    const token = oauth?.accessToken;
    if (typeof token !== 'string' || token.length === 0) return null;
    return { token, expiresAt: finite(oauth?.expiresAt) };
  } catch {
    return null;
  }
}

async function readCredentials(configDir: string): Promise<string | null> {
  // macOS keeps the live token in the keychain, which this does not read.
  if (process.platform === 'darwin') return null;
  const file = path.join(configDir, '.credentials.json');
  try {
    return await fs.promises.readFile(file, 'utf8');
  } catch (err) {
    if ((err as NodeJS.ErrnoException).code !== 'ENOENT') {
      logWarn('claude-usage', 'credentials file unreadable', { file, err: errMessage(err) });
    }
    return null;
  }
}

export interface FetchClaudeUsageOptions {
  now?: number;
  configDir?: string;
  /** The HTTP call; injectable so tests never reach the network. */
  request?: typeof requestUsage;
}

/**
 * What a session's status line last reported, or, when none has, the login's
 * dollar allotment from the usage endpoint. A lapsed token is not refreshed
 * here (that would rotate the CLI's login): a running Claude Code session
 * refreshes the file, and until then the status line's own answer stands.
 */
export async function fetchClaudeUsage(opts: FetchClaudeUsageOptions = {}): Promise<UsageResult> {
  const now = opts.now ?? Date.now();
  const reported = readStatusLineUsage(now);
  if (reported.status === 'ok') return reported;

  const json = await readCredentials(opts.configDir ?? claudeConfigDir());
  const credentials = json ? parseAccessToken(json) : null;
  if (!credentials) return reported;
  if (credentials.expiresAt !== null && credentials.expiresAt <= now) {
    // Between sessions the token lapses and the bar would vanish; the last
    // answer (with its own fetchedAt) is a better view than none.
    return lastFetched ?? reported;
  }

  const fetched = await (opts.request ?? requestUsage)({
    scope: 'claude-usage',
    agent: 'Claude Code',
    url: USAGE_URL,
    headers: {
      Authorization: `Bearer ${credentials.token}`,
      'anthropic-beta': 'oauth-2025-04-20',
      // Only the CLI talks to this endpoint; present as it does so we get the same response.
      'User-Agent': 'claude-code/2.1.0',
    },
    parse: (body) => parseClaudeUsageResponse(body, now),
  });
  if (fetched.status === 'ok') lastFetched = fetched;
  // An empty lookup should not hide the more specific status line reason.
  return fetched.status === 'unavailable' ? reported : fetched;
}
