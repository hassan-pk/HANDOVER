import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { useOrg } from '../../org/OrgContext';
import { useAssetList, useCategories } from '../../data/assets';
import { useLocations } from '../../data/organization';
import {
  ASSET_STATUSES,
  filtersFromSearchParams,
  filtersToSearchParams,
  NO_LOCATION,
  PAGE_SIZES,
  pageCount,
  SORT_FIELDS,
  type AssetListFilters,
  type SortField,
} from '../../lib/assetQuery';
import { formatRelative, formatDateTime, STATUS_LABEL } from '../../lib/format';
import { can } from '../../lib/roles';
import { LABEL_SELECTION_MAX, saveLabelSelection } from '../../lib/labelSelection';
import { PageHeader, EmptyState } from '../../components/Card';
import { InlineSelect } from '../../components/Field';
import { StatusBadge } from '../../components/Badge';
import { ErrorAlert } from '../../components/Alert';
import { Button } from '../../components/Button';
import { buttonClasses } from '../../components/buttonStyles';
import { Icon } from '../../components/Icon';
import { Spinner } from '../../components/Spinner';

const SORT_LABEL: Record<SortField, string> = {
  name: 'Name',
  asset_tag: 'Asset tag',
  category: 'Category',
  status: 'Status',
  updated_at: 'Last updated',
  created_at: 'Date added',
};

export default function AssetsPage() {
  const { current } = useOrg();
  // Remount per organization so the selection never leaks between organizations.
  return <AssetList key={current.organization.id} />;
}

function AssetList() {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const canManage = can.manageAssets(current.role);
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const filters = useMemo(() => filtersFromSearchParams(params), [params]);
  const [searchDraft, setSearchDraft] = useState(filters.search);
  const [selected, setSelected] = useState<Set<string>>(() => new Set());

  const list = useAssetList(orgId, filters);
  const categories = useCategories(orgId);
  const locations = useLocations(orgId);
  const locationName = useMemo(
    () => new Map((locations.data ?? []).map((l) => [l.id, l.name])),
    [locations.data],
  );

  function update(patch: Partial<AssetListFilters>) {
    const next = { ...filters, page: 1, ...patch };
    setParams(filtersToSearchParams(next), { replace: true });
  }

  // Debounce the search box into the URL.
  useEffect(() => {
    if (searchDraft === filters.search) return;
    const timer = setTimeout(() => {
      setParams(filtersToSearchParams({ ...filters, search: searchDraft, page: 1 }), {
        replace: true,
      });
    }, 300);
    return () => clearTimeout(timer);
  }, [searchDraft, filters, setParams]);

  const rows = list.data?.rows ?? [];
  const total = list.data?.total ?? 0;
  const pages = pageCount(total, filters.pageSize);
  const allOnPageSelected = rows.length > 0 && rows.every((r) => selected.has(r.id));
  const hasFilters = Boolean(
    filters.search || filters.status || filters.category || filters.location,
  );

  function toggle(id: string) {
    setSelected((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else if (next.size < LABEL_SELECTION_MAX) next.add(id);
      return next;
    });
  }

  function togglePage() {
    setSelected((prev) => {
      const next = new Set(prev);
      if (allOnPageSelected) rows.forEach((r) => next.delete(r.id));
      else rows.forEach((r) => next.size < LABEL_SELECTION_MAX && next.add(r.id));
      return next;
    });
  }

  function printLabels() {
    saveLabelSelection(orgId, [...selected]);
    void navigate('/labels');
  }

  return (
    <>
      <PageHeader
        title="Assets"
        description={
          filters.archived
            ? 'Archived assets. Restore one to track it again.'
            : 'Everything your organization tracks.'
        }
        actions={
          canManage && (
            <>
              {selected.size > 0 && (
                <Button variant="secondary" onClick={printLabels}>
                  <Icon name="printer" className="size-4" />
                  Print {selected.size} label{selected.size === 1 ? '' : 's'}
                </Button>
              )}
              <Link to="/assets/import" className={buttonClasses('secondary')}>
                <Icon name="upload" className="size-4" />
                Import / export
              </Link>
              <Link to="/assets/new" className={buttonClasses('primary')}>
                <Icon name="plus" className="size-4" />
                Add asset
              </Link>
            </>
          )
        }
      />

      <div className="rounded-card border border-outline-variant bg-surface shadow-xs">
        <div
          className="flex flex-wrap items-center gap-2 border-b border-outline-variant p-3"
          role="search"
        >
          <label className="relative min-w-[16rem] flex-1">
            <span className="sr-only">Search assets</span>
            <Icon
              name="search"
              className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-ink-muted"
            />
            <input
              type="search"
              value={searchDraft}
              onChange={(e) => setSearchDraft(e.target.value)}
              placeholder="Search name, tag, serial, brand or model"
              className="h-9 w-full rounded-lg border border-outline bg-surface pr-3 pl-9 text-sm text-ink placeholder:text-ink-muted focus:border-brand-600 focus:ring-2 focus:ring-brand-600/40 focus:outline-none"
            />
          </label>
          <InlineSelect
            label="Status"
            value={filters.status}
            onChange={(e) => update({ status: e.target.value as AssetListFilters['status'] })}
          >
            <option value="">All statuses</option>
            {ASSET_STATUSES.map((s) => (
              <option key={s} value={s}>
                {STATUS_LABEL[s]}
              </option>
            ))}
          </InlineSelect>
          <InlineSelect
            label="Category"
            value={filters.category}
            onChange={(e) => update({ category: e.target.value })}
          >
            <option value="">All categories</option>
            {filters.category && !(categories.data ?? []).includes(filters.category) && (
              <option value={filters.category}>{filters.category}</option>
            )}
            {(categories.data ?? []).map((c) => (
              <option key={c} value={c}>
                {c}
              </option>
            ))}
          </InlineSelect>
          <InlineSelect
            label="Location"
            value={filters.location}
            onChange={(e) => update({ location: e.target.value })}
          >
            <option value="">All locations</option>
            <option value={NO_LOCATION}>No location</option>
            {(locations.data ?? []).map((l) => (
              <option key={l.id} value={l.id}>
                {l.name}
              </option>
            ))}
          </InlineSelect>
          <InlineSelect
            label="Show"
            value={filters.archived ? 'archived' : 'active'}
            onChange={(e) => update({ archived: e.target.value === 'archived' })}
          >
            <option value="active">Active</option>
            <option value="archived">Archived</option>
          </InlineSelect>
          <InlineSelect
            label="Sort by"
            value={`${filters.sort}:${filters.ascending ? 'asc' : 'desc'}`}
            onChange={(e) => {
              const [sort, dir] = e.target.value.split(':') as [SortField, string];
              update({ sort, ascending: dir === 'asc' });
            }}
          >
            {SORT_FIELDS.flatMap((f) => [
              <option key={`${f}:asc`} value={`${f}:asc`}>
                {SORT_LABEL[f]} {f.endsWith('_at') ? '(oldest first)' : '(A–Z)'}
              </option>,
              <option key={`${f}:desc`} value={`${f}:desc`}>
                {SORT_LABEL[f]} {f.endsWith('_at') ? '(newest first)' : '(Z–A)'}
              </option>,
            ])}
          </InlineSelect>
        </div>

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
            <Spinner size="lg" label="Loading assets" />
          </div>
        ) : rows.length === 0 && filters.page > 1 ? (
          <EmptyState
            title="This page is empty"
            action={
              <Button variant="secondary" onClick={() => update({ page: 1 })}>
                Go to the first page
              </Button>
            }
          >
            The list has fewer pages now.
          </EmptyState>
        ) : rows.length === 0 ? (
          <EmptyState
            title={
              hasFilters
                ? 'No assets match'
                : filters.archived
                  ? 'No archived assets'
                  : 'No assets yet'
            }
            action={
              hasFilters ? (
                <Button
                  variant="secondary"
                  onClick={() => {
                    setSearchDraft('');
                    update({
                      search: '',
                      status: '',
                      category: '',
                      location: '',
                    });
                  }}
                >
                  Clear filters
                </Button>
              ) : (
                canManage &&
                !filters.archived && (
                  <Link to="/assets/new" className={buttonClasses('primary')}>
                    Add your first asset
                  </Link>
                )
              )
            }
          >
            {hasFilters
              ? 'Try a different search or clear the filters.'
              : !filters.archived && 'Add assets here or in the Handover app.'}
          </EmptyState>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[44rem] text-left text-sm">
              <caption className="sr-only">
                Assets, page {filters.page} of {pages}
              </caption>
              <thead className="border-b border-outline-variant bg-surface-variant/60 text-xs font-semibold tracking-wide text-ink-muted uppercase">
                <tr>
                  {canManage && (
                    <th scope="col" className="w-10 py-2.5 pl-4">
                      <input
                        type="checkbox"
                        className="size-4 accent-brand-600"
                        checked={allOnPageSelected}
                        onChange={togglePage}
                        aria-label="Select all assets on this page"
                      />
                    </th>
                  )}
                  <th scope="col" className="px-4 py-2.5">
                    Name
                  </th>
                  <th scope="col" className="px-4 py-2.5">
                    Tag
                  </th>
                  <th scope="col" className="px-4 py-2.5">
                    Category
                  </th>
                  <th scope="col" className="px-4 py-2.5">
                    Status
                  </th>
                  <th scope="col" className="px-4 py-2.5">
                    Location
                  </th>
                  <th scope="col" className="px-4 py-2.5">
                    Updated
                  </th>
                </tr>
              </thead>
              <tbody
                className={`divide-y divide-outline-variant ${list.isPlaceholderData ? 'opacity-60' : ''}`}
              >
                {rows.map((asset) => (
                  <tr key={asset.id} className="hover:bg-surface-variant/50">
                    {canManage && (
                      <td className="py-3 pl-4">
                        <input
                          type="checkbox"
                          className="size-4 accent-brand-600"
                          checked={selected.has(asset.id)}
                          onChange={() => toggle(asset.id)}
                          aria-label={`Select ${asset.name}`}
                        />
                      </td>
                    )}
                    <td className="max-w-xs px-4 py-3">
                      <Link
                        to={`/assets/${asset.id}`}
                        className="font-medium text-ink hover:text-brand-700 hover:underline"
                      >
                        {asset.name}
                      </Link>
                      {(asset.brand || asset.model) && (
                        <p className="truncate text-xs text-ink-muted">
                          {[asset.brand, asset.model].filter(Boolean).join(' · ')}
                        </p>
                      )}
                    </td>
                    <td className="px-4 py-3 font-mono text-xs whitespace-nowrap text-ink">
                      {asset.asset_tag}
                    </td>
                    <td className="px-4 py-3 text-ink">{asset.category}</td>
                    <td className="px-4 py-3">
                      <StatusBadge status={asset.status} />
                    </td>
                    <td className="px-4 py-3 text-ink-muted">
                      {asset.location_id ? (locationName.get(asset.location_id) ?? '—') : '—'}
                    </td>
                    <td className="px-4 py-3 whitespace-nowrap text-ink-muted">
                      <time dateTime={asset.updated_at} title={formatDateTime(asset.updated_at)}>
                        {formatRelative(asset.updated_at)}
                      </time>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}

        {total > 0 && (
          <nav
            aria-label="Pagination"
            className="flex flex-wrap items-center justify-between gap-3 border-t border-outline-variant px-4 py-3 text-sm text-ink-muted"
          >
            <p aria-live="polite">
              {(filters.page - 1) * filters.pageSize + 1}–
              {Math.min(filters.page * filters.pageSize, total)} of {total}
              {selected.size > 0 && <> · {selected.size} selected</>}
            </p>
            <div className="flex items-center gap-2">
              <InlineSelect
                label="Rows per page"
                value={String(filters.pageSize)}
                onChange={(e) => update({ pageSize: Number(e.target.value) })}
              >
                {PAGE_SIZES.map((n) => (
                  <option key={n} value={n}>
                    {n} per page
                  </option>
                ))}
              </InlineSelect>
              <Button
                size="sm"
                variant="secondary"
                disabled={filters.page <= 1}
                onClick={() => update({ page: filters.page - 1 })}
                aria-label="Previous page"
              >
                <Icon name="chevronLeft" className="size-4" />
              </Button>
              <span className="tabular-nums">
                Page {Math.min(filters.page, pages)} of {pages}
              </span>
              <Button
                size="sm"
                variant="secondary"
                disabled={filters.page >= pages}
                onClick={() => update({ page: filters.page + 1 })}
                aria-label="Next page"
              >
                <Icon name="chevronRight" className="size-4" />
              </Button>
            </div>
          </nav>
        )}
      </div>
    </>
  );
}
