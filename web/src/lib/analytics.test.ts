import { describe, expect, it } from 'vitest';
import {
  axisTicks,
  bucketLabel,
  defaultAnalyticsRange,
  formatRate,
  niceMax,
  shapeSeries,
  suggestedBucket,
  validateAnalyticsRange,
} from './analytics';
import { formatMinutes } from './handovers';

describe('analytics range', () => {
  it('allows at most 366 days', () => {
    expect(validateAnalyticsRange('2026-01-01', '2027-01-01')).toBeUndefined(); // 365 days apart
    expect(validateAnalyticsRange('2026-01-01', '2027-01-02')).toMatch(/366/);
    expect(validateAnalyticsRange('2026-02-01', '2026-01-01')).toMatch(/on or before/);
    expect(validateAnalyticsRange('', '2026-01-01')).toBeDefined();
  });

  it('defaults to the last 90 days in the organization zone', () => {
    expect(defaultAnalyticsRange('UTC', 90, new Date('2026-12-11T12:00:00Z'))).toEqual({
      from: '2026-09-13',
      to: '2026-12-11',
    });
  });

  it('suggests a bucket for the span', () => {
    expect(suggestedBucket('2026-11-01', '2026-11-30')).toBe('day');
    expect(suggestedBucket('2026-07-01', '2026-11-30')).toBe('week');
    expect(suggestedBucket('2026-01-01', '2026-12-31')).toBe('month');
  });
});

describe('chart data shaping', () => {
  it('stacks issued, transferred and returned per bucket', () => {
    const { bars, max, ticks } = shapeSeries(
      [
        {
          bucket_start: '2026-10-26',
          issued: 2,
          transferred: 0,
          returned: 1,
          rejected: 3,
          cancelled: 0,
          expired: 0,
        },
        {
          bucket_start: '2026-11-02',
          issued: 5,
          transferred: 1,
          returned: 2,
          rejected: 1,
          cancelled: 1,
          expired: 0,
        },
      ],
      'week',
    );
    expect(bars[1]?.total).toBe(8);
    expect(bars[1]?.segments.map((s) => [s.key, s.y0, s.y1])).toEqual([
      ['issued', 0, 5],
      ['transferred', 5, 6],
      ['returned', 6, 8],
    ]);
    expect(bars[0]?.label).toMatch(/^Week of Oct 26/);
    expect(max).toBe(10);
    expect(ticks).toEqual([0, 2.5, 5, 7.5, 10]);
  });

  it('keeps a minimum scale for empty data', () => {
    expect(shapeSeries([], 'day').max).toBe(5);
  });

  it('rounds axes to nice numbers', () => {
    expect(niceMax(7)).toBe(10);
    expect(niceMax(13)).toBe(20);
    expect(niceMax(130)).toBe(200);
    expect(niceMax(21)).toBe(25);
    expect(axisTicks(20)).toEqual([0, 5, 10, 15, 20]);
  });

  it('formats labels, rates and durations', () => {
    expect(bucketLabel('2026-11-01', 'month')).toMatch(/Nov/);
    expect(formatRate(0.0833)).toBe('8.3%');
    expect(formatRate(0.625)).toBe('63%');
    expect(formatRate(null)).toBe('—');
    expect(formatMinutes(14)).toBe('14 min');
    expect(formatMinutes(182.25)).toBe('3 h 2 min');
    expect(formatMinutes(60 * 49)).toBe('2 d 1 h');
    expect(formatMinutes(null)).toBe('—');
  });
});
