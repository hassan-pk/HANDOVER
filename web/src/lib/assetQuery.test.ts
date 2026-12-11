import { describe, expect, it } from 'vitest';
import {
  applyAssetListQuery,
  buildSearchFilter,
  DEFAULT_FILTERS,
  filtersFromSearchParams,
  filtersToSearchParams,
  ilikeOrValue,
  NO_LOCATION,
  pageCount,
  pageRange,
  type FilterableQuery,
} from './assetQuery';

/** Records the builder calls, like supabase-js would turn them into a PostgREST URL. */
class FakeQuery implements FilterableQuery<FakeQuery> {
  calls: string[] = [];
  eq(c: string, v: string) {
    this.calls.push(`eq ${c} ${v}`);
    return this;
  }
  is(c: string, v: null) {
    this.calls.push(`is ${c} ${String(v)}`);
    return this;
  }
  not(c: string, op: string, v: null) {
    this.calls.push(`not ${c} ${op} ${String(v)}`);
    return this;
  }
  or(f: string) {
    this.calls.push(`or ${f}`);
    return this;
  }
  order(c: string, o: { ascending: boolean }) {
    this.calls.push(`order ${c} ${o.ascending ? 'asc' : 'desc'}`);
    return this;
  }
  range(from: number, to: number) {
    this.calls.push(`range ${from} ${to}`);
    return this;
  }
}

describe('search filter', () => {
  it('searches name, tag, serial, brand and model', () => {
    expect(buildSearchFilter('dell')).toBe(
      'name.ilike."*dell*",asset_tag.ilike."*dell*",serial_number.ilike."*dell*",brand.ilike."*dell*",model.ilike."*dell*"',
    );
  });

  it('ignores blank searches and lone wildcards', () => {
    expect(buildSearchFilter('   ')).toBeNull();
    expect(buildSearchFilter('**')).toBeNull();
  });

  it('collapses whitespace', () => {
    expect(buildSearchFilter('  mac   book ')).toContain('"*mac book*"');
  });

  it('quotes PostgREST syntax characters so they cannot inject filters', () => {
    expect(ilikeOrValue('a,b.c(d):e')).toBe('"*a,b.c(d):e*"');
    expect(ilikeOrValue('x),id.eq.(1')).toBe('"*x),id.eq.(1*"');
  });

  it('escapes LIKE metacharacters, quotes and backslashes', () => {
    expect(ilikeOrValue('50%')).toBe('"*50\\\\%*"');
    expect(ilikeOrValue('a_b')).toBe('"*a\\\\_b*"');
    expect(ilikeOrValue('say "hi"')).toBe('"*say \\"hi\\"*"');
    expect(ilikeOrValue('c:\\temp')).toBe('"*c:\\\\\\\\temp*"');
    expect(ilikeOrValue('a*b')).toBe('"*ab*"');
  });
});

describe('pagination', () => {
  it('computes inclusive PostgREST ranges', () => {
    expect(pageRange(1, 25)).toEqual({ from: 0, to: 24 });
    expect(pageRange(3, 50)).toEqual({ from: 100, to: 149 });
    expect(pageRange(0, 25)).toEqual({ from: 0, to: 24 });
  });

  it('counts pages, with at least one', () => {
    expect(pageCount(0, 25)).toBe(1);
    expect(pageCount(25, 25)).toBe(1);
    expect(pageCount(26, 25)).toBe(2);
  });
});

describe('applyAssetListQuery', () => {
  it('scopes to the organization and active assets by default', () => {
    const q = applyAssetListQuery(new FakeQuery(), 'org-1', DEFAULT_FILTERS);
    expect(q.calls).toEqual([
      'eq organization_id org-1',
      'is archived_at null',
      'order name asc',
      'order id asc',
      'range 0 24',
    ]);
  });

  it('applies every filter, sort and page', () => {
    const q = applyAssetListQuery(new FakeQuery(), 'org-1', {
      ...DEFAULT_FILTERS,
      search: 'hp',
      status: 'maintenance',
      category: 'Laptop',
      location: 'loc-1',
      archived: true,
      sort: 'updated_at',
      ascending: false,
      page: 2,
      pageSize: 50,
    });
    expect(q.calls).toEqual([
      'eq organization_id org-1',
      'not archived_at is null',
      'eq status maintenance',
      'eq category Laptop',
      'eq location_id loc-1',
      `or ${buildSearchFilter('hp') ?? ''}`,
      'order updated_at desc',
      'order name asc',
      'order id asc',
      'range 50 99',
    ]);
  });

  it('filters assets without a location', () => {
    const q = applyAssetListQuery(new FakeQuery(), 'org-1', {
      ...DEFAULT_FILTERS,
      location: NO_LOCATION,
    });
    expect(q.calls).toContain('is location_id null');
  });
});

describe('URL round-trip', () => {
  it('omits defaults and restores the same filters', () => {
    expect(filtersToSearchParams(DEFAULT_FILTERS).toString()).toBe('');
    const filters = {
      ...DEFAULT_FILTERS,
      search: 'dell',
      status: 'lost' as const,
      archived: true,
      sort: 'created_at' as const,
      ascending: false,
      page: 4,
      pageSize: 100,
    };
    expect(filtersFromSearchParams(filtersToSearchParams(filters))).toEqual(filters);
  });

  it('ignores malformed values', () => {
    const f = filtersFromSearchParams(
      new URLSearchParams('status=stolen&sort=drop&page=-2&size=7'),
    );
    expect(f.status).toBe('');
    expect(f.sort).toBe('name');
    expect(f.page).toBe(1);
    expect(f.pageSize).toBe(25);
  });
});
