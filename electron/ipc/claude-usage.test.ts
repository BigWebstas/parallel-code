import fs from 'fs';
import os from 'os';
import path from 'path';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  addClaudeUsageFetcher,
  fetchClaudeUsage,
  onClaudeUsageChanged,
  parseClaudeStatusLine,
  parseClaudeUsageResponse,
  parseCreditUsage,
  readStatusLineUsage,
  recordClaudeStatusLine,
  recordClaudeUsageReport,
  requestClaudeUsageReport,
  resetClaudeUsage,
  seedClaudeUsageReport,
} from './claude-usage.js';

const NOW = 1_800_000_000_000;
const IN_AN_HOUR = NOW / 1000 + 3600;

function payload(rateLimits: unknown): unknown {
  return { session_id: 's', model: { id: 'm' }, rate_limits: rateLimits };
}

describe('parseClaudeStatusLine', () => {
  it('reads both windows in epoch seconds and clamps percentages', () => {
    expect(
      parseClaudeStatusLine(
        payload({
          five_hour: { used_percentage: 42.5, resets_at: IN_AN_HOUR },
          seven_day: { used_percentage: 120, resets_at: IN_AN_HOUR + 60 },
        }),
        NOW,
      ),
    ).toEqual({
      status: 'ok',
      fiveHour: { usedPercent: 42.5, resetsAt: IN_AN_HOUR * 1000 },
      sevenDay: { usedPercent: 100, resetsAt: (IN_AN_HOUR + 60) * 1000 },
      fetchedAt: NOW,
    });
  });

  it('keeps a window that arrives alone', () => {
    const parsed = parseClaudeStatusLine(payload({ seven_day: { used_percentage: 3 } }), NOW);
    expect(parsed).toMatchObject({
      fiveHour: null,
      sevenDay: { usedPercent: 3, resetsAt: null },
    });
  });

  it('reads a gateway spend limit once its dollar figures arrive', () => {
    expect(
      parseClaudeStatusLine(
        payload({ spend_limit: { used_percentage: 63, used_usd: 314.12, limit_usd: 500 } }),
        NOW,
      ),
    ).toMatchObject({
      creditUsage: { used: 314.12, limit: 500, currency: 'USD', usedPercent: 63 },
    });
    expect(parseClaudeStatusLine(payload({ spend_limit: { used_percentage: 63 } }), NOW)).toBe(
      null,
    );
  });

  it('returns null without rate limits, as for an API-key session', () => {
    expect(parseClaudeStatusLine({ session_id: 's' }, NOW)).toBeNull();
    expect(parseClaudeStatusLine(payload({}), NOW)).toBeNull();
    expect(parseClaudeStatusLine(payload('nope'), NOW)).toBeNull();
    expect(parseClaudeStatusLine(null, NOW)).toBeNull();
  });
});

describe('readStatusLineUsage', () => {
  afterEach(() => resetClaudeUsage());

  it('is unavailable until a session reports, then serves the last report', () => {
    expect(readStatusLineUsage(NOW).status).toBe('unavailable');
    recordClaudeStatusLine(
      payload({ five_hour: { used_percentage: 10, resets_at: IN_AN_HOUR } }),
      NOW,
    );
    expect(readStatusLineUsage(NOW + 1000)).toEqual({
      status: 'ok',
      fiveHour: { usedPercent: 10, resetsAt: IN_AN_HOUR * 1000 },
      sevenDay: null,
      fetchedAt: NOW,
    });
  });

  it('drops windows whose reset has passed', () => {
    recordClaudeStatusLine(
      payload({
        five_hour: { used_percentage: 10, resets_at: IN_AN_HOUR },
        seven_day: { used_percentage: 20, resets_at: IN_AN_HOUR + 86_400 },
      }),
      NOW,
    );
    const later = (IN_AN_HOUR + 1) * 1000;
    expect(readStatusLineUsage(later)).toMatchObject({
      fiveHour: null,
      sevenDay: { usedPercent: 20 },
    });
    expect(readStatusLineUsage((IN_AN_HOUR + 86_401) * 1000).status).toBe('unavailable');
  });

  it('reports a change only when the numbers move', () => {
    const report = payload({ five_hour: { used_percentage: 10, resets_at: IN_AN_HOUR } });
    expect(recordClaudeStatusLine(report, NOW)).toBe(true);
    expect(recordClaudeStatusLine(report, NOW + 300)).toBe(false);
    expect(
      recordClaudeStatusLine(
        payload({ five_hour: { used_percentage: 11, resets_at: IN_AN_HOUR } }),
        NOW + 600,
      ),
    ).toBe(true);
    expect(recordClaudeStatusLine({ session_id: 's' }, NOW + 900)).toBe(false);
    expect(readStatusLineUsage(NOW + 1000)).toMatchObject({ fiveHour: { usedPercent: 11 } });
  });

  it('tells the renderer at most once a minute that repeated numbers are still current', () => {
    const report = payload({ five_hour: { used_percentage: 10, resets_at: IN_AN_HOUR } });
    expect(recordClaudeStatusLine(report, NOW)).toBe(true);
    expect(recordClaudeStatusLine(report, NOW + 30_000)).toBe(false);
    expect(recordClaudeStatusLine(report, NOW + 59_000)).toBe(false);
    expect(recordClaudeStatusLine(report, NOW + 60_000)).toBe(true);
    expect(recordClaudeStatusLine(report, NOW + 61_000)).toBe(false);
    expect(readStatusLineUsage(NOW + 61_000)).toMatchObject({ fetchedAt: NOW + 61_000 });
  });

  it('keeps the newer numbers when an idle session repeats its older ones', () => {
    // An idle session's status line re-runs (cache expiry, mode change) with the
    // numbers from its last answer, after a busier session has reported higher ones.
    recordClaudeStatusLine(
      payload({
        five_hour: { used_percentage: 60, resets_at: IN_AN_HOUR },
        seven_day: { used_percentage: 30, resets_at: IN_AN_HOUR + 86_400 },
      }),
      NOW,
    );
    expect(
      recordClaudeStatusLine(
        payload({
          five_hour: { used_percentage: 20, resets_at: IN_AN_HOUR },
          seven_day: { used_percentage: 25, resets_at: IN_AN_HOUR + 86_400 },
        }),
        NOW + 1000,
      ),
    ).toBe(false);
    expect(readStatusLineUsage(NOW + 2000)).toMatchObject({
      fiveHour: { usedPercent: 60 },
      sevenDay: { usedPercent: 30 },
      fetchedAt: NOW,
    });
    recordClaudeStatusLine(
      payload({
        five_hour: { used_percentage: 60, resets_at: IN_AN_HOUR },
        seven_day: { used_percentage: 30, resets_at: IN_AN_HOUR + 86_400 },
      }),
      NOW + 3000,
    );
    expect(readStatusLineUsage(NOW + 4000)).toMatchObject({ fetchedAt: NOW + 3000 });
  });

  it('takes a lower number from a newer window', () => {
    recordClaudeStatusLine(
      payload({ five_hour: { used_percentage: 90, resets_at: IN_AN_HOUR } }),
      NOW,
    );
    recordClaudeStatusLine(
      payload({ five_hour: { used_percentage: 5, resets_at: IN_AN_HOUR + 18_000 } }),
      NOW + 1000,
    );
    // The idle session's report from the window before must not bring 90% back.
    recordClaudeStatusLine(
      payload({ five_hour: { used_percentage: 90, resets_at: IN_AN_HOUR } }),
      NOW + 2000,
    );
    expect(readStatusLineUsage(NOW + 3000)).toMatchObject({
      fiveHour: { usedPercent: 5, resetsAt: (IN_AN_HOUR + 18_000) * 1000 },
    });
  });

  it('treats a reset time that drifts a little as the same window', () => {
    recordClaudeStatusLine(
      payload({ five_hour: { used_percentage: 60, resets_at: IN_AN_HOUR } }),
      NOW,
    );
    recordClaudeStatusLine(
      payload({ five_hour: { used_percentage: 65, resets_at: IN_AN_HOUR - 1 } }),
      NOW + 1000,
    );
    recordClaudeStatusLine(
      payload({ five_hour: { used_percentage: 40, resets_at: IN_AN_HOUR + 1 } }),
      NOW + 2000,
    );
    expect(readStatusLineUsage(NOW + 3000)).toMatchObject({ fiveHour: { usedPercent: 65 } });
  });

  it('takes the newest arrival when a report has no reset time', () => {
    recordClaudeStatusLine(
      payload({ five_hour: { used_percentage: 60, resets_at: IN_AN_HOUR } }),
      NOW,
    );
    recordClaudeStatusLine(payload({ five_hour: { used_percentage: 10 } }), NOW + 1000);
    expect(readStatusLineUsage(NOW + 2000)).toMatchObject({
      fiveHour: { usedPercent: 10, resetsAt: null },
    });
  });

  it('keeps a window a later report leaves out', () => {
    recordClaudeStatusLine(
      payload({
        five_hour: { used_percentage: 10, resets_at: IN_AN_HOUR },
        seven_day: { used_percentage: 30, resets_at: IN_AN_HOUR + 86_400 },
      }),
      NOW,
    );
    recordClaudeStatusLine(
      payload({ five_hour: { used_percentage: 10, resets_at: IN_AN_HOUR } }),
      NOW + 1000,
    );
    expect(readStatusLineUsage(NOW + 2000)).toMatchObject({
      sevenDay: { usedPercent: 30 },
      fetchedAt: NOW + 1000,
    });
  });
});

describe('recordClaudeUsageReport', () => {
  afterEach(() => resetClaudeUsage());

  it('reads the /usage report a chat session fetches: percentages and ISO reset times', () => {
    const report = {
      rate_limits_available: true,
      rate_limits: {
        five_hour: { utilization: 37, resets_at: '2027-01-15T10:00:00.000Z' },
        seven_day: { utilization: 12, resets_at: '2027-01-20T08:00:00.000Z' },
      },
    };
    expect(recordClaudeUsageReport(report, NOW)).toBe(true);
    expect(readStatusLineUsage(NOW)).toMatchObject({
      status: 'ok',
      fiveHour: { usedPercent: 37, resetsAt: Date.UTC(2027, 0, 15, 10) },
      sevenDay: { usedPercent: 12, resetsAt: Date.UTC(2027, 0, 20, 8) },
      fetchedAt: NOW,
    });
  });

  it('ignores a report without plan limits, as for an API-key session', () => {
    expect(recordClaudeUsageReport({ rate_limits_available: false, rate_limits: null }, NOW)).toBe(
      false,
    );
    expect(recordClaudeUsageReport(undefined, NOW)).toBe(false);
    expect(readStatusLineUsage(NOW).status).toBe('unavailable');
  });

  it('tells the listener only when the numbers move, whichever source reported them', () => {
    const listener = vi.fn();
    const stop = onClaudeUsageChanged(listener);
    const report = { rate_limits: { five_hour: { utilization: 5, resets_at: null } } };
    recordClaudeUsageReport(report, NOW);
    recordClaudeUsageReport(report, NOW + 1000);
    recordClaudeStatusLine(payload({ five_hour: { used_percentage: 6 } }), NOW + 2000);
    expect(listener).toHaveBeenCalledTimes(2);
    stop();
    recordClaudeStatusLine(payload({ five_hour: { used_percentage: 7 } }), NOW + 3000);
    expect(listener).toHaveBeenCalledTimes(2);
  });
});

describe('Claude usage fetch schedule', () => {
  afterEach(() => {
    resetClaudeUsage();
    vi.useRealTimers();
  });

  it('fetches now, then once at the end of the gap for every turn inside it', async () => {
    vi.useFakeTimers();
    const fetcher = vi.fn(async () => {});
    addClaudeUsageFetcher(fetcher);
    requestClaudeUsageReport();
    await vi.advanceTimersByTimeAsync(10_000);
    requestClaudeUsageReport();
    await vi.advanceTimersByTimeAsync(5_000);
    requestClaudeUsageReport();
    expect(fetcher).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(15_000);
    expect(fetcher).toHaveBeenCalledTimes(2);
    await vi.advanceTimersByTimeAsync(60_000);
    expect(fetcher).toHaveBeenCalledTimes(2);
  });

  it('runs a queued catch-up through another chat when the one that asked closes', async () => {
    vi.useFakeTimers();
    const first = vi.fn(async () => {});
    const second = vi.fn(async () => {});
    addClaudeUsageFetcher(first);
    const withdrawSecond = addClaudeUsageFetcher(second);
    requestClaudeUsageReport();
    expect(second).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(10_000);
    requestClaudeUsageReport();
    withdrawSecond();
    await vi.advanceTimersByTimeAsync(20_000);
    expect(first).toHaveBeenCalledTimes(1);
    expect(second).toHaveBeenCalledTimes(1);
  });

  it('seeds an empty meter once, without delaying the first turn', () => {
    const fetcher = vi.fn(async () => {});
    addClaudeUsageFetcher(fetcher);
    seedClaudeUsageReport();
    seedClaudeUsageReport();
    expect(fetcher).toHaveBeenCalledTimes(1);
    requestClaudeUsageReport();
    expect(fetcher).toHaveBeenCalledTimes(2);
  });

  it('does not seed a meter that already has numbers', () => {
    recordClaudeStatusLine(payload({ five_hour: { used_percentage: 5 } }));
    const fetcher = vi.fn(async () => {});
    addClaudeUsageFetcher(fetcher);
    seedClaudeUsageReport();
    expect(fetcher).not.toHaveBeenCalled();
  });
});

// The shape an enterprise seat with a monthly credit limit returns (figures rounded).
const ENTERPRISE_BODY = {
  five_hour: null,
  seven_day: null,
  extra_usage: {
    is_enabled: true,
    monthly_limit: 40000,
    used_credits: 7911,
    utilization: 19.7775,
    currency: 'USD',
    decimal_places: 2,
  },
  spend: {
    used: { amount_minor: 7911, currency: 'USD', exponent: 2 },
    limit: { amount_minor: 40000, currency: 'USD', exponent: 2 },
    percent: 20,
    enabled: true,
  },
};

describe('parseCreditUsage', () => {
  it('reads the monthly allotment in dollars from extra_usage', () => {
    expect(parseCreditUsage(ENTERPRISE_BODY)).toEqual({
      used: 79.11,
      limit: 400,
      currency: 'USD',
      usedPercent: 19.7775,
    });
  });

  it('falls back to the spend object, and works out the percentage when it is missing', () => {
    expect(
      parseCreditUsage({
        spend: {
          used: { amount_minor: 5000, currency: 'EUR', exponent: 2 },
          limit: { amount_minor: 20000, exponent: 2 },
          enabled: true,
        },
      }),
    ).toEqual({ used: 50, limit: 200, currency: 'EUR', usedPercent: 25 });
  });

  it('ignores credits that are switched off and unused', () => {
    expect(
      parseCreditUsage({ extra_usage: { is_enabled: false, monthly_limit: 100, used_credits: 0 } }),
    ).toBeNull();
    expect(parseCreditUsage(null)).toBeNull();
  });
});

describe('parseClaudeUsageResponse', () => {
  it('returns credits alone when the login has no rate-limit windows', () => {
    expect(parseClaudeUsageResponse(ENTERPRISE_BODY, NOW)).toEqual({
      status: 'ok',
      fiveHour: null,
      sevenDay: null,
      creditUsage: { used: 79.11, limit: 400, currency: 'USD', usedPercent: 19.7775 },
      fetchedAt: NOW,
    });
  });

  it('reads windows spelled utilization', () => {
    expect(
      parseClaudeUsageResponse({ five_hour: { utilization: 42, resets_at: IN_AN_HOUR } }, NOW),
    ).toMatchObject({ fiveHour: { usedPercent: 42, resetsAt: IN_AN_HOUR * 1000 } });
  });

  it('returns null when the body has nothing to show', () => {
    expect(parseClaudeUsageResponse({ five_hour: null, seven_day: null }, NOW)).toBeNull();
  });
});

describe('fetchClaudeUsage', () => {
  const dirs: string[] = [];
  afterEach(() => {
    resetClaudeUsage();
    for (const dir of dirs.splice(0)) fs.rmSync(dir, { recursive: true, force: true });
  });

  function configWith(oauth: Record<string, unknown> | null): string {
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'claude-usage-'));
    dirs.push(dir);
    if (oauth)
      fs.writeFileSync(
        path.join(dir, '.credentials.json'),
        JSON.stringify({ claudeAiOauth: oauth }),
      );
    return dir;
  }

  const okCredits = {
    status: 'ok' as const,
    fiveHour: null,
    sevenDay: null,
    creditUsage: { used: 79.11, limit: 400, currency: 'USD', usedPercent: 19.8 },
    fetchedAt: NOW,
  };

  it.skipIf(process.platform === 'darwin')(
    'asks the usage endpoint with the login token when no session has reported',
    async () => {
      const request = vi.fn().mockResolvedValue(okCredits);
      const result = await fetchClaudeUsage({
        now: NOW,
        configDir: configWith({ accessToken: 'tok-123', expiresAt: NOW + 60_000 }),
        request,
      });
      expect(result).toBe(okCredits);
      expect(request).toHaveBeenCalledTimes(1);
      expect(request.mock.calls[0][0]).toMatchObject({
        url: 'https://api.anthropic.com/api/oauth/usage',
        headers: { Authorization: 'Bearer tok-123' },
      });
    },
  );

  it('never reads the login while a session has reported', async () => {
    recordClaudeStatusLine(
      payload({ five_hour: { used_percentage: 10, resets_at: IN_AN_HOUR } }),
      NOW,
    );
    const request = vi.fn();
    const result = await fetchClaudeUsage({
      now: NOW + 1000,
      configDir: configWith({ accessToken: 'tok-123', expiresAt: NOW + 60_000 }),
      request,
    });
    expect(result).toMatchObject({ status: 'ok', fiveHour: { usedPercent: 10 } });
    expect(request).not.toHaveBeenCalled();
  });

  it('keeps the status line answer for an API-key login with no credentials file', async () => {
    const request = vi.fn();
    const result = await fetchClaudeUsage({ now: NOW, configDir: configWith(null), request });
    expect(result.status).toBe('unavailable');
    expect(request).not.toHaveBeenCalled();
  });

  it('does not call out with a lapsed token', async () => {
    const request = vi.fn();
    const result = await fetchClaudeUsage({
      now: NOW,
      configDir: configWith({ accessToken: 'tok-123', expiresAt: NOW - 1 }),
      request,
    });
    expect(result.status).toBe('unavailable');
    expect(request).not.toHaveBeenCalled();
  });

  it.skipIf(process.platform === 'darwin')(
    'keeps showing the last endpoint answer once the token lapses',
    async () => {
      const request = vi.fn().mockResolvedValue(okCredits);
      await fetchClaudeUsage({
        now: NOW,
        configDir: configWith({ accessToken: 'tok-123', expiresAt: NOW + 60_000 }),
        request,
      });
      const result = await fetchClaudeUsage({
        now: NOW + 120_000,
        configDir: configWith({ accessToken: 'tok-123', expiresAt: NOW + 60_000 }),
        request,
      });
      expect(result).toBe(okCredits);
      expect(request).toHaveBeenCalledTimes(1);
    },
  );

  it.skipIf(process.platform === 'darwin')(
    'passes a failed lookup on, and shrugs off an empty one',
    async () => {
      const configDir = configWith({ accessToken: 'tok-123', expiresAt: NOW + 60_000 });
      const failed = { status: 'error' as const, message: 'login token rejected' };
      await expect(
        fetchClaudeUsage({ now: NOW, configDir, request: vi.fn().mockResolvedValue(failed) }),
      ).resolves.toBe(failed);
      const empty = { status: 'unavailable' as const, reason: 'No rate-limit windows in response' };
      const result = await fetchClaudeUsage({
        now: NOW,
        configDir,
        request: vi.fn().mockResolvedValue(empty),
      });
      expect(result).toMatchObject({
        status: 'unavailable',
        reason: expect.stringContaining('No Claude Code session'),
      });
    },
  );
});
