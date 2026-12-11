import type { AnalyticsBucket, AnalyticsSeriesPoint } from './database.types';
import { addDays, daysBetween, isValidDate, todayIn } from './dates';

export const ANALYTICS_BUCKETS: readonly AnalyticsBucket[] = ['day', 'week', 'month'];
/** analytics_overview allows `p_to − p_from ≤ 365`. */
export const ANALYTICS_MAX_SPAN_DAYS = 365;

export function validateAnalyticsRange(from: string, to: string): string | undefined {
  if (!from || !to) return 'Choose a start and an end date.';
  if (!isValidDate(from) || !isValidDate(to)) return 'Enter dates as YYYY-MM-DD.';
  if (from > to) return 'The start date must be on or before the end date.';
  if (daysBetween(from, to) > ANALYTICS_MAX_SPAN_DAYS) return 'Choose a range of at most 366 days.';
  return undefined;
}

/** The last `days` days, ending today in the organization's time zone. */
export function defaultAnalyticsRange(
  timeZone: string,
  days = 90,
  now: Date = new Date(),
): { from: string; to: string } {
  const to = todayIn(timeZone, now);
  return { from: addDays(to, -(days - 1)), to };
}

/** Day buckets over long ranges make unreadable charts; suggest a coarser bucket. */
export function suggestedBucket(from: string, to: string): AnalyticsBucket {
  const span = daysBetween(from, to);
  if (span <= 31) return 'day';
  if (span <= 180) return 'week';
  return 'month';
}

/** The completed outcomes are stacked in the chart; failures are shown in the table and totals. */
export const MOVE_SERIES = [
  { key: 'issued', label: 'Issued', color: '#2A62B8' },
  { key: 'transferred', label: 'Transferred', color: '#1B9E77' },
  { key: 'returned', label: 'Returned', color: '#D97706' },
] as const;
export type MoveKey = (typeof MOVE_SERIES)[number]['key'];

export type ChartSegment = { key: MoveKey; value: number; y0: number; y1: number };
export type ChartBar = {
  bucketStart: string;
  label: string;
  total: number;
  segments: ChartSegment[];
};

/** "Nice" upper bound for an axis (1, 2, 5 × 10ⁿ) with at least `min`. */
export function niceMax(value: number, min = 4): number {
  const v = Math.max(value, min);
  const magnitude = 10 ** Math.floor(Math.log10(v));
  for (const step of [1, 2, 2.5, 5, 10]) {
    if (step * magnitude >= v) return step * magnitude;
  }
  return 10 * magnitude;
}

export function axisTicks(max: number, count = 4): number[] {
  const step = max / count;
  return Array.from({ length: count + 1 }, (_, i) => Math.round(step * i * 100) / 100);
}

const monthFmt = new Intl.DateTimeFormat(undefined, {
  month: 'short',
  year: 'numeric',
  timeZone: 'UTC',
});
const dayFmt = new Intl.DateTimeFormat(undefined, {
  month: 'short',
  day: 'numeric',
  timeZone: 'UTC',
});

/** Bucket starts are local dates; format them without shifting through the browser's zone. */
export function bucketLabel(bucketStart: string, bucket: AnalyticsBucket): string {
  const d = new Date(`${bucketStart}T00:00:00Z`);
  if (Number.isNaN(d.getTime())) return bucketStart;
  if (bucket === 'month') return monthFmt.format(d);
  return bucket === 'week' ? `Week of ${dayFmt.format(d)}` : dayFmt.format(d);
}

export function shapeSeries(series: readonly AnalyticsSeriesPoint[], bucket: AnalyticsBucket) {
  const bars: ChartBar[] = series.map((p) => {
    let y = 0;
    const segments = MOVE_SERIES.map(({ key }) => {
      const value = Math.max(0, p[key]);
      const seg = { key, value, y0: y, y1: y + value };
      y += value;
      return seg;
    });
    return {
      bucketStart: p.bucket_start,
      label: bucketLabel(p.bucket_start, bucket),
      total: y,
      segments,
    };
  });
  const max = niceMax(Math.max(0, ...bars.map((b) => b.total)));
  return { bars, max, ticks: axisTicks(max) };
}

export function formatRate(rate: number | null | undefined): string {
  if (rate === null || rate === undefined || !Number.isFinite(rate)) return '—';
  return `${(rate * 100).toFixed(rate * 100 < 10 && rate > 0 ? 1 : 0)}%`;
}
