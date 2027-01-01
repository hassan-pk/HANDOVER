import { useState } from 'react';
import { Link } from 'react-router';
import { useOrg } from '../../org/OrgContext';
import { evidenceSignedUrl, useOpenDiscrepancies } from '../../data/handovers';
import { DISCREPANCY_TYPE_LABEL, HANDOVER_TYPE_LABEL } from '../../lib/handovers';
import { formatDateTime } from '../../lib/format';
import type { OpenDiscrepancyRow } from '../../lib/database.types';
import { Card, EmptyState, PageHeader } from '../../components/Card';
import { Alert, ErrorAlert } from '../../components/Alert';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { LoadingBlock } from '../../components/Loading';
import { Table, TD, TH } from '../../components/Table';
import { ResolveDiscrepancyDialog } from '../handovers/ResolveDiscrepancyDialog';

export default function DiscrepanciesPage() {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const list = useOpenDiscrepancies(orgId);
  const [target, setTarget] = useState<OpenDiscrepancyRow | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [photoError, setPhotoError] = useState<unknown>(null);

  async function openPhoto(path: string) {
    // Open the tab synchronously (popup blockers), then point it at the signed URL.
    const tab = window.open('', '_blank');
    setPhotoError(null);
    try {
      const url = await evidenceSignedUrl(path);
      if (tab) {
        tab.opener = null;
        tab.location.href = url;
      } else window.location.assign(url);
    } catch (e) {
      tab?.close();
      setPhotoError(e);
    }
  }

  return (
    <>
      <PageHeader
        title="Discrepancies"
        description="Problems reported at handover that still need a resolution, oldest first."
      />
      <div className="mb-4 space-y-3" aria-live="polite">
        {notice && <Alert tone="success">{notice}</Alert>}
        {photoError != null && <ErrorAlert error={photoError} />}
      </div>
      <Card
        title="Open discrepancies"
        description={list.data ? `${list.data.length} open` : undefined}
        padded={false}
      >
        {list.isPending ? (
          <LoadingBlock label="Loading discrepancies" />
        ) : list.isError ? (
          <div className="p-5 sm:px-7">
            <ErrorAlert error={list.error} />
          </div>
        ) : list.data.length === 0 ? (
          <EmptyState title="Nothing to resolve">
            Every reported discrepancy has a resolution. New ones appear here when a receiver
            reports a problem.
          </EmptyState>
        ) : (
          <Table
            caption="Open discrepancies"
            minWidth="56rem"
            head={
              <>
                <th scope="col" className={TH}>
                  Problem
                </th>
                <th scope="col" className={TH}>
                  Item
                </th>
                <th scope="col" className={TH}>
                  Handover
                </th>
                <th scope="col" className={TH}>
                  Reported
                </th>
                <th scope="col" className={`${TH} relative`}>
                  <span className="sr-only">Actions</span>
                </th>
              </>
            }
          >
            {list.data.map((d) => (
              <tr key={d.discrepancy_id} className="align-top">
                <td className={`${TD} max-w-sm`}>
                  <p className="font-medium text-ink">
                    {DISCREPANCY_TYPE_LABEL[d.type]}
                    {d.accessory_name && (
                      <span className="font-normal text-ink-muted"> · {d.accessory_name}</span>
                    )}
                  </p>
                  <p className="mt-0.5 text-ink">{d.description}</p>
                  {d.photo_path && (
                    <button
                      type="button"
                      onClick={() => void openPhoto(d.photo_path ?? '')}
                      className="mt-1 text-sm font-semibold text-blue-deep hover:underline"
                    >
                      View photo
                    </button>
                  )}
                </td>
                <td className={TD}>
                  <Link
                    to={`/items/${d.asset_id}`}
                    className="text-ink hover:text-brand-700 hover:underline"
                  >
                    {d.asset_name}
                  </Link>
                  <p className="text-sm text-ink-muted">{d.asset_tag}</p>
                </td>
                <td className={TD}>
                  <Link
                    to={`/handovers/${d.handover_id}`}
                    className="font-semibold text-blue-deep hover:underline"
                  >
                    {HANDOVER_TYPE_LABEL[d.handover_type]}
                  </Link>
                  <p className="text-sm text-ink-muted">{d.receipt_number ?? '—'}</p>
                  <p className="text-sm text-ink-muted">
                    {d.sender_name} → {d.receiver_name ?? 'External'}
                  </p>
                </td>
                <td className={`${TD} whitespace-nowrap`}>
                  <p className="text-ink">{d.reported_by_name}</p>
                  <p className="text-sm text-ink-muted">{formatDateTime(d.reported_at)}</p>
                  <Badge tone={d.age_days >= 7 ? 'warning' : 'neutral'}>
                    {d.age_days === 0
                      ? 'Today'
                      : `${d.age_days} day${d.age_days === 1 ? '' : 's'} old`}
                  </Badge>
                </td>
                <td className={`${TD} text-right`}>
                  <Button size="sm" variant="secondary" onClick={() => setTarget(d)}>
                    Resolve
                  </Button>
                </td>
              </tr>
            ))}
          </Table>
        )}
      </Card>
      <ResolveDiscrepancyDialog
        discrepancyId={target?.discrepancy_id ?? null}
        summary={
          target
            ? `${DISCREPANCY_TYPE_LABEL[target.type]} on ${target.asset_name}: ${target.description}`
            : ''
        }
        onClose={() => setTarget(null)}
        onResolved={() => setNotice('Discrepancy resolved. It no longer counts as open.')}
      />
    </>
  );
}
