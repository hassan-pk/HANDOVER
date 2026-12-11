import type { AssetStatus } from './database.types';

/** Columns searched by the free-text box (matches the assets_search_idx expression). */
export const SEARCH_COLUMNS = ['name', 'asset_tag', 'serial_number', 'brand', 'model'] as const;

export const SORT_FIELDS = [
  'name',
  'asset_tag',
  'category',
  'status',
  'updated_at',
  'created_at',
] as const;
export type SortField = (typeof SORT_FIELDS)[number];

export const ASSET_STATUSES: readonly AssetStatus[] = [
  'available',
  'assigned',
  'maintenance',
  'retired',
  'lost',
];

export const PAGE_SIZES = [25, 50, 100] as const;
export const DEFAULT_PAGE_SIZE = 25;

/** Location filter value for assets without a location. */
export const NO_LOCATION = 'none';

export type AssetListFilters = {
  search: string;
  status: AssetStatus | '';
  category: string;
  /** A location id, NO_LOCATION, or '' for any. */
  location: string;
  archived: boolean;
  sort: SortField;
  ascending: boolean;
  page: number; // 1-based
  pageSize: number;
};

export const DEFAULT_FILTERS: AssetListFilters = {
  search: '',
  status: '',
  category: '',
  location: '',
  archived: false,
  sort: 'name',
  ascending: true,
  page: 1,
  pageSize: DEFAULT_PAGE_SIZE,
};

/**
 * The PostgREST builder methods the list query needs. Typed structurally so the builder can be
 * unit-tested with a recording fake, and so the real supabase-js builder satisfies it.
 */
export type FilterableQuery<Q> = {
  eq(column: string, value: string): Q;
  is(column: string, value: null): Q;
  not(column: string, operator: string, value: null): Q;
  or(filters: string): Q;
  order(column: string, options: { ascending: boolean; nullsFirst?: boolean }): Q;
  range(from: number, to: number): Q;
};

/**
 * Escapes user text for use inside a PostgREST `or=(col.ilike."…")` value.
 *
 * 1. LIKE metacharacters `\`, `%`, `_` are backslash-escaped so they match literally.
 *    (`*` is PostgREST's wildcard; it is removed so it cannot widen the match.)
 * 2. The pattern is double-quoted so commas, dots, colons and parentheses are taken literally;
 *    inside quotes `\` and `"` must be escaped again.
 */
export function ilikeOrValue(search: string): string {
  const like = search.replace(/\*/g, '').replace(/[\\%_]/g, (ch) => `\\${ch}`);
  const pattern = `*${like}*`;
  return `"${pattern.replace(/[\\"]/g, (ch) => `\\${ch}`)}"`;
}

/** `name.ilike."*q*",asset_tag.ilike."*q*",…` or null when the search is blank. */
export function buildSearchFilter(search: string): string | null {
  const trimmed = search.trim().replace(/\s+/g, ' ');
  if (!trimmed || !trimmed.replace(/\*/g, '')) return null;
  const value = ilikeOrValue(trimmed);
  return SEARCH_COLUMNS.map((column) => `${column}.ilike.${value}`).join(',');
}

export function pageRange(page: number, pageSize: number): { from: number; to: number } {
  const safeSize = Math.max(1, Math.floor(pageSize));
  const safePage = Math.max(1, Math.floor(page));
  const from = (safePage - 1) * safeSize;
  return { from, to: from + safeSize - 1 };
}

export function pageCount(total: number, pageSize: number): number {
  return Math.max(1, Math.ceil(total / Math.max(1, pageSize)));
}

/** Applies search, filters, sort and pagination to an `assets` select for one organization. */
export function applyAssetListQuery<Q extends FilterableQuery<Q>>(
  query: Q,
  organizationId: string,
  filters: AssetListFilters,
): Q {
  let q = query.eq('organization_id', organizationId);

  q = filters.archived ? q.not('archived_at', 'is', null) : q.is('archived_at', null);

  if (filters.status) q = q.eq('status', filters.status);
  if (filters.category) q = q.eq('category', filters.category);
  if (filters.location === NO_LOCATION) q = q.is('location_id', null);
  else if (filters.location) q = q.eq('location_id', filters.location);

  const search = buildSearchFilter(filters.search);
  if (search) q = q.or(search);

  q = q.order(filters.sort, { ascending: filters.ascending });
  // Stable tiebreaker so pages never repeat or skip rows.
  if (filters.sort !== 'name') q = q.order('name', { ascending: true });
  q = q.order('id', { ascending: true });

  const { from, to } = pageRange(filters.page, filters.pageSize);
  return q.range(from, to);
}

/** Reads list filters from URL search params, ignoring anything malformed. */
export function filtersFromSearchParams(params: URLSearchParams): AssetListFilters {
  const status = params.get('status') ?? '';
  const sort = params.get('sort') ?? '';
  const page = Number.parseInt(params.get('page') ?? '', 10);
  const pageSize = Number.parseInt(params.get('size') ?? '', 10);
  return {
    search: params.get('q') ?? '',
    status: (ASSET_STATUSES as readonly string[]).includes(status) ? (status as AssetStatus) : '',
    category: params.get('category') ?? '',
    location: params.get('location') ?? '',
    archived: params.get('archived') === '1',
    sort: (SORT_FIELDS as readonly string[]).includes(sort)
      ? (sort as SortField)
      : DEFAULT_FILTERS.sort,
    ascending: params.get('dir') !== 'desc',
    page: Number.isFinite(page) && page > 0 ? page : 1,
    pageSize: (PAGE_SIZES as readonly number[]).includes(pageSize) ? pageSize : DEFAULT_PAGE_SIZE,
  };
}

/** Inverse of filtersFromSearchParams; omits defaults to keep URLs short. */
export function filtersToSearchParams(filters: AssetListFilters): URLSearchParams {
  const params = new URLSearchParams();
  if (filters.search.trim()) params.set('q', filters.search);
  if (filters.status) params.set('status', filters.status);
  if (filters.category) params.set('category', filters.category);
  if (filters.location) params.set('location', filters.location);
  if (filters.archived) params.set('archived', '1');
  if (filters.sort !== DEFAULT_FILTERS.sort) params.set('sort', filters.sort);
  if (!filters.ascending) params.set('dir', 'desc');
  if (filters.page > 1) params.set('page', String(filters.page));
  if (filters.pageSize !== DEFAULT_PAGE_SIZE) params.set('size', String(filters.pageSize));
  return params;
}
