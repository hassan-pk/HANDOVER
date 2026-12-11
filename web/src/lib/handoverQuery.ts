import type { HandoverStatus, HandoverType } from './database.types';
import { addDays, isValidDate, startOfDayInZone } from './dates';
import { DEFAULT_PAGE_SIZE, PAGE_SIZES, pageRange } from './assetQuery';

export const HANDOVER_TYPES: readonly HandoverType[] = ['issue', 'transfer', 'return'];
export const HANDOVER_STATUSES: readonly HandoverStatus[] = [
  'pending',
  'completed',
  'rejected',
  'cancelled',
  'expired',
];

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export const isUuid = (value: string) => UUID_RE.test(value);

export type HandoverListFilters = {
  /** Receipt number search (partial, case-insensitive). */
  search: string;
  type: HandoverType | '';
  status: HandoverStatus | '';
  /** Initiation date range, YYYY-MM-DD in the organization's time zone, inclusive. */
  from: string;
  to: string;
  /** An asset id. */
  asset: string;
  /** A member id: handovers where they are the sender or the receiver. */
  person: string;
  page: number;
  pageSize: number;
};

export const DEFAULT_HANDOVER_FILTERS: HandoverListFilters = {
  search: '',
  type: '',
  status: '',
  from: '',
  to: '',
  asset: '',
  person: '',
  page: 1,
  pageSize: DEFAULT_PAGE_SIZE,
};

/** The PostgREST builder methods the handover list needs (the real builder satisfies it). */
export type HandoverFilterableQuery<Q> = {
  eq(column: string, value: string): Q;
  gte(column: string, value: string): Q;
  lt(column: string, value: string): Q;
  or(filters: string): Q;
  ilike(column: string, pattern: string): Q;
  order(column: string, options: { ascending: boolean }): Q;
  range(from: number, to: number): Q;
};

/** Escapes LIKE metacharacters so receipt searches match literally. */
export function likeContains(search: string): string {
  return `%${search.replace(/[\\%_]/g, (ch) => `\\${ch}`)}%`;
}

/** Applies filters, newest first, and pagination to a `handovers` select of one organization. */
export function applyHandoverListQuery<Q extends HandoverFilterableQuery<Q>>(
  query: Q,
  organizationId: string,
  filters: HandoverListFilters,
  timeZone: string,
): Q {
  let q = query.eq('organization_id', organizationId);
  if (filters.type) q = q.eq('type', filters.type);
  if (filters.status) q = q.eq('status', filters.status);
  if (filters.asset && isUuid(filters.asset)) q = q.eq('asset_id', filters.asset);
  if (filters.person && isUuid(filters.person)) {
    q = q.or(`sender_member_id.eq.${filters.person},receiver_member_id.eq.${filters.person}`);
  }
  if (filters.from && isValidDate(filters.from)) {
    q = q.gte('created_at', startOfDayInZone(filters.from, timeZone));
  }
  if (filters.to && isValidDate(filters.to)) {
    q = q.lt('created_at', startOfDayInZone(addDays(filters.to, 1), timeZone));
  }
  const search = filters.search.trim();
  if (search) q = q.ilike('receipt_number', likeContains(search));
  q = q.order('created_at', { ascending: false }).order('id', { ascending: true });
  const { from, to } = pageRange(filters.page, filters.pageSize);
  return q.range(from, to);
}

/** Error for a from/to pair, or undefined when it is fine. */
export function validateDateRange(from: string, to: string): string | undefined {
  if (from && !isValidDate(from)) return 'Enter the start date as YYYY-MM-DD.';
  if (to && !isValidDate(to)) return 'Enter the end date as YYYY-MM-DD.';
  if (from && to && from > to) return 'The start date must be on or before the end date.';
  return undefined;
}

export function handoverFiltersFromSearchParams(params: URLSearchParams): HandoverListFilters {
  const type = params.get('type') ?? '';
  const status = params.get('status') ?? '';
  const from = params.get('from') ?? '';
  const to = params.get('to') ?? '';
  const asset = params.get('asset') ?? '';
  const person = params.get('person') ?? '';
  const page = Number.parseInt(params.get('page') ?? '', 10);
  const pageSize = Number.parseInt(params.get('size') ?? '', 10);
  return {
    search: params.get('q') ?? '',
    type: (HANDOVER_TYPES as readonly string[]).includes(type) ? (type as HandoverType) : '',
    status: (HANDOVER_STATUSES as readonly string[]).includes(status)
      ? (status as HandoverStatus)
      : '',
    from: isValidDate(from) ? from : '',
    to: isValidDate(to) ? to : '',
    asset: isUuid(asset) ? asset : '',
    person: isUuid(person) ? person : '',
    page: Number.isFinite(page) && page > 0 ? page : 1,
    pageSize: (PAGE_SIZES as readonly number[]).includes(pageSize) ? pageSize : DEFAULT_PAGE_SIZE,
  };
}

export function handoverFiltersToSearchParams(filters: HandoverListFilters): URLSearchParams {
  const params = new URLSearchParams();
  if (filters.search.trim()) params.set('q', filters.search);
  if (filters.type) params.set('type', filters.type);
  if (filters.status) params.set('status', filters.status);
  if (filters.from) params.set('from', filters.from);
  if (filters.to) params.set('to', filters.to);
  if (filters.asset) params.set('asset', filters.asset);
  if (filters.person) params.set('person', filters.person);
  if (filters.page > 1) params.set('page', String(filters.page));
  if (filters.pageSize !== DEFAULT_PAGE_SIZE) params.set('size', String(filters.pageSize));
  return params;
}
