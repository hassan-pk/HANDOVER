import { describe, expect, it } from 'vitest';
import {
  applyHandoverListQuery,
  DEFAULT_HANDOVER_FILTERS,
  handoverFiltersFromSearchParams,
  handoverFiltersToSearchParams,
  likeContains,
  validateDateRange,
  type HandoverFilterableQuery,
} from './handoverQuery';
import { startOfDayInZone, isValidDate, addDays, todayIn } from './dates';

class FakeQuery implements HandoverFilterableQuery<FakeQuery> {
  calls: string[] = [];
  private rec(s: string) {
    this.calls.push(s);
    return this;
  }
  eq(c: string, v: string) {
    return this.rec(`eq ${c} ${v}`);
  }
  gte(c: string, v: string) {
    return this.rec(`gte ${c} ${v}`);
  }
  lt(c: string, v: string) {
    return this.rec(`lt ${c} ${v}`);
  }
  or(f: string) {
    return this.rec(`or ${f}`);
  }
  ilike(c: string, p: string) {
    return this.rec(`ilike ${c} ${p}`);
  }
  order(c: string, o: { ascending: boolean }) {
    return this.rec(`order ${c} ${o.ascending ? 'asc' : 'desc'}`);
  }
  range(a: number, b: number) {
    return this.rec(`range ${a} ${b}`);
  }
}

const PERSON = '11111111-2222-4333-8444-555555555555';
const ASSET = 'aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee';

describe('handover list query', () => {
  it('scopes to the organization, newest first, first page by default', () => {
    const q = applyHandoverListQuery(new FakeQuery(), 'org', DEFAULT_HANDOVER_FILTERS, 'UTC');
    expect(q.calls).toEqual([
      'eq organization_id org',
      'order created_at desc',
      'order id asc',
      'range 0 24',
    ]);
  });

  it('applies type, status, asset, person, receipt search and a zoned date range', () => {
    const q = applyHandoverListQuery(
      new FakeQuery(),
      'org',
      {
        ...DEFAULT_HANDOVER_FILTERS,
        type: 'transfer',
        status: 'completed',
        asset: ASSET,
        person: PERSON,
        search: 'HO-2026_1%',
        from: '2026-11-01',
        to: '2026-11-30',
        page: 3,
        pageSize: 50,
      },
      'Asia/Karachi',
    );
    expect(q.calls).toEqual([
      'eq organization_id org',
      'eq type transfer',
      'eq status completed',
      `eq asset_id ${ASSET}`,
      `or sender_member_id.eq.${PERSON},receiver_member_id.eq.${PERSON}`,
      'gte created_at 2026-10-31T19:00:00.000Z',
      'lt created_at 2026-11-30T19:00:00.000Z',
      'ilike receipt_number %HO-2026\\_1\\%%',
      'order created_at desc',
      'order id asc',
      'range 100 149',
    ]);
  });

  it('never puts a non-uuid person into the or= filter', () => {
    const q = applyHandoverListQuery(
      new FakeQuery(),
      'org',
      { ...DEFAULT_HANDOVER_FILTERS, person: 'x),status.eq.pending' },
      'UTC',
    );
    expect(q.calls.some((c) => c.startsWith('or '))).toBe(false);
  });

  it('escapes LIKE wildcards', () => {
    expect(likeContains('a_b%c\\')).toBe('%a\\_b\\%c\\\\%');
  });

  it('round-trips through the URL and drops malformed values', () => {
    const filters = {
      ...DEFAULT_HANDOVER_FILTERS,
      search: 'HO-1',
      status: 'pending' as const,
      from: '2026-01-01',
      person: PERSON,
      page: 2,
    };
    expect(handoverFiltersFromSearchParams(handoverFiltersToSearchParams(filters))).toEqual(
      filters,
    );
    const bad = handoverFiltersFromSearchParams(
      new URLSearchParams('status=done&type=steal&from=2026-02-30&asset=1&page=-2&size=7'),
    );
    expect(bad).toEqual(DEFAULT_HANDOVER_FILTERS);
  });

  it('validates date ranges', () => {
    expect(validateDateRange('', '')).toBeUndefined();
    expect(validateDateRange('2026-12-01', '2026-11-01')).toMatch(/on or before/);
    expect(validateDateRange('2026-13-01', '')).toMatch(/start date/);
  });
});

describe('dates', () => {
  it('checks real calendar dates', () => {
    expect(isValidDate('2026-02-28')).toBe(true);
    expect(isValidDate('2026-02-30')).toBe(false);
    expect(isValidDate('26-2-1')).toBe(false);
  });
  it('adds days across months', () => {
    expect(addDays('2026-12-31', 1)).toBe('2027-01-01');
  });
  it('finds local midnight in a zone, including DST zones', () => {
    expect(startOfDayInZone('2026-07-01', 'America/New_York')).toBe('2026-07-01T04:00:00.000Z');
    expect(startOfDayInZone('2026-01-01', 'America/New_York')).toBe('2026-01-01T05:00:00.000Z');
    expect(startOfDayInZone('2026-01-01', 'Not/AZone')).toBe('2026-01-01T00:00:00.000Z');
  });
  it('knows today in a zone', () => {
    expect(todayIn('Asia/Tokyo', new Date('2026-12-10T20:00:00Z'))).toBe('2026-12-11');
  });
});
