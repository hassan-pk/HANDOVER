import { Link } from 'react-router';
import { useOrg } from '../../org/OrgContext';
import { useRecentHistory, useStatusCounts } from '../../data/assets';
import { useMembers } from '../../data/organization';
import { ASSET_STATUSES } from '../../lib/assetQuery';
import {
  describeHistoryEvent,
  formatDateTime,
  formatRelative,
  STATUS_LABEL,
} from '../../lib/format';
import { can } from '../../lib/roles';
import { Card, EmptyState, PageHeader } from '../../components/Card';
import { STATUS_TONE, type Tone } from '../../components/tones';
import { ErrorAlert } from '../../components/Alert';
import { Spinner } from '../../components/Spinner';
import { buttonClasses } from '../../components/buttonStyles';
import { Icon } from '../../components/Icon';

const BAR: Record<Tone, string> = {
  success: 'bg-success-700',
  info: 'bg-brand-600',
  warning: 'bg-warning-700',
  neutral: 'bg-ink-muted',
  error: 'bg-error-700',
  navy: 'bg-navy-900',
};

export default function OverviewPage() {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const counts = useStatusCounts(orgId);
  const history = useRecentHistory(orgId);
  const members = useMembers(orgId);
  const memberName = new Map((members.data ?? []).map((m) => [m.id, m.fullName]));

  return (
    <>
      <PageHeader
        title="Overview"
        description={`What’s happening in ${current.organization.name}.`}
        actions={
          can.manageAssets(current.role) && (
            <Link to="/assets/new" className={buttonClasses('primary')}>
              <Icon name="plus" className="size-4" />
              Add asset
            </Link>
          )
        }
      />

      <section aria-labelledby="by-status" className="mb-8">
        <h2 id="by-status" className="sr-only">
          Assets by status
        </h2>
        {counts.isError ? (
          <ErrorAlert error={counts.error} />
        ) : (
          <div className="grid grid-cols-2 gap-4 md:grid-cols-3 xl:grid-cols-6">
            <StatTile label="Active assets" value={counts.data?.total} href="/assets" emphasis />
            {ASSET_STATUSES.map((status) => (
              <StatTile
                key={status}
                label={STATUS_LABEL[status]}
                value={counts.data?.[status]}
                href={`/assets?status=${status}`}
                tone={STATUS_TONE[status]}
                total={counts.data?.total}
              />
            ))}
          </div>
        )}
        {counts.data && counts.data.archived > 0 && (
          <p className="mt-3 text-sm text-ink-muted">
            <Link to="/assets?archived=1" className="font-medium text-brand-700 hover:underline">
              {counts.data.archived} archived
            </Link>{' '}
            not counted above.
          </p>
        )}
      </section>

      <Card title="Recent activity" description="The latest 20 changes to assets." padded={false}>
        {history.isPending ? (
          <div className="flex justify-center py-12 text-brand-600">
            <Spinner label="Loading recent activity" />
          </div>
        ) : history.isError ? (
          <div className="p-5">
            <ErrorAlert error={history.error} />
          </div>
        ) : history.data.length === 0 ? (
          <EmptyState title="No activity yet">Changes to assets will show up here.</EmptyState>
        ) : (
          <ul className="divide-y divide-outline-variant">
            {history.data.map((row) => (
              <li key={row.id} className="flex flex-wrap items-baseline gap-x-4 gap-y-1 px-5 py-3">
                <div className="min-w-0 flex-1">
                  <p className="text-sm text-ink">
                    <Link
                      to={`/assets/${row.asset_id}`}
                      className="font-medium text-brand-700 hover:underline"
                    >
                      {row.asset?.name ?? 'Asset'}
                    </Link>{' '}
                    {row.asset && (
                      <span className="font-mono text-xs text-ink-muted">
                        {row.asset.asset_tag}
                      </span>
                    )}
                  </p>
                  <p className="text-sm text-ink-muted">
                    {describeHistoryEvent(row.event, row.details)}
                    {row.actor_member_id && memberName.get(row.actor_member_id) && (
                      <> · by {memberName.get(row.actor_member_id)}</>
                    )}
                  </p>
                </div>
                <time
                  dateTime={row.occurred_at}
                  title={formatDateTime(row.occurred_at)}
                  className="text-xs text-ink-muted"
                >
                  {formatRelative(row.occurred_at)}
                </time>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </>
  );
}

function StatTile({
  label,
  value,
  href,
  tone,
  total,
  emphasis = false,
}: {
  label: string;
  value: number | undefined;
  href: string;
  tone?: Tone;
  total?: number | undefined;
  emphasis?: boolean;
}) {
  const share = value !== undefined && total ? Math.round((value / total) * 100) : 0;
  return (
    <Link
      to={href}
      className={`group rounded-card border p-4 shadow-xs transition-colors ${
        emphasis
          ? 'border-navy-900 bg-navy-900 text-white'
          : 'border-outline-variant bg-surface hover:border-brand-300'
      }`}
    >
      <p className={`text-sm ${emphasis ? 'text-navy-100' : 'text-ink-muted'}`}>{label}</p>
      <p className="mt-1 text-2xl font-semibold tabular-nums">
        {value === undefined ? (
          <span className="inline-block h-7 w-10 animate-pulse rounded bg-current/10" />
        ) : (
          value
        )}
      </p>
      {tone && (
        <div
          className="mt-3 h-1.5 overflow-hidden rounded-full bg-surface-variant"
          aria-hidden="true"
        >
          <div className={`h-full rounded-full ${BAR[tone]}`} style={{ width: `${share}%` }} />
        </div>
      )}
    </Link>
  );
}
