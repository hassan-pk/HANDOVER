import { useMemo, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { useOrg } from '../../org/OrgContext';
import { useAssetList, useCategories } from '../../data/assets';
import { useLocations } from '../../data/organization';
import {
  ASSET_STATUSES,
  filtersFromSearchParams,
  filtersToSearchParams,
  NO_LOCATION,
  pageCount,
  SORT_FIELDS,
  type AssetListFilters,
  type SortField,
} from '../../lib/assetQuery';
import { formatRelative, formatDateTime, STATUS_LABEL } from '../../lib/format';
import { can } from '../../lib/roles';
import { useSearchDraft } from '../../lib/useSearchDraft';
import { LABEL_SELECTION_MAX, saveLabelSelection } from '../../lib/labelSelection';
import { PageHeader, EmptyState } from '../../components/Card';
import { InlineSelect } from '../../components/Field';
import { StatusBadge } from '../../components/Badge';
import { ErrorAlert } from '../../components/Alert';
import { Button } from '../../components/Button';
import { buttonClasses } from '../../components/buttonStyles';
import { Icon } from '../../components/Icon';
import { Pagination } from '../../components/Pagination';
import { Table, TD, TH } from '../../components/Table';
import { SearchField } from '../../desk/ui';
import { Spinner } from '../../components/Spinner';

const SORT_LABEL: Record<SortField, string> = {
  name: 'Name',
  asset_tag: 'Tag',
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

  const [searchDraft, setSearchDraft] = useSearchDraft(filters.search, (search) =>
    update({ search }),
  );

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
        title="Items"
        description={
          filters.archived
            ? 'Archived items. Restore one to track it again.'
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
              <Link to="/items/import" className={buttonClasses('secondary')}>
                <Icon name="upload" className="size-4" />
                Import / export
              </Link>
              <Link to="/items/new" className={buttonClasses('main')}>
                <Icon name="plus" className="size-4" />
                Add item
              </Link>
            </>
          )
        }
      />

      <div className="rounded-panel bg-white">
        <div className="flex flex-wrap items-center gap-2 p-4 sm:px-5 sm:pt-5" role="search">
          <SearchField
            label="Search items"
            value={searchDraft}
            onChange={setSearchDraft}
            placeholder="Name, tag, serial, brand or model"
            className="min-w-[16rem] flex-1"
          />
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
          <div className="p-5 sm:px-7">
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
            <Spinner size="lg" label="Loading items" />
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
                ? 'No items match'
                : filters.archived
                  ? 'No archived items'
                  : 'No items yet'
            }
            action={
              hasFilters ? (
                <Button
                  variant="secondary"
                  onClick={() => {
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
                  <Link to="/items/new" className={buttonClasses('primary')}>
                    Add your first item
                  </Link>
                )
              )
            }
          >
            {hasFilters
              ? 'Try a different search or clear the filters.'
              : !filters.archived && 'Add items here or in the Handover app.'}
          </EmptyState>
        ) : (
          <Table
            caption={`Items, page ${filters.page} of ${pages}`}
            dimmed={list.isPlaceholderData}
            head={
              <>
                {canManage && (
                  <th scope="col" className={`${TH} w-10`}>
                    <input
                      type="checkbox"
                      className="size-5 accent-brand-600"
                      checked={allOnPageSelected}
                      onChange={togglePage}
                      aria-label="Select all items on this page"
                    />
                  </th>
                )}
                {['Name', 'Tag', 'Category', 'Status', 'Location', 'Updated'].map((name) => (
                  <th key={name} scope="col" className={TH}>
                    {name}
                  </th>
                ))}
              </>
            }
          >
            {rows.map((asset) => (
              <tr key={asset.id} className="sm:hover:bg-canvas">
                {canManage && (
                  <td className={`${TD} stack-check w-10`}>
                    <input
                      type="checkbox"
                      className="size-5 accent-brand-600"
                      checked={selected.has(asset.id)}
                      onChange={() => toggle(asset.id)}
                      aria-label={`Select ${asset.name}`}
                    />
                  </td>
                )}
                <td className={`${TD} stack-title max-w-xs`}>
                  <Link
                    to={`/items/${asset.id}`}
                    className="font-medium text-ink hover:text-brand-700 hover:underline"
                  >
                    {asset.name}
                  </Link>
                  {(asset.brand || asset.model) && (
                    <p className="truncate text-sm text-ink-muted">
                      {[asset.brand, asset.model].filter(Boolean).join(' · ')}
                    </p>
                  )}
                </td>
                <td className={`${TD} text-sm whitespace-nowrap text-ink`}>{asset.asset_tag}</td>
                <td className={`${TD} text-ink`}>{asset.category}</td>
                <td className={TD}>
                  <StatusBadge status={asset.status} />
                </td>
                <td className={`${TD} text-ink-muted`}>
                  {asset.location_id ? (locationName.get(asset.location_id) ?? '—') : '—'}
                </td>
                <td className={`${TD} whitespace-nowrap text-ink-muted`}>
                  <time dateTime={asset.updated_at} title={formatDateTime(asset.updated_at)}>
                    {formatRelative(asset.updated_at)}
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
          {...(selected.size > 0 ? { extra: `${selected.size} selected` } : {})}
        />
      </div>
    </>
  );
}
