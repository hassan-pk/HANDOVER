import { useMemo, useState, type ReactNode } from 'react';
import { Link, NavLink, useParams, useSearchParams } from 'react-router';
import { useOrg } from '../../org/OrgContext';
import { useReport, type ReportRowMap } from '../../data/reports';
import { useNamedAll } from '../../data/team';
import { useCategories } from '../../data/assets';
import {
  buildReportFilters,
  REPORT_COLUMNS,
  REPORT_FILTER_KEYS,
  REPORT_KINDS,
  REPORT_STATUS_OPTIONS,
  reportFiltersFromSearchParams,
  reportFiltersToSearchParams,
  validateReportFilters,
  type ReportFilterValues,
  type ReportKind,
} from '../../lib/reportFilters';
import { HANDOVER_TYPES } from '../../lib/handoverQuery';
import {
  DECISION_LABEL,
  HANDOVER_STATUS_LABEL,
  HANDOVER_TYPE_LABEL,
  formatMinutes,
} from '../../lib/handovers';
import { CONDITION_LABEL, formatDate, formatDateTime, statusLabel } from '../../lib/format';
import { csvBlob, csvFileName, toCsv } from '../../lib/csv';
import { downloadBlob } from '../../lib/qr';
import type { HandoverStatus } from '../../lib/database.types';
import { EmptyState, PageHeader } from '../../components/Card';
import { CheckboxField, InlineDate, InlineSelect } from '../../components/Field';
import { ErrorAlert } from '../../components/Alert';
import { Badge, HandoverStatusBadge, RoleBadge, StatusBadge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { Icon } from '../../components/Icon';
import { LoadingBlock } from '../../components/Loading';
import { Pagination } from '../../components/Pagination';
import { Table, TD, TH } from '../../components/Table';
import NotFoundPage from '../NotFoundPage';

const KIND_LABEL: Record<ReportKind, string> = {
  assets: 'Items',
  members: 'Members',
  departments: 'Departments',
  handovers: 'Handovers',
};

const KIND_DESCRIPTION: Record<ReportKind, string> = {
  assets:
    'Every item with its holder, time with the current holder and activity. The date range only scopes “handovers in range”.',
  members:
    'Every member with what they hold and their handover activity. The date range scopes the activity counts.',
  departments:
    'Members, holdings and activity per department. A handover between two departments counts for each.',
  handovers: 'Handovers started in the date range, newest first.',
};

const PAGE_SIZE = 50;

export default function ReportsPage() {
  const { kind = 'assets' } = useParams();
  const { current } = useOrg();
  if (!(REPORT_KINDS as readonly string[]).includes(kind)) return <NotFoundPage />;
  return <Report key={`${current.organization.id}:${kind}`} kind={kind as ReportKind} />;
}

function Report({ kind }: { kind: ReportKind }) {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const [params, setParams] = useSearchParams();
  const values = useMemo(() => reportFiltersFromSearchParams(params), [params]);
  const errors = validateReportFilters(kind, values);
  const valid = Object.keys(errors).length === 0;
  const filters = useMemo(() => buildReportFilters(kind, values), [kind, values]);
  const report = useReport(kind, orgId, filters, valid);
  const [page, setPage] = useState(1);
  // While a changed filter loads, or is invalid, `report.data` still holds the previous rows. They
  // stay on screen (dimmed), but must not be exported as if they matched the filters shown.
  const ready = valid && report.isSuccess && !report.isPlaceholderData;
  const rows = valid && !report.isError ? (report.data ?? []) : [];
  const visible = rows.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE);

  function update(patch: Partial<ReportFilterValues>) {
    setPage(1);
    setParams(reportFiltersToSearchParams({ ...values, ...patch }), { replace: true });
  }

  function download() {
    if (!ready) return;
    const columns = REPORT_COLUMNS[kind].map((key) => ({ key }));
    downloadBlob(
      csvBlob(toCsv(rows as unknown as Record<string, string>[], columns)),
      csvFileName(`${kind}-report`),
    );
  }

  return (
    <>
      <PageHeader
        title="Reports"
        description="Read-only reports over the handover ledger. Times are in your local time zone; date filters use the organization’s."
        actions={
          <Button variant="secondary" onClick={download} disabled={!ready || rows.length === 0}>
            <Icon name="download" className="size-4" />
            Download CSV
          </Button>
        }
      />
      <nav
        aria-label="Report"
        className="-mx-1 mb-3 flex [scrollbar-width:none] gap-1.5 overflow-x-auto px-1 py-1"
      >
        {REPORT_KINDS.map((k) => (
          <NavLink
            key={k}
            to={`/reports/${k}`}
            className={({ isActive }) =>
              `inline-flex min-h-11 shrink-0 items-center rounded-[13px] px-4 text-[15px] font-semibold ${
                isActive ? 'bg-blue text-white' : 'text-ink-soft hover:bg-white'
              }`
            }
          >
            {KIND_LABEL[k]}
          </NavLink>
        ))}
      </nav>
      <p className="mb-4 text-[15px] text-ink-muted">{KIND_DESCRIPTION[kind]}</p>

      <div className="rounded-panel bg-white">
        <Filters
          // The category box keeps a draft; a new value from the URL replaces it.
          key={values.category}
          kind={kind}
          values={values}
          update={update}
        />
        {Object.values(errors).length > 0 && (
          <p className="px-5 pb-3 text-[15px] text-error-700" role="alert">
            {Object.values(errors).join(' ')}
          </p>
        )}
        {report.isError ? (
          <div className="p-5">
            <ErrorAlert error={report.error} />
          </div>
        ) : !valid ? (
          <EmptyState title="Fix the filters to run the report" />
        ) : report.isPending ? (
          <LoadingBlock label="Running report" padding="py-16" />
        ) : rows.length === 0 ? (
          <EmptyState title="No rows">Nothing matches these filters.</EmptyState>
        ) : (
          <ReportTable kind={kind} rows={visible} dimmed={report.isPlaceholderData} />
        )}
        <Pagination
          page={page}
          pageSize={PAGE_SIZE}
          total={rows.length}
          onPage={setPage}
          extra="CSV contains every row and column"
        />
      </div>
    </>
  );
}

function Filters({
  kind,
  values,
  update,
}: {
  kind: ReportKind;
  values: ReportFilterValues;
  update: (patch: Partial<ReportFilterValues>) => void;
}) {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const keys = REPORT_FILTER_KEYS[kind];
  const departments = useNamedAll(orgId, 'departments', keys.includes('department_id'));
  const locations = useNamedAll(orgId, 'locations', keys.includes('location_id'));
  const categories = useCategories(orgId);
  const [category, setCategory] = useState(values.category);
  const has = (k: (typeof keys)[number]) => keys.includes(k);

  return (
    <div className="flex flex-wrap items-center gap-2 p-4 sm:px-5 sm:pt-5">
      <InlineDate label="From" value={values.from} onChange={(from) => update({ from })} />
      <InlineDate label="To" value={values.to} onChange={(to) => update({ to })} />
      {has('department_id') && (
        <InlineSelect
          label="Department"
          value={values.department_id}
          onChange={(e) => update({ department_id: e.target.value })}
        >
          <option value="">All departments</option>
          {(departments.data ?? []).map((d) => (
            <option key={d.id} value={d.id}>
              {d.name}
              {d.archived_at ? ' (archived)' : ''}
            </option>
          ))}
        </InlineSelect>
      )}
      {has('location_id') && (
        <InlineSelect
          label="Location"
          value={values.location_id}
          onChange={(e) => update({ location_id: e.target.value })}
        >
          <option value="">All locations</option>
          {(locations.data ?? []).map((l) => (
            <option key={l.id} value={l.id}>
              {l.name}
              {l.archived_at ? ' (archived)' : ''}
            </option>
          ))}
        </InlineSelect>
      )}
      {has('category') && (
        <form
          onSubmit={(e) => {
            e.preventDefault();
            update({ category });
          }}
          className="inline-flex max-sm:flex-[1_1_44%]"
        >
          <label className="inline-flex w-full">
            <span className="sr-only">Category</span>
            <input
              list={`${kind}-categories`}
              value={category}
              maxLength={60}
              placeholder="Any category"
              onChange={(e) => setCategory(e.target.value)}
              onBlur={() => category !== values.category && update({ category })}
              className="h-12 w-44 rounded-[14px] border border-outline bg-white px-4 text-ink placeholder:text-ink-muted focus:border-blue focus:ring-2 focus:ring-blue/30 max-sm:w-full focus:outline-none"
            />
          </label>
          <datalist id={`${kind}-categories`}>
            {(categories.data ?? []).map((c) => (
              <option key={c} value={c} />
            ))}
          </datalist>
        </form>
      )}
      {has('status') && (
        <InlineSelect
          label="Status"
          value={values.status}
          onChange={(e) => update({ status: e.target.value })}
        >
          <option value="">All statuses</option>
          {REPORT_STATUS_OPTIONS[kind].map((s) => (
            <option key={s} value={s}>
              {kind === 'handovers' ? HANDOVER_STATUS_LABEL[s as HandoverStatus] : statusLabel(s)}
            </option>
          ))}
        </InlineSelect>
      )}
      {has('type') && (
        <InlineSelect
          label="Type"
          value={values.type}
          onChange={(e) => update({ type: e.target.value as ReportFilterValues['type'] })}
        >
          <option value="">All types</option>
          {HANDOVER_TYPES.map((t) => (
            <option key={t} value={t}>
              {HANDOVER_TYPE_LABEL[t]}
            </option>
          ))}
        </InlineSelect>
      )}
      {has('include_archived') && (
        <div className="ml-1">
          <CheckboxField
            label="Include archived"
            checked={values.include_archived}
            onChange={(e) => update({ include_archived: e.target.checked })}
          />
        </div>
      )}
    </div>
  );
}

type Col<R> = { label: string; cell: (row: R) => ReactNode; numeric?: boolean; nowrap?: boolean };

const dash = <span className="text-ink-muted">—</span>;
const num = (n: number | null) => (n === null ? dash : n);

const ASSET_COLUMNS: Col<ReportRowMap['assets']>[] = [
  {
    label: 'Item',
    cell: (r) => (
      <>
        <Link
          to={`/items/${r.asset_id}`}
          className="font-medium text-ink hover:text-brand-700 hover:underline"
        >
          {r.name}
        </Link>
        <p className="text-sm text-ink-muted">{r.asset_tag}</p>
      </>
    ),
  },
  { label: 'Category', cell: (r) => r.category },
  {
    label: 'Status',
    cell: (r) => (
      <span className="flex flex-col items-start gap-1">
        <StatusBadge status={r.status} />
        {r.archived_at && <Badge>Archived</Badge>}
      </span>
    ),
  },
  { label: 'Condition', cell: (r) => CONDITION_LABEL[r.condition] },
  { label: 'Holder', cell: (r) => r.holder_name ?? dash },
  { label: 'Days held', cell: (r) => num(r.days_with_current_holder), numeric: true },
  {
    label: 'Last moved',
    nowrap: true,
    cell: (r) => (r.last_handover_at ? formatDate(r.last_handover_at) : dash),
  },
  { label: 'Moves in range', cell: (r) => r.handovers_in_range, numeric: true },
  { label: 'Open problems', cell: (r) => r.open_discrepancies, numeric: true },
];

const MEMBER_COLUMNS: Col<ReportRowMap['members']>[] = [
  {
    label: 'Member',
    cell: (r) => (
      <>
        <span className="font-medium text-ink">{r.full_name}</span>
        <p className="text-sm text-ink-muted">{r.email ?? ''}</p>
      </>
    ),
  },
  { label: 'Role', cell: (r) => <RoleBadge role={r.role} /> },
  {
    label: 'Status',
    cell: (r) =>
      r.status === 'active' ? (
        <Badge tone="success">Active</Badge>
      ) : (
        <Badge tone={r.status === 'suspended' ? 'warning' : 'neutral'}>
          {r.status === 'suspended' ? 'Suspended' : 'Removed'}
        </Badge>
      ),
  },
  { label: 'Department', cell: (r) => r.department ?? dash },
  { label: 'Holds', cell: (r) => r.assets_held, numeric: true },
  { label: 'Sent', cell: (r) => r.handovers_sent, numeric: true },
  { label: 'Received', cell: (r) => r.handovers_received, numeric: true },
  { label: 'Waiting on them', cell: (r) => r.pending_actions, numeric: true },
  { label: 'Rejected', cell: (r) => r.rejected_count, numeric: true },
  { label: 'Problems reported', cell: (r) => r.discrepancies_reported, numeric: true },
  {
    label: 'Last activity',
    nowrap: true,
    cell: (r) => (r.last_activity_at ? formatDate(r.last_activity_at) : dash),
  },
];

const DEPARTMENT_COLUMNS: Col<ReportRowMap['departments']>[] = [
  {
    label: 'Department',
    cell: (r) =>
      r.department_id === null ? (
        <span className="text-ink-muted italic">No department</span>
      ) : (
        <>
          {r.department}
          {r.archived_at && (
            <span className="ml-2">
              <Badge>Archived</Badge>
            </span>
          )}
        </>
      ),
  },
  { label: 'Active members', cell: (r) => r.members, numeric: true },
  { label: 'Items held', cell: (r) => r.assets_held, numeric: true },
  { label: 'Handovers in range', cell: (r) => r.handovers_in_range, numeric: true },
  { label: 'Open problems', cell: (r) => r.open_discrepancies, numeric: true },
];

const HANDOVER_COLUMNS: Col<ReportRowMap['handovers']>[] = [
  {
    label: 'Handover',
    cell: (r) => (
      <>
        <Link
          to={`/handovers/${r.handover_id}`}
          className="font-medium text-ink hover:text-brand-700 hover:underline"
        >
          {HANDOVER_TYPE_LABEL[r.type]}
        </Link>
        <p className="text-sm whitespace-nowrap text-ink-muted">{r.receipt_number ?? '—'}</p>
      </>
    ),
  },
  {
    label: 'Item',
    cell: (r) => (
      <>
        {r.asset_name}
        <p className="text-sm text-ink-muted">{r.asset_tag}</p>
      </>
    ),
  },
  {
    label: 'From → to',
    nowrap: true,
    cell: (r) => `${r.sender_name} → ${r.receiver_name ?? 'External'}`,
  },
  { label: 'Status', cell: (r) => <HandoverStatusBadge status={r.status} /> },
  {
    label: 'Decision',
    cell: (r) => (r.receiver_decision ? DECISION_LABEL[r.receiver_decision] : dash),
  },
  { label: 'Started', nowrap: true, cell: (r) => formatDateTime(r.initiated_at) },
  {
    label: 'Time to confirm',
    nowrap: true,
    cell: (r) => formatMinutes(r.duration_to_confirm_minutes),
  },
  {
    label: 'Problems',
    nowrap: true,
    cell: (r) =>
      r.discrepancy_count ? `${r.open_discrepancy_count} open / ${r.discrepancy_count}` : 0,
  },
];

const TABLES = {
  assets: ASSET_COLUMNS,
  members: MEMBER_COLUMNS,
  departments: DEPARTMENT_COLUMNS,
  handovers: HANDOVER_COLUMNS,
} as const;

function ReportTable({
  kind,
  rows,
  dimmed,
}: {
  kind: ReportKind;
  rows: ReportRowMap[ReportKind][];
  dimmed: boolean;
}) {
  const columns = TABLES[kind] as unknown as Col<ReportRowMap[ReportKind]>[];
  return (
    <Table
      caption={`${KIND_LABEL[kind]} report`}
      minWidth={kind === 'departments' ? '36rem' : '64rem'}
      dimmed={dimmed}
      head={columns.map((c) => (
        <th key={c.label} scope="col" className={`${TH} ${c.numeric ? 'text-right' : ''}`}>
          {c.label}
        </th>
      ))}
    >
      {rows.map((row, i) => (
        <tr key={i} className="sm:hover:bg-canvas">
          {columns.map((c) => (
            <td
              key={c.label}
              className={`${TD} ${c.numeric ? 'text-right tabular-nums' : 'text-ink'} ${c.nowrap ? 'whitespace-nowrap' : ''}`}
            >
              {c.cell(row)}
            </td>
          ))}
        </tr>
      ))}
    </Table>
  );
}
