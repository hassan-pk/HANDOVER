import type { HandoverType, ReportFilters } from './database.types';
import { validateDateRange, HANDOVER_STATUSES, HANDOVER_TYPES } from './handoverQuery';
import { ASSET_STATUSES } from './assetQuery';

export const REPORT_KINDS = ['assets', 'members', 'departments', 'handovers'] as const;
export type ReportKind = (typeof REPORT_KINDS)[number];

export type ReportFilterKey = keyof ReportFilters;

/** Supported `p_filters` keys per report (reports.md §Filters). Anything else is refused. */
export const REPORT_FILTER_KEYS: Record<ReportKind, readonly ReportFilterKey[]> = {
  assets: ['from', 'to', 'department_id', 'location_id', 'category', 'status', 'include_archived'],
  members: ['from', 'to', 'department_id', 'status'],
  departments: ['from', 'to', 'department_id'],
  handovers: ['from', 'to', 'department_id', 'location_id', 'category', 'status', 'type'],
};

export const REPORT_STATUS_OPTIONS: Record<ReportKind, readonly string[]> = {
  assets: ASSET_STATUSES,
  members: ['active', 'suspended', 'removed'],
  departments: [],
  handovers: HANDOVER_STATUSES,
};

/** Form values; '' means "not set". */
export type ReportFilterValues = {
  from: string;
  to: string;
  department_id: string;
  location_id: string;
  category: string;
  status: string;
  type: HandoverType | '';
  include_archived: boolean;
};

export const EMPTY_REPORT_FILTERS: ReportFilterValues = {
  from: '',
  to: '',
  department_id: '',
  location_id: '',
  category: '',
  status: '',
  type: '',
  include_archived: false,
};

export type ReportFilterErrors = Partial<Record<'range' | 'category' | 'status' | 'type', string>>;

export function validateReportFilters(
  kind: ReportKind,
  values: ReportFilterValues,
): ReportFilterErrors {
  const errors: ReportFilterErrors = {};
  const range = validateDateRange(values.from, values.to);
  if (range) errors.range = range;
  const keys = REPORT_FILTER_KEYS[kind];
  if (keys.includes('category') && values.category.trim().length > 60) {
    errors.category = 'Use at most 60 characters.';
  }
  if (
    keys.includes('status') &&
    values.status &&
    !REPORT_STATUS_OPTIONS[kind].includes(values.status)
  ) {
    errors.status = 'Choose a status from the list.';
  }
  if (
    keys.includes('type') &&
    values.type &&
    !(HANDOVER_TYPES as readonly string[]).includes(values.type)
  ) {
    errors.type = 'Choose a type from the list.';
  }
  return errors;
}

/** Builds `p_filters` with only the keys this report supports and only the values that are set. */
export function buildReportFilters(kind: ReportKind, values: ReportFilterValues): ReportFilters {
  const keys = new Set(REPORT_FILTER_KEYS[kind]);
  const out: ReportFilters = {};
  if (keys.has('from') && values.from) out.from = values.from;
  if (keys.has('to') && values.to) out.to = values.to;
  if (keys.has('department_id') && values.department_id) out.department_id = values.department_id;
  if (keys.has('location_id') && values.location_id) out.location_id = values.location_id;
  const category = values.category.trim();
  if (keys.has('category') && category) out.category = category;
  if (keys.has('status') && values.status) out.status = values.status;
  if (keys.has('type') && values.type) out.type = values.type;
  if (keys.has('include_archived') && values.include_archived) out.include_archived = true;
  return out;
}

export function reportFiltersFromSearchParams(params: URLSearchParams): ReportFilterValues {
  const type = params.get('type') ?? '';
  return {
    from: params.get('from') ?? '',
    to: params.get('to') ?? '',
    department_id: params.get('department') ?? '',
    location_id: params.get('location') ?? '',
    category: params.get('category') ?? '',
    status: params.get('status') ?? '',
    type: (HANDOVER_TYPES as readonly string[]).includes(type) ? (type as HandoverType) : '',
    include_archived: params.get('archived') === '1',
  };
}

export function reportFiltersToSearchParams(values: ReportFilterValues): URLSearchParams {
  const p = new URLSearchParams();
  if (values.from) p.set('from', values.from);
  if (values.to) p.set('to', values.to);
  if (values.department_id) p.set('department', values.department_id);
  if (values.location_id) p.set('location', values.location_id);
  if (values.category.trim()) p.set('category', values.category.trim());
  if (values.status) p.set('status', values.status);
  if (values.type) p.set('type', values.type);
  if (values.include_archived) p.set('archived', '1');
  return p;
}

/** Column order of each report (reports.md), used as the CSV header row. */
export const REPORT_COLUMNS: Record<ReportKind, readonly string[]> = {
  assets: [
    'asset_id',
    'asset_tag',
    'name',
    'category',
    'brand',
    'model',
    'serial_number',
    'condition',
    'status',
    'location_id',
    'location',
    'department_id',
    'department',
    'holder_member_id',
    'holder_name',
    'holder_department',
    'held_since',
    'days_with_current_holder',
    'last_handover_at',
    'handovers_in_range',
    'open_discrepancies',
    'created_at',
    'archived_at',
  ],
  members: [
    'member_id',
    'full_name',
    'email',
    'role',
    'status',
    'department_id',
    'department',
    'job_title',
    'employee_code',
    'assets_held',
    'handovers_sent',
    'handovers_received',
    'pending_actions',
    'rejected_count',
    'discrepancies_reported',
    'last_activity_at',
  ],
  departments: [
    'department_id',
    'department',
    'archived_at',
    'members',
    'assets_held',
    'handovers_in_range',
    'open_discrepancies',
  ],
  handovers: [
    'handover_id',
    'receipt_number',
    'type',
    'status',
    'asset_id',
    'asset_tag',
    'asset_name',
    'asset_category',
    'sender_member_id',
    'sender_name',
    'receiver_member_id',
    'receiver_name',
    'location_id',
    'location',
    'initiated_at',
    'completed_at',
    'finalized_at',
    'duration_to_confirm_minutes',
    'receiver_decision',
    'discrepancy_count',
    'open_discrepancy_count',
  ],
};

export const EXPORT_COLUMNS = [
  'id',
  'asset_tag',
  'name',
  'category',
  'brand',
  'model',
  'serial_number',
  'description',
  'condition',
  'status',
  'location',
  'department',
  'created_at',
  'updated_at',
  'archived_at',
] as const;
