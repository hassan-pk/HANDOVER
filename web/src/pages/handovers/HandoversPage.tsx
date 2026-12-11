import { useEffect, useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { useOrg } from '../../org/OrgContext';
import { useHandoverList } from '../../data/handovers';
import { useTeamOverview } from '../../data/team';
import { useAsset } from '../../data/assets';
import {
  handoverFiltersFromSearchParams,
  handoverFiltersToSearchParams,
  HANDOVER_STATUSES,
  HANDOVER_TYPES,
  validateDateRange,
  type HandoverListFilters,
} from '../../lib/handoverQuery';
import { HANDOVER_STATUS_LABEL, HANDOVER_TYPE_LABEL, MOBILE_ONLY_NOTE } from '../../lib/handovers';
import { formatDateTime, formatRelative } from '../../lib/format';
import { can } from '../../lib/roles';
import { EmptyState, PageHeader } from '../../components/Card';
import { InlineDate, InlineSelect } from '../../components/Field';
import { Alert, ErrorAlert } from '../../components/Alert';
import { Badge, HandoverStatusBadge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { Icon } from '../../components/Icon';
import { Pagination } from '../../components/Pagination';
import { Spinner } from '../../components/Spinner';
import { Table, TD, TH } from '../../components/Table';

export default function HandoversPage() {
  const { current } = useOrg();
  return <HandoverList key={current.organization.id} />;
}

function HandoverList() {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const manager = can.viewReports(current.role);
  const [params, setParams] = useSearchParams();
  const filters = useMemo(() => handoverFiltersFromSearchParams(params), [params]);
  const [searchDraft, setSearchDraft] = useState(filters.search);
  const list = useHandoverList(orgId, filters, current.organization.timezone);
  const team = useTeamOverview(orgId);
  const asset = useAsset(orgId, filters.asset);
  const names = useMemo(
    () => new Map((team.data?.members ?? []).map((m) => [m.member_id, m.full_name])),
    [team.data],
  );
  const rangeError = validateDateRange(filters.from, filters.to);

  function update(patch: Partial<HandoverListFilters>) {
    setParams(handoverFiltersToSearchParams({ ...filters, page: 1, ...patch }), { replace: true });
  }

  useEffect(() => {
    if (searchDraft === filters.search) return;
    const timer = setTimeout(() => {
      setParams(handoverFiltersToSearchParams({ ...filters, search: searchDraft, page: 1 }), {
        replace: true,
      });
    }, 300);
    return () => clearTimeout(timer);
  }, [searchDraft, filters, setParams]);

  const rows = list.data?.rows ?? [];
  const total = list.data?.total ?? 0;
  const hasFilters = Boolean(
    filters.search ||
    filters.type ||
    filters.status ||
    filters.from ||
    filters.to ||
    filters.asset ||
    filters.person,
  );

  return (
    <>
      <PageHeader
        title="Handovers"
        description={
          manager
            ? 'Every issue, transfer and return in your organization.'
            : 'Handovers you sent or received.'
        }
      />
      <div className="mb-4">
        <Alert tone="info">{MOBILE_ONLY_NOTE}</Alert>
      </div>

      <div className="rounded-card border border-outline-variant bg-surface shadow-xs">
        <div
          className="flex flex-wrap items-center gap-2 border-b border-outline-variant p-3"
          role="search"
        >
          <label className="relative min-w-[14rem] flex-1">
            <span className="sr-only">Search by receipt number</span>
            <Icon
              name="search"
              className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-ink-muted"
            />
            <input
              type="search"
              value={searchDraft}
              onChange={(e) => setSearchDraft(e.target.value)}
              placeholder="Receipt number, e.g. HO-2026-000042"
              className="h-9 w-full rounded-lg border border-outline bg-surface pr-3 pl-9 text-sm text-ink placeholder:text-ink-muted focus:border-brand-600 focus:ring-2 focus:ring-brand-600/40 focus:outline-none"
            />
          </label>
          <InlineSelect
            label="Type"
            value={filters.type}
            onChange={(e) => update({ type: e.target.value as HandoverListFilters['type'] })}
          >
            <option value="">All types</option>
            {HANDOVER_TYPES.map((t) => (
              <option key={t} value={t}>
                {HANDOVER_TYPE_LABEL[t]}
              </option>
            ))}
          </InlineSelect>
          <InlineSelect
            label="Status"
            value={filters.status}
            onChange={(e) => update({ status: e.target.value as HandoverListFilters['status'] })}
          >
            <option value="">All statuses</option>
            {HANDOVER_STATUSES.map((s) => (
              <option key={s} value={s}>
                {HANDOVER_STATUS_LABEL[s]}
              </option>
            ))}
          </InlineSelect>
          <InlineSelect
            label="Person"
            value={filters.person}
            onChange={(e) => update({ person: e.target.value })}
          >
            <option value="">Anyone</option>
            {(team.data?.members ?? []).map((m) => (
              <option key={m.member_id} value={m.member_id}>
                {m.full_name}
                {m.status !== 'active' ? ` (${m.status})` : ''}
              </option>
            ))}
          </InlineSelect>
          <InlineDate label="From" value={filters.from} onChange={(from) => update({ from })} />
          <InlineDate label="To" value={filters.to} onChange={(to) => update({ to })} />
        </div>
        {(filters.asset || rangeError) && (
          <div className="flex flex-wrap items-center gap-2 border-b border-outline-variant px-3 py-2 text-sm">
            {filters.asset && (
              <span className="inline-flex items-center gap-2">
                <Badge tone="info">
                  Asset: {asset.data ? `${asset.data.name} (${asset.data.asset_tag})` : '…'}
                </Badge>
                <Button size="sm" variant="ghost" onClick={() => update({ asset: '' })}>
                  Clear
                </Button>
              </span>
            )}
            {rangeError && <span className="text-error-700">{rangeError}</span>}
          </div>
        )}

        {list.isError ? (
          <div className="p-5">
            <ErrorAlert
              error={list.error}
              action={
                <Button size="sm" variant="secondary" onClick={() => void list.refetch()}>
                  Retry
                </Button>
              }
            />
          </div>
        ) : list.isPending ? (
          <div className="flex justify-center py-16 text-brand-600">
            <Spinner size="lg" label="Loading handovers" />
          </div>
        ) : rows.length === 0 ? (
          <EmptyState
            title={hasFilters ? 'No handovers match' : 'No handovers yet'}
            action={
              hasFilters && (
                <Button
                  variant="secondary"
                  onClick={() => {
                    setSearchDraft('');
                    setParams(new URLSearchParams(), { replace: true });
                  }}
                >
                  Clear filters
                </Button>
              )
            }
          >
            {hasFilters
              ? 'Try different filters.'
              : 'Handovers recorded in the Handover app show up here.'}
          </EmptyState>
        ) : (
          <Table
            caption={`Handovers, page ${filters.page}`}
            dimmed={list.isPlaceholderData}
            head={
              <>
                <th scope="col" className={TH}>
                  Handover
                </th>
                <th scope="col" className={TH}>
                  Asset
                </th>
                <th scope="col" className={TH}>
                  From → to
                </th>
                <th scope="col" className={TH}>
                  Status
                </th>
                <th scope="col" className={TH}>
                  Started
                </th>
              </>
            }
          >
            {rows.map((h) => (
              <tr key={h.id} className="hover:bg-surface-variant/50">
                <td className={TD}>
                  <Link
                    to={`/handovers/${h.id}`}
                    className="font-medium text-ink hover:text-brand-700 hover:underline"
                  >
                    {HANDOVER_TYPE_LABEL[h.type]}
                  </Link>
                  <p className="font-mono text-xs text-ink-muted">
                    {h.receipt_number ?? 'No receipt number'}
                  </p>
                </td>
                <td className={`${TD} max-w-xs`}>
                  <span className="text-ink">{h.asset?.name ?? 'Asset'}</span>
                  {h.asset && (
                    <p className="font-mono text-xs text-ink-muted">{h.asset.asset_tag}</p>
                  )}
                </td>
                <td className={`${TD} text-ink`}>
                  {names.get(h.sender_member_id) ?? '…'}{' '}
                  <span className="text-ink-muted" aria-label="to">
                    →
                  </span>{' '}
                  {h.receiver_member_id ? (names.get(h.receiver_member_id) ?? '…') : 'External'}
                </td>
                <td className={TD}>
                  <HandoverStatusBadge status={h.status} />
                </td>
                <td className={`${TD} whitespace-nowrap text-ink-muted`}>
                  <time dateTime={h.created_at} title={formatDateTime(h.created_at)}>
                    {formatRelative(h.created_at)}
                  </time>
                </td>
              </tr>
            ))}
          </Table>
        )}
        <Pagination
          page={filters.page}
          pageSize={filters.pageSize}
          total={total}
          onPage={(page) => update({ page })}
          onPageSize={(pageSize) => update({ pageSize })}
        />
      </div>
    </>
  );
}
