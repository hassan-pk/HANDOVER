import { useMemo, useState, type ReactNode } from 'react';
import { Link, useParams } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { useOrg } from '../../org/OrgContext';
import {
  downloadReceipt,
  HANDOVER_PHOTOS_BUCKET,
  receiptSignedUrl,
  SIGNATURES_BUCKET,
  useCancelHandover,
  useHandover,
  useHandoverMedia,
  type HandoverDetail,
} from '../../data/handovers';
import { useMemberNames } from '../../data/team';
import { useLocations } from '../../data/organization';
import {
  canCancelHandover,
  DECISION_LABEL,
  DISCREPANCY_TYPE_LABEL,
  HANDOVER_TYPE_LABEL,
  isRejectedBySystem,
  MOBILE_ONLY_NOTE,
  receiptFileName,
  receiptOverdue,
  receiptState,
  sha256Hex,
} from '../../lib/handovers';
import { CONDITION_LABEL, describeHistoryEvent, formatDateTime } from '../../lib/format';
import { can } from '../../lib/roles';
import { downloadBlob } from '../../lib/qr';
import type {
  HandoverAcknowledgementRow,
  HandoverDiscrepancyRow,
  PartyRole,
} from '../../lib/database.types';
import { Card, EmptyState, PageHeader } from '../../components/Card';
import { Alert, ErrorAlert } from '../../components/Alert';
import { Badge, HandoverStatusBadge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { buttonClasses } from '../../components/buttonStyles';
import { ConfirmDialog } from '../../components/ConfirmDialog';
import { TextAreaField } from '../../components/Field';
import { Icon } from '../../components/Icon';
import { Spinner } from '../../components/Spinner';
import { LoadingBlock } from '../../components/Loading';
import { Table, TD, TH } from '../../components/Table';
import { ResolveDiscrepancyDialog } from './ResolveDiscrepancyDialog';

export default function HandoverDetailPage() {
  const { handoverId = '' } = useParams();
  const { current } = useOrg();
  const detail = useHandover(current.organization.id, handoverId);

  if (detail.isPending) return <LoadingBlock label="Loading handover" padding="py-24" />;
  if (detail.isError) return <ErrorAlert error={detail.error} />;
  if (!detail.data) {
    return (
      <EmptyState
        title="Handover not found"
        action={
          <Link to="/handovers" className={buttonClasses('secondary')}>
            Back to handovers
          </Link>
        }
      >
        It may belong to another organization, or you may not be one of its parties.
      </EmptyState>
    );
  }
  return <HandoverView detail={detail.data} />;
}

function HandoverView({ detail }: { detail: HandoverDetail }) {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const { handover: h, asset, acknowledgements, discrepancies } = detail;
  const names = useMemberNames(orgId);
  const locations = useLocations(orgId);
  const cancel = useCancelHandover(orgId);
  const [cancelOpen, setCancelOpen] = useState(false);
  const [reason, setReason] = useState('');
  const [notice, setNotice] = useState<string | null>(null);
  const name = (id: string | null) => (id ? (names.get(id) ?? 'A team member') : 'External');

  const systemRejected = isRejectedBySystem(h, acknowledgements);
  const sender = acknowledgements.find((a) => a.party === 'sender');
  const receiver = acknowledgements.find((a) => a.party === 'receiver');
  const cancellable = canCancelHandover(h, { memberId: current.memberId, role: current.role });
  const location = h.location_id
    ? (locations.data?.find((l) => l.id === h.location_id)?.name ?? 'A location')
    : null;

  const photoPaths = useMemo(() => detail.photos.map((p) => p.storage_path), [detail.photos]);
  const signaturePaths = useMemo(
    () => acknowledgements.flatMap((a) => (a.signature_path ? [a.signature_path] : [])),
    [acknowledgements],
  );
  const media = useHandoverMedia(orgId, h.id, photoPaths, signaturePaths);
  const urlFor = (bucket: string, path: string) => media.data?.get(`${bucket}:${path}`) ?? null;

  return (
    <>
      <PageHeader
        back={
          <Link
            to="/handovers"
            className="inline-flex items-center gap-1 text-sm font-medium text-brand-700 hover:underline"
          >
            <Icon name="chevronLeft" className="size-4" />
            Handovers
          </Link>
        }
        title={
          <span className="flex flex-wrap items-center gap-3">
            {HANDOVER_TYPE_LABEL[h.type]} · {asset?.name ?? 'Asset'}
            <HandoverStatusBadge status={h.status} />
          </span>
        }
        description={
          <>
            <span className="font-mono">{h.receipt_number ?? 'No receipt number'}</span> ·{' '}
            {name(h.sender_member_id)} → {name(h.receiver_member_id)}
          </>
        }
        actions={
          cancellable && (
            <Button variant="secondary" onClick={() => setCancelOpen(true)}>
              Cancel handover
            </Button>
          )
        }
      />

      <div className="space-y-4" aria-live="polite">
        {notice && <Alert tone="success">{notice}</Alert>}
        {cancel.isError && <ErrorAlert error={cancel.error} />}
        <StatusBanner detail={detail} systemRejected={systemRejected} />
      </div>

      <div className="mt-4 grid gap-6 lg:grid-cols-[minmax(0,1fr)_22rem]">
        <div className="min-w-0 space-y-6">
          <Card title="Parties">
            <dl className="grid gap-x-6 gap-y-4 sm:grid-cols-2">
              <Detail label="From (sender)">{name(h.sender_member_id)}</Detail>
              <Detail label="To (receiver)">{name(h.receiver_member_id)}</Detail>
              <Detail label="Started by">
                {name(h.initiated_by)} · {formatDateTime(h.created_at)}
              </Detail>
              <Detail label="Location">{location}</Detail>
              {h.status === 'pending' && (
                <Detail label="Expires">{formatDateTime(h.expires_at)}</Detail>
              )}
              {h.completed_at && (
                <Detail label="Completed">{formatDateTime(h.completed_at)}</Detail>
              )}
              {h.notes && (
                <div className="sm:col-span-2">
                  <dt className="text-xs font-medium text-ink-muted">Notes</dt>
                  <dd className="mt-1 text-sm whitespace-pre-line text-ink">{h.notes}</dd>
                </div>
              )}
            </dl>
          </Card>

          <Card title="Inspections" description="Each person records the condition they see.">
            <div className="grid gap-6 sm:grid-cols-2">
              <Inspection
                title="Sender"
                ack={sender}
                personName={name(h.sender_member_id)}
                signatureUrl={
                  sender?.signature_path ? urlFor(SIGNATURES_BUCKET, sender.signature_path) : null
                }
                emptyText="No sender inspection."
              />
              <Inspection
                title="Receiver"
                ack={receiver}
                personName={name(h.receiver_member_id)}
                signatureUrl={
                  receiver?.signature_path
                    ? urlFor(SIGNATURES_BUCKET, receiver.signature_path)
                    : null
                }
                emptyText={
                  systemRejected
                    ? 'None: the receiver’s account was deleted before they responded.'
                    : h.status === 'pending'
                      ? 'Waiting for the receiver.'
                      : 'The receiver did not respond.'
                }
              />
            </div>
          </Card>

          <Accessories detail={detail} />

          <Discrepancies
            discrepancies={discrepancies}
            accessories={detail.accessories}
            names={names}
            onResolved={() => setNotice('Discrepancy resolved.')}
          />

          <Card title="Photos" description="Evidence taken in the app. It can’t be changed.">
            {detail.photos.length === 0 ? (
              <p className="text-sm text-ink-muted">No photos.</p>
            ) : media.isError ? (
              <ErrorAlert error={media.error} />
            ) : (
              <ul className="grid grid-cols-2 gap-3 sm:grid-cols-3 xl:grid-cols-4">
                {detail.photos.map((p, i) => {
                  const url = urlFor(HANDOVER_PHOTOS_BUCKET, p.storage_path);
                  return (
                    <li key={p.id} className="space-y-1">
                      <div className="aspect-square overflow-hidden rounded-lg border border-outline-variant bg-surface-variant">
                        {url ? (
                          <a
                            href={url}
                            target="_blank"
                            rel="noreferrer noopener"
                            className="block size-full"
                          >
                            <img
                              src={url}
                              alt={p.caption ?? `${partyLabel(p.party)} photo ${i + 1}`}
                              loading="lazy"
                              className="size-full object-cover"
                            />
                          </a>
                        ) : (
                          <div className="flex size-full items-center justify-center text-xs text-ink-muted">
                            {media.isPending ? <Spinner label="Loading photo" /> : 'Unavailable'}
                          </div>
                        )}
                      </div>
                      <p className="text-xs text-ink-muted">
                        {partyLabel(p.party)}
                        {p.caption ? ` · ${p.caption}` : ''}
                      </p>
                    </li>
                  );
                })}
              </ul>
            )}
          </Card>

          <Timeline detail={detail} names={names} />
        </div>

        <div className="order-first space-y-6 lg:order-none">
          <ReceiptCard detail={detail} />
          <Card title="Asset">
            {asset ? (
              <div className="space-y-1 text-sm">
                <Link
                  to={`/assets/${asset.id}`}
                  className="font-medium text-brand-700 hover:underline"
                >
                  {asset.name}
                </Link>
                <p className="font-mono text-xs text-ink-muted">{asset.asset_tag}</p>
                <p className="text-ink-muted">{asset.category}</p>
                <Link
                  to={`/handovers?asset=${asset.id}`}
                  className="inline-block pt-2 text-sm font-medium text-brand-700 hover:underline"
                >
                  All handovers of this asset
                </Link>
              </div>
            ) : (
              <p className="text-sm text-ink-muted">Asset not available.</p>
            )}
          </Card>
          <p className="text-xs text-ink-muted">{MOBILE_ONLY_NOTE}</p>
        </div>
      </div>

      <ConfirmDialog
        open={cancelOpen}
        title="Cancel this handover?"
        confirmLabel="Cancel handover"
        tone="danger"
        busy={cancel.isPending}
        confirmDisabled={reason.trim().length > 500}
        onClose={() => setCancelOpen(false)}
        onConfirm={() =>
          cancel.mutate(
            { id: h.id, reason },
            {
              onSuccess: () => {
                setCancelOpen(false);
                setReason('');
                setNotice('Handover cancelled. The asset stays with the sender.');
              },
              onError: () => setCancelOpen(false),
            },
          )
        }
      >
        <p>
          {name(h.receiver_member_id)} won’t be able to accept it any more and will be notified.
          Nothing changes hands.
        </p>
        <TextAreaField
          label="Reason (optional)"
          rows={3}
          maxLength={500}
          value={reason}
          onChange={(e) => setReason(e.target.value)}
          hint={`${reason.trim().length}/500`}
        />
      </ConfirmDialog>
    </>
  );
}

function partyLabel(party: PartyRole) {
  return party === 'sender' ? 'Sender' : 'Receiver';
}

function StatusBanner({
  detail,
  systemRejected,
}: {
  detail: HandoverDetail;
  systemRejected: boolean;
}) {
  const h = detail.handover;
  const receiver = detail.acknowledgements.find((a) => a.party === 'receiver');
  if (systemRejected) {
    return (
      <Alert tone="warning" title="Rejected automatically">
        The receiver’s account was deleted before they responded, so the system rejected this
        handover. No one confirmed or signed for the receiver, and custody did not change.
      </Alert>
    );
  }
  switch (h.status) {
    case 'pending':
      return (
        <Alert tone="info" title="Waiting for the receiver">
          Until they respond, the asset stays with the sender. It expires on{' '}
          {formatDateTime(h.expires_at)}.
        </Alert>
      );
    case 'rejected':
      return (
        <Alert tone="error" title="Rejected — custody did not change">
          {receiver?.notes ?? 'The receiver rejected this handover.'}
        </Alert>
      );
    case 'cancelled':
      return (
        <Alert tone="warning" title={`Cancelled on ${formatDateTime(h.cancelled_at)}`}>
          {h.cancel_reason ?? 'No reason given.'}
        </Alert>
      );
    case 'expired':
      return (
        <Alert tone="warning" title="Expired">
          Nobody responded before {formatDateTime(h.expires_at)}. Custody did not change.
        </Alert>
      );
    case 'completed':
      return receiver?.decision === 'accepted_with_discrepancies' ? (
        <Alert tone="warning" title="Accepted with discrepancies">
          The receiver took the item but reported problems. See the discrepancies below.
        </Alert>
      ) : null;
  }
}

function Detail({ label, children }: { label: string; children: ReactNode }) {
  const empty = children === null || children === undefined || children === '';
  return (
    <div>
      <dt className="text-xs font-medium text-ink-muted">{label}</dt>
      <dd className={`mt-1 text-sm ${empty ? 'text-ink-muted' : 'text-ink'}`}>
        {empty ? '—' : children}
      </dd>
    </div>
  );
}

function Inspection({
  title,
  ack,
  personName,
  signatureUrl,
  emptyText,
}: {
  title: string;
  ack: HandoverAcknowledgementRow | undefined;
  personName: string;
  signatureUrl: string | null;
  emptyText: string;
}) {
  return (
    <section aria-label={`${title} inspection`} className="space-y-2">
      <h3 className="text-sm font-semibold text-ink">{title}</h3>
      {!ack ? (
        <p className="text-sm text-ink-muted">{emptyText}</p>
      ) : (
        <>
          <div className="flex flex-wrap gap-2">
            <Badge
              tone={
                ack.decision === 'confirmed'
                  ? 'success'
                  : ack.decision === 'rejected'
                    ? 'error'
                    : 'warning'
              }
              dot
            >
              {DECISION_LABEL[ack.decision]}
            </Badge>
            <Badge tone="neutral">Condition: {CONDITION_LABEL[ack.condition]}</Badge>
          </div>
          {ack.notes && <p className="text-sm whitespace-pre-line text-ink">{ack.notes}</p>}
          <p className="text-xs text-ink-muted">
            {personName} · {formatDateTime(ack.acknowledged_at)}
          </p>
          {ack.signature_path && (
            <div className="mt-2 rounded-lg border border-outline-variant bg-white p-2">
              {signatureUrl ? (
                <img
                  src={signatureUrl}
                  alt={`Signature of ${personName}`}
                  className="h-20 w-auto"
                />
              ) : (
                <p className="text-xs text-ink-muted">Signature recorded</p>
              )}
            </div>
          )}
        </>
      )}
    </section>
  );
}

function Presence({ value }: { value: boolean | null }) {
  if (value === null) return <span className="text-ink-muted">Not checked</span>;
  return value ? (
    <span className="inline-flex items-center gap-1 text-success-700">
      <Icon name="check" className="size-4" /> Present
    </span>
  ) : (
    <span className="inline-flex items-center gap-1 font-medium text-error-700">
      <Icon name="close" className="size-4" /> Missing
    </span>
  );
}

function Accessories({ detail }: { detail: HandoverDetail }) {
  if (detail.accessories.length === 0) {
    return (
      <Card title="Accessories">
        <p className="text-sm text-ink-muted">No accessories listed.</p>
      </Card>
    );
  }
  return (
    <Card title="Accessories" padded={false}>
      <Table
        caption="Accessories"
        minWidth="32rem"
        head={
          <>
            <th scope="col" className={TH}>
              Item
            </th>
            <th scope="col" className={TH}>
              Qty
            </th>
            <th scope="col" className={TH}>
              Sent
            </th>
            <th scope="col" className={TH}>
              Received
            </th>
          </>
        }
      >
        {detail.accessories.map((a) => (
          <tr key={a.id}>
            <td className={`${TD} text-ink`}>{a.name}</td>
            <td className={`${TD} tabular-nums`}>{a.quantity}</td>
            <td className={TD}>
              <Presence value={a.present_at_send} />
            </td>
            <td className={TD}>
              <Presence value={a.present_at_receipt} />
            </td>
          </tr>
        ))}
      </Table>
    </Card>
  );
}

function Discrepancies({
  discrepancies,
  accessories,
  names,
  onResolved,
}: {
  discrepancies: HandoverDiscrepancyRow[];
  accessories: HandoverDetail['accessories'];
  names: Map<string, string>;
  onResolved: () => void;
}) {
  const { current } = useOrg();
  const canResolve = can.viewReports(current.role);
  const [target, setTarget] = useState<HandoverDiscrepancyRow | null>(null);
  if (discrepancies.length === 0) return null;
  return (
    <Card
      title="Discrepancies"
      description={
        canResolve
          ? 'Problems the receiver reported. Record how each was resolved.'
          : 'Problems the receiver reported. Managers record how they were resolved.'
      }
    >
      <ul className="space-y-4">
        {discrepancies.map((d) => {
          const accessory = accessories.find((a) => a.id === d.accessory_id);
          return (
            <li key={d.id} className="rounded-lg border border-outline-variant p-4">
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div className="min-w-0">
                  <p className="text-sm font-semibold text-ink">
                    {DISCREPANCY_TYPE_LABEL[d.type]}
                    {accessory && <span className="font-normal"> · {accessory.name}</span>}
                  </p>
                  <p className="mt-1 text-sm whitespace-pre-line text-ink">{d.description}</p>
                  <p className="mt-1 text-xs text-ink-muted">
                    Reported by {names.get(d.reported_by) ?? 'a team member'} ·{' '}
                    {formatDateTime(d.created_at)}
                  </p>
                </div>
                {d.resolved_at ? (
                  <Badge tone="success" dot>
                    Resolved
                  </Badge>
                ) : (
                  <span className="flex items-center gap-2">
                    <Badge tone="warning" dot>
                      Open
                    </Badge>
                    {canResolve && (
                      <Button size="sm" variant="secondary" onClick={() => setTarget(d)}>
                        Resolve
                      </Button>
                    )}
                  </span>
                )}
              </div>
              {d.resolved_at && (
                <p className="mt-3 border-t border-outline-variant pt-3 text-sm text-ink">
                  <span className="font-medium">Resolution:</span> {d.resolution_note}
                  <span className="block text-xs text-ink-muted">
                    {d.resolved_by ? (names.get(d.resolved_by) ?? 'A manager') : 'A manager'} ·{' '}
                    {formatDateTime(d.resolved_at)}
                  </span>
                </p>
              )}
            </li>
          );
        })}
      </ul>
      <ResolveDiscrepancyDialog
        discrepancyId={target?.id ?? null}
        summary={target ? `${DISCREPANCY_TYPE_LABEL[target.type]}: ${target.description}` : ''}
        onClose={() => setTarget(null)}
        onResolved={onResolved}
      />
    </Card>
  );
}

/** `rank` orders events written in the same transaction: request, inspection, outcome, follow-up. */
type TimelineItem = { at: string; rank: number; text: string; who?: string; tone: string };

function Timeline({ detail, names }: { detail: HandoverDetail; names: Map<string, string> }) {
  const items = useMemo(() => {
    const list: TimelineItem[] = [];
    for (const e of detail.history) {
      list.push({
        at: e.occurred_at,
        rank: e.event === 'handover_requested' ? 0 : 2,
        text: describeHistoryEvent(e.event, e.details),
        who: e.actor_member_id ? (names.get(e.actor_member_id) ?? 'A team member') : 'System',
        tone:
          e.event.includes('rejected') || e.event.includes('cancelled')
            ? 'bg-warning-700'
            : e.event === 'handover_completed' || e.event === 'returned'
              ? 'bg-success-700'
              : 'bg-brand-600',
      });
    }
    for (const a of detail.acknowledgements) {
      list.push({
        at: a.acknowledged_at,
        rank: 1,
        text: `${partyLabel(a.party)} ${a.party === 'sender' ? 'inspected and confirmed' : DECISION_LABEL[a.decision].toLowerCase()}`,
        who: a.member_id ? (names.get(a.member_id) ?? 'A team member') : undefined,
        tone: 'bg-navy-900',
      });
    }
    for (const d of detail.discrepancies) {
      if (d.resolved_at) {
        list.push({
          at: d.resolved_at,
          rank: 3,
          text: `Discrepancy resolved (${DISCREPANCY_TYPE_LABEL[d.type].toLowerCase()})`,
          who: d.resolved_by ? (names.get(d.resolved_by) ?? 'A manager') : undefined,
          tone: 'bg-success-700',
        });
      }
    }
    return list.sort(
      (a, b) => new Date(a.at).getTime() - new Date(b.at).getTime() || a.rank - b.rank,
    );
  }, [detail, names]);

  return (
    <Card title="Timeline" description="Oldest first. The record can’t be edited.">
      {items.length === 0 ? (
        <p className="text-sm text-ink-muted">No events recorded.</p>
      ) : (
        <ol className="relative space-y-5 pl-6">
          <span
            aria-hidden="true"
            className="absolute top-2 bottom-2 left-[4.5px] w-px bg-outline"
          />
          {items.map((item, i) => (
            <li key={`${item.at}-${i}`} className="relative">
              <span
                aria-hidden="true"
                className={`absolute top-1.5 -left-6 size-2.5 rounded-full ring-4 ring-surface ${item.tone}`}
              />
              <p className="text-sm font-medium text-ink">{item.text}</p>
              <p className="text-xs text-ink-muted">
                <time dateTime={item.at}>{formatDateTime(item.at)}</time>
                {item.who && <> · {item.who}</>}
              </p>
            </li>
          ))}
        </ol>
      )}
    </Card>
  );
}

type Verification = { status: 'match' | 'mismatch'; hash: string; source: string } | null;

function ReceiptCard({ detail }: { detail: HandoverDetail }) {
  const h = detail.handover;
  const state = receiptState(h);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [verification, setVerification] = useState<Verification>(null);
  const [copied, setCopied] = useState(false);
  const path = state.kind === 'ready' ? state.path : null;
  const openUrl = useQuery({
    queryKey: ['receiptUrl', path],
    enabled: Boolean(path),
    staleTime: 4 * 60 * 1000,
    refetchInterval: 4 * 60 * 1000,
    queryFn: () => receiptSignedUrl(path ?? ''),
  });

  async function verify(bytes: ArrayBuffer, source: string) {
    const hash = await sha256Hex(bytes);
    setVerification({
      status: state.kind === 'ready' && hash === state.sha256 ? 'match' : 'mismatch',
      hash,
      source,
    });
  }

  async function downloadAndVerify() {
    if (!path) return;
    setBusy(true);
    setError(null);
    try {
      const blob = await downloadReceipt(path);
      await verify(await blob.arrayBuffer(), 'The downloaded file');
      downloadBlob(blob, receiptFileName(h));
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
    }
  }

  const title = h.status === 'rejected' ? 'Rejection record' : 'Receipt';

  return (
    <Card title={title}>
      {state.kind === 'none' && <p className="text-sm text-ink-muted">{state.reason}</p>}
      {state.kind === 'generating' && receiptOverdue(h) && (
        <p className="text-sm text-ink-muted">
          The PDF hasn’t been generated yet. Receipts normally appear within seconds; if it still
          isn’t here, ask your Handover administrator to re-run receipt generation. The handover
          record itself is complete.
        </p>
      )}
      {state.kind === 'generating' && !receiptOverdue(h) && (
        <div className="flex items-start gap-3 text-sm text-ink" role="status">
          <span className="text-brand-600">
            <Spinner />
          </span>
          <p>
            The PDF is being generated. It normally appears within a few seconds; this page checks
            again automatically.
          </p>
        </div>
      )}
      {state.kind === 'ready' && (
        <div className="space-y-4 text-sm">
          {h.receipt_number && (
            <p className="font-mono text-base font-semibold text-ink">{h.receipt_number}</p>
          )}
          {error != null && <ErrorAlert error={error} />}
          <div className="grid gap-2">
            {openUrl.data ? (
              <a
                href={openUrl.data}
                target="_blank"
                rel="noreferrer noopener"
                className={buttonClasses('secondary')}
              >
                <Icon name="external" className="size-4" />
                Open PDF
              </a>
            ) : (
              <Button variant="secondary" disabled loading={openUrl.isPending}>
                Open PDF
              </Button>
            )}
            <Button variant="primary" onClick={() => void downloadAndVerify()} loading={busy}>
              <Icon name="download" className="size-4" />
              Download and verify
            </Button>
          </div>
          {verification && (
            <Alert
              tone={verification.status === 'match' ? 'success' : 'error'}
              title={
                verification.status === 'match'
                  ? 'Verified: the file is unaltered'
                  : 'This file does not match the receipt'
              }
            >
              {verification.status === 'match'
                ? `${verification.source} has exactly the fingerprint recorded when the receipt was issued.`
                : `${verification.source} has a different fingerprint, so it is not the issued receipt or it was changed.`}
            </Alert>
          )}
          {state.sha256 && (
            <div>
              <p className="text-xs font-medium text-ink-muted">SHA-256 fingerprint</p>
              <p className="mt-1 font-mono text-xs break-all text-ink">{state.sha256}</p>
              <Button
                size="sm"
                variant="ghost"
                className="mt-1 -ml-3"
                onClick={() => {
                  void navigator.clipboard
                    .writeText(state.sha256 ?? '')
                    .then(() => setCopied(true));
                }}
              >
                <Icon name="copy" className="size-4" />
                {copied ? 'Copied' : 'Copy fingerprint'}
              </Button>
            </div>
          )}
          <details className="rounded-lg bg-surface-variant/60 p-3 text-xs text-ink-muted">
            <summary className="cursor-pointer font-medium text-ink">
              How verification works
            </summary>
            <p className="mt-2">
              When the receipt was issued, the server stored the SHA-256 fingerprint of the exact
              PDF. Any change to the file — even re-saving it in a viewer — changes the fingerprint.
              To check a copy someone sends you, choose it below, or run{' '}
              <code className="font-mono">sha256sum receipt.pdf</code> (macOS:{' '}
              <code className="font-mono">shasum -a 256 receipt.pdf</code>) and compare.
            </p>
            <label className="mt-3 block font-medium text-ink">
              Check a PDF file
              <input
                type="file"
                accept="application/pdf"
                className="mt-1 block w-full text-xs"
                onChange={(e) => {
                  const file = e.target.files?.[0];
                  if (file) void file.arrayBuffer().then((b) => verify(b, `“${file.name}”`));
                }}
              />
            </label>
          </details>
        </div>
      )}
    </Card>
  );
}
