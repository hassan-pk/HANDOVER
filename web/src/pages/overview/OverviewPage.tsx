import { useMemo } from 'react';
import { Link } from 'react-router';
import { useOrg } from '../../org/OrgContext';
import { useDashboardSummary, useOpenDiscrepancies } from '../../data/handovers';
import { useAnalytics } from '../../data/reports';
import { useMemberNames } from '../../data/team';
import { ASSET_STATUSES } from '../../lib/assetQuery';
import {
  describeHistoryEvent,
  formatDateTime,
  formatRelative,
  STATUS_LABEL,
} from '../../lib/format';
import { defaultAnalyticsRange, formatRate } from '../../lib/analytics';
import { formatMinutes } from '../../lib/handovers';
import { can } from '../../lib/roles';
import { Card, EmptyState, PageHeader } from '../../components/Card';
import { STATUS_TONE, type Tone } from '../../components/tones';
import { ErrorAlert } from '../../components/Alert';
import { LoadingBlock } from '../../components/Loading';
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
  const manager = can.viewReports(current.role);
  const summary = useDashboardSummary(orgId);
  const names = useMemberNames(orgId);
  const s = summary.data;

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

      {summary.isError ? (
        <ErrorAlert error={summary.error} />
      ) : (
        <>
          <section aria-labelledby="handover-status" className="mb-6">
            <h2 id="handover-status" className="sr-only">
              Handovers
            </h2>
            <div className="grid gap-4 sm:grid-cols-3">
              <ActionTile
                label="Waiting for you"
                value={s?.my_pending_actions}
                href={`/handovers?status=pending&person=${current.memberId}`}
                hint="Handovers to accept or reject in the app"
                highlight={Boolean(s && s.my_pending_actions > 0)}
              />
              <ActionTile
                label={manager ? 'Pending handovers' : 'Pending in your organization'}
                value={s?.pending_handovers}
                href="/handovers?status=pending"
                hint="Not yet answered or expired"
              />
              <ActionTile
                label="Assets you hold"
                value={s?.my_assets}
                href={`/handovers?person=${current.memberId}`}
                hint="Assigned to you right now"
              />
            </div>
          </section>

          <section aria-labelledby="by-status" className="mb-8">
            <h2 id="by-status" className="sr-only">
              Assets by status
            </h2>
            <div className="grid grid-cols-2 gap-4 md:grid-cols-3 xl:grid-cols-6">
              <StatTile label="Active assets" value={s?.total_assets} href="/assets" emphasis />
              {ASSET_STATUSES.map((status) => (
                <StatTile
                  key={status}
                  label={STATUS_LABEL[status]}
                  value={s?.[status]}
                  href={`/assets?status=${status}`}
                  tone={STATUS_TONE[status]}
                  total={s?.total_assets}
                />
              ))}
            </div>
          </section>
        </>
      )}

      {manager && <ManagerInsights />}

      <Card
        title="Recent activity"
        description={
          manager
            ? 'The latest 20 events across your organization.'
            : 'The latest 20 events you can see.'
        }
        padded={false}
      >
        {summary.isPending ? (
          <LoadingBlock label="Loading recent activity" />
        ) : !s ? null : s.recent.length === 0 ? (
          <EmptyState title="No activity yet">
            Changes to assets and handovers will show up here.
          </EmptyState>
        ) : (
          <ul className="divide-y divide-outline-variant">
            {s.recent.map((row) => (
              <li key={row.id} className="flex flex-wrap items-baseline gap-x-4 gap-y-1 px-5 py-3">
                <div className="min-w-0 flex-1">
                  <p className="text-sm text-ink">
                    <Link
                      to={`/assets/${row.asset_id}`}
                      className="font-medium text-brand-700 hover:underline"
                    >
                      {row.asset_name}
                    </Link>{' '}
                    <span className="font-mono text-xs text-ink-muted">{row.asset_tag}</span>
                  </p>
                  <p className="text-sm text-ink-muted">
                    {row.handover_id ? (
                      <Link to={`/handovers/${row.handover_id}`} className="hover:underline">
                        {describeHistoryEvent(row.event, row.details)}
                      </Link>
                    ) : (
                      describeHistoryEvent(row.event, row.details)
                    )}
                    {row.actor_member_id && names.get(row.actor_member_id) && (
                      <> · by {names.get(row.actor_member_id)}</>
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

/** Last 30 days at a glance, plus the discrepancy queue (manager+ RPCs). */
function ManagerInsights() {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const range = useMemo(
    () => ({
      ...defaultAnalyticsRange(current.organization.timezone, 30),
      bucket: 'week' as const,
    }),
    [current.organization.timezone],
  );
  const analytics = useAnalytics(orgId, range);
  const open = useOpenDiscrepancies(orgId);
  const a = analytics.data;
  const tiles = [
    { label: 'Completed (30 days)', value: a ? String(a.totals.completed) : undefined },
    {
      label: 'Median time to confirm',
      value: a ? formatMinutes(a.median_time_to_confirm_minutes) : undefined,
    },
    { label: 'Rejection rate', value: a ? formatRate(a.rejection_rate) : undefined },
    { label: 'Utilisation', value: a ? formatRate(a.utilisation_rate) : undefined },
  ];
  return (
    <section aria-labelledby="insights" className="mb-8">
      <div className="mb-3 flex items-baseline justify-between gap-4">
        <h2 id="insights" className="text-base font-semibold text-ink">
          Last 30 days
        </h2>
        <Link to="/analytics" className="text-sm font-medium text-brand-700 hover:underline">
          Open analytics
        </Link>
      </div>
      {analytics.isError ? (
        <ErrorAlert error={analytics.error} />
      ) : (
        <div className="grid grid-cols-2 gap-4 xl:grid-cols-5">
          {tiles.map((t) => (
            <div
              key={t.label}
              className="rounded-card border border-outline-variant bg-surface p-4 shadow-xs"
            >
              <p className="text-sm text-ink-muted">{t.label}</p>
              <p className="mt-1 text-2xl font-semibold text-ink tabular-nums">
                {t.value ?? <Placeholder />}
              </p>
            </div>
          ))}
          <Link
            to="/discrepancies"
            className={`col-span-2 rounded-card border p-4 shadow-xs transition-colors xl:col-span-1 ${
              open.data && open.data.length > 0
                ? 'border-warning-700/30 bg-warning-50 hover:border-warning-700'
                : 'border-outline-variant bg-surface hover:border-brand-300'
            }`}
          >
            <p className="text-sm text-ink-muted">Open discrepancies</p>
            <p className="mt-1 flex items-center gap-2 text-2xl font-semibold text-ink tabular-nums">
              {open.data ? open.data.length : <Placeholder />}
              {open.data && open.data.length > 0 && (
                <Icon name="alert" className="size-5 text-warning-700" />
              )}
            </p>
          </Link>
        </div>
      )}
    </section>
  );
}

function Placeholder() {
  return <span className="inline-block h-7 w-12 animate-pulse rounded bg-current/10" />;
}

function ActionTile({
  label,
  value,
  href,
  hint,
  highlight = false,
}: {
  label: string;
  value: number | undefined;
  href: string;
  hint: string;
  highlight?: boolean;
}) {
  return (
    <Link
      to={href}
      className={`rounded-card border p-4 shadow-xs transition-colors ${
        highlight
          ? 'border-brand-700 bg-brand-50 hover:border-brand-600'
          : 'border-outline-variant bg-surface hover:border-brand-300'
      }`}
    >
      <p className="text-sm text-ink-muted">{label}</p>
      <p className="mt-1 text-2xl font-semibold text-ink tabular-nums">
        {value === undefined ? <Placeholder /> : value}
      </p>
      <p className="mt-1 text-xs text-ink-muted">{hint}</p>
    </Link>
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
        {value === undefined ? <Placeholder /> : value}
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
