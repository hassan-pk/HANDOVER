import { useMemo, useState } from 'react';
import { Link } from 'react-router';
import { useOrg } from '../../org/OrgContext';
import { useAnalytics } from '../../data/reports';
import {
  ANALYTICS_BUCKETS,
  defaultAnalyticsRange,
  formatRate,
  shapeSeries,
  suggestedBucket,
  validateAnalyticsRange,
} from '../../lib/analytics';
import { formatMinutes } from '../../lib/handovers';
import type { AnalyticsBucket, AnalyticsOverview } from '../../lib/database.types';
import { Card, EmptyState, PageHeader } from '../../components/Card';
import { InlineDate, InlineSelect } from '../../components/Field';
import { ErrorAlert } from '../../components/Alert';
import { Button } from '../../components/Button';
import { LoadingBlock } from '../../components/Loading';
import { StackedBarChart } from '../../components/StackedBarChart';
import { Table, TD, TH } from '../../components/Table';

const BUCKET_LABEL: Record<AnalyticsBucket, string> = {
  day: 'By day',
  week: 'By week',
  month: 'By month',
};

const PRESETS = [
  { days: 30, label: '30 days' },
  { days: 90, label: '90 days' },
  { days: 366, label: '12 months' },
];

export default function AnalyticsPage() {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const tz = current.organization.timezone;
  const [range, setRange] = useState<{ from: string; to: string; bucket: AnalyticsBucket }>(() => {
    const r = defaultAnalyticsRange(tz, 90);
    return { ...r, bucket: 'week' };
  });
  const error = validateAnalyticsRange(range.from, range.to);
  const analytics = useAnalytics(orgId, range, !error);
  const data = analytics.data;

  function preset(days: number) {
    const r = defaultAnalyticsRange(tz, days);
    setRange({ ...r, bucket: suggestedBucket(r.from, r.to) });
  }

  return (
    <>
      <PageHeader
        title="Analytics"
        description={`How handovers are going. Dates are in ${tz.replace(/_/g, ' ')}, the organization’s time zone.`}
      />
      <div
        className="mb-6 flex flex-wrap items-center gap-2 rounded-card border border-outline-variant bg-surface p-3 shadow-xs"
        role="group"
        aria-label="Date range"
      >
        <InlineDate
          label="From"
          value={range.from}
          onChange={(from) => setRange((r) => ({ ...r, from }))}
        />
        <InlineDate
          label="To"
          value={range.to}
          onChange={(to) => setRange((r) => ({ ...r, to }))}
        />
        <InlineSelect
          label="Group by"
          value={range.bucket}
          onChange={(e) => {
            const bucket = ANALYTICS_BUCKETS.find((b) => b === e.target.value) ?? 'week';
            setRange((r) => ({ ...r, bucket }));
          }}
        >
          {ANALYTICS_BUCKETS.map((b) => (
            <option key={b} value={b}>
              {BUCKET_LABEL[b]}
            </option>
          ))}
        </InlineSelect>
        <span className="mx-1 hidden h-6 w-px bg-outline-variant sm:block" aria-hidden="true" />
        {PRESETS.map((p) => (
          <Button key={p.days} size="sm" variant="ghost" onClick={() => preset(p.days)}>
            Last {p.label}
          </Button>
        ))}
        {error && (
          <p className="w-full text-sm text-error-700" role="alert">
            {error}
          </p>
        )}
      </div>

      {analytics.isError ? (
        <ErrorAlert error={analytics.error} />
      ) : error ? null : !data ? (
        <LoadingBlock label="Loading analytics" padding="py-24" />
      ) : (
        <div className={`space-y-6 ${analytics.isPlaceholderData ? 'opacity-60' : ''}`}>
          <Stats data={data} />
          <Movement data={data} />
          <div className="grid gap-6 lg:grid-cols-2">
            <TopCategories data={data} />
            <Card title="Right now" description="Not limited to the date range.">
              <dl className="grid gap-4 sm:grid-cols-2">
                <Stat
                  label="Utilisation"
                  value={formatRate(data.utilisation_rate)}
                  hint="Assigned assets ÷ assets that are not archived or retired."
                />
                <Stat
                  label="Idle over 90 days"
                  value={String(data.assets_idle_over_90_days)}
                  hint="Assets in use that haven’t changed hands for 90 days."
                />
              </dl>
              <Link
                to="/reports/assets"
                className="mt-4 inline-block text-sm font-medium text-brand-700 hover:underline"
              >
                See every asset in the assets report
              </Link>
            </Card>
          </div>
        </div>
      )}
    </>
  );
}

function Stat({ label, value, hint }: { label: string; value: string; hint?: string }) {
  return (
    <div>
      <dt className="text-sm text-ink-muted">{label}</dt>
      <dd className="mt-1 text-2xl font-semibold text-ink tabular-nums">{value}</dd>
      {hint && <dd className="mt-1 text-xs text-ink-muted">{hint}</dd>}
    </div>
  );
}

function Stats({ data }: { data: AnalyticsOverview }) {
  const t = data.totals;
  return (
    <dl className="grid grid-cols-2 gap-4 lg:grid-cols-4">
      {[
        {
          label: 'Completed',
          value: String(t.completed),
          hint: `${t.completed_with_discrepancies} with discrepancies`,
        },
        {
          label: 'Median time to confirm',
          value: formatMinutes(data.median_time_to_confirm_minutes),
          hint: `90th percentile: ${formatMinutes(data.p90_time_to_confirm_minutes)}`,
        },
        {
          label: 'Rejection rate',
          value: formatRate(data.rejection_rate),
          hint: `${t.rejected} rejected`,
        },
        {
          label: 'Discrepancy rate',
          value: formatRate(data.discrepancy_rate),
          hint: `${t.cancelled} cancelled · ${t.expired} expired`,
        },
      ].map((s) => (
        <div
          key={s.label}
          className="rounded-card border border-outline-variant bg-surface p-4 shadow-xs"
        >
          <Stat {...s} />
        </div>
      ))}
    </dl>
  );
}

function Movement({ data }: { data: AnalyticsOverview }) {
  const shaped = useMemo(() => shapeSeries(data.series, data.bucket), [data]);
  const empty = shaped.bars.every((b) => b.total === 0);
  return (
    <Card
      title="Completed handovers"
      description="Counted in the period each handover was completed. Rejected, cancelled and expired ones are in the table."
    >
      {empty ? (
        <EmptyState title="No completed handovers in this range" />
      ) : (
        <StackedBarChart
          bars={shaped.bars}
          max={shaped.max}
          ticks={shaped.ticks}
          title={`Completed handovers ${data.bucket === 'day' ? 'per day' : `per ${data.bucket}`}, ${data.from} to ${data.to}`}
        />
      )}
      <details className="mt-4">
        <summary className="cursor-pointer text-sm font-medium text-brand-700">
          Show the data as a table
        </summary>
        <div className="mt-3 rounded-lg border border-outline-variant">
          <Table
            caption="Handover outcomes per period"
            minWidth="40rem"
            head={
              <>
                <th scope="col" className={TH}>
                  Period starting
                </th>
                {['Issued', 'Transferred', 'Returned', 'Rejected', 'Cancelled', 'Expired'].map(
                  (h) => (
                    <th key={h} scope="col" className={`${TH} text-right`}>
                      {h}
                    </th>
                  ),
                )}
              </>
            }
          >
            {data.series.map((p) => (
              <tr key={p.bucket_start}>
                <th scope="row" className={`${TD} font-normal whitespace-nowrap text-ink`}>
                  {p.bucket_start}
                </th>
                {[p.issued, p.transferred, p.returned, p.rejected, p.cancelled, p.expired].map(
                  (v, i) => (
                    <td key={i} className={`${TD} text-right tabular-nums`}>
                      {v}
                    </td>
                  ),
                )}
              </tr>
            ))}
          </Table>
        </div>
      </details>
    </Card>
  );
}

function TopCategories({ data }: { data: AnalyticsOverview }) {
  const list = data.top_categories_by_movement;
  const max = Math.max(1, ...list.map((c) => c.handovers));
  return (
    <Card title="Most moved categories" description="Completed handovers in the range.">
      {list.length === 0 ? (
        <p className="text-sm text-ink-muted">Nothing moved in this range.</p>
      ) : (
        <ol className="space-y-3">
          {list.map((c) => (
            <li key={c.category}>
              <div className="flex justify-between text-sm text-ink">
                <span>{c.category}</span>
                <span className="tabular-nums">{c.handovers}</span>
              </div>
              <div className="mt-1 h-2 rounded-full bg-surface-variant" aria-hidden="true">
                <div
                  className="h-full rounded-full bg-brand-700"
                  style={{ width: `${(c.handovers / max) * 100}%` }}
                />
              </div>
            </li>
          ))}
        </ol>
      )}
    </Card>
  );
}
