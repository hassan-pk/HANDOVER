import { useRef, useState, type ReactNode } from 'react';
import { Link, useParams } from 'react-router';
import { useOrg } from '../../org/OrgContext';
import {
  useAsset,
  useAssetHistory,
  useAssetPhotos,
  useRemoveAssetPhoto,
  useRotateQrToken,
  useSetArchived,
  useSetPrimaryPhoto,
  useUploadAssetPhoto,
  type PhotoWithUrl,
} from '../../data/assets';
import { ACCEPTED_IMAGE_TYPES, MAX_ASSET_PHOTOS, validatePhotoFile } from '../../lib/uploads';
import { useDepartments, useLocations, useMembers } from '../../data/organization';
import {
  CONDITION_LABEL,
  describeHistoryEvent,
  formatDateTime,
  formatRelative,
} from '../../lib/format';
import { can } from '../../lib/roles';
import { assetQrPayload, downloadBlob, labelFileName, renderLabelPng } from '../../lib/qr';
import { saveLabelSelection } from '../../lib/labelSelection';
import { Card, EmptyState, PageHeader } from '../../components/Card';
import { Badge, StatusBadge } from '../../components/Badge';
import { Alert, ErrorAlert } from '../../components/Alert';
import { Button } from '../../components/Button';
import { buttonClasses } from '../../components/buttonStyles';
import { ConfirmDialog } from '../../components/ConfirmDialog';
import { Icon } from '../../components/Icon';
import { QrImage } from '../../components/QrImage';
import { Spinner } from '../../components/Spinner';
import type { AssetRow } from '../../lib/database.types';
import { useNavigate } from 'react-router';

export default function AssetDetailPage() {
  const { assetId = '' } = useParams();
  const { current } = useOrg();
  const orgId = current.organization.id;
  const asset = useAsset(orgId, assetId);

  if (asset.isPending) {
    return (
      <div className="flex justify-center py-24 text-brand-600">
        <Spinner size="lg" label="Loading asset" />
      </div>
    );
  }
  if (asset.isError) return <ErrorAlert error={asset.error} />;
  if (!asset.data) {
    return (
      <EmptyState
        title="Asset not found"
        action={
          <Link to="/assets" className={buttonClasses('secondary')}>
            Back to assets
          </Link>
        }
      >
        It may belong to another organization, or the link may be wrong.
      </EmptyState>
    );
  }
  return <AssetDetail asset={asset.data} />;
}

function AssetDetail({ asset }: { asset: AssetRow }) {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const canManage = can.manageAssets(current.role);
  const navigate = useNavigate();
  const locations = useLocations(orgId);
  const departments = useDepartments(orgId);
  const members = useMembers(orgId);
  const archive = useSetArchived(orgId);
  const rotate = useRotateQrToken(orgId);
  const [confirm, setConfirm] = useState<'archive' | 'rotate' | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [pngBusy, setPngBusy] = useState(false);
  const [pngError, setPngError] = useState<unknown>(null);

  const archived = asset.archived_at !== null;
  const locationName = locations.data?.find((l) => l.id === asset.location_id)?.name;
  const departmentName = departments.data?.find((d) => d.id === asset.department_id)?.name;
  const createdBy = members.data?.find((m) => m.id === asset.created_by)?.fullName;

  async function downloadPng() {
    setPngBusy(true);
    setPngError(null);
    try {
      const blob = await renderLabelPng({
        name: asset.name,
        assetTag: asset.asset_tag,
        qrToken: asset.qr_token,
        organizationName: current.organization.name,
      });
      downloadBlob(blob, labelFileName(asset.asset_tag));
    } catch (e) {
      setPngError(e);
    } finally {
      setPngBusy(false);
    }
  }

  return (
    <>
      <PageHeader
        back={
          <Link
            to="/assets"
            className="inline-flex items-center gap-1 text-sm font-medium text-brand-700 hover:underline"
          >
            <Icon name="chevronLeft" className="size-4" />
            Assets
          </Link>
        }
        title={
          <span className="flex flex-wrap items-center gap-3">
            {asset.name}
            <StatusBadge status={asset.status} />
            {archived && <Badge tone="neutral">Archived</Badge>}
          </span>
        }
        description={
          <>
            <span className="font-mono">{asset.asset_tag}</span> · {asset.category}
          </>
        }
        actions={
          <>
            <Link to={`/handovers?asset=${asset.id}`} className={buttonClasses('secondary')}>
              <Icon name="handover" className="size-4" />
              Handovers
            </Link>
            {canManage && (
              <>
                {!archived && (
                  <Link to={`/assets/${asset.id}/edit`} className={buttonClasses('secondary')}>
                    <Icon name="edit" className="size-4" />
                    Edit
                  </Link>
                )}
                <Button variant="secondary" onClick={() => setConfirm('archive')}>
                  <Icon name="archive" className="size-4" />
                  {archived ? 'Restore' : 'Archive'}
                </Button>
              </>
            )}
          </>
        }
      />

      <div className="space-y-4" aria-live="polite">
        {notice && (
          <Alert
            tone="success"
            action={
              <Button
                size="sm"
                variant="ghost"
                onClick={() => setNotice(null)}
                aria-label="Dismiss"
              >
                ✕
              </Button>
            }
          >
            {notice}
          </Alert>
        )}
        {archive.isError && <ErrorAlert error={archive.error} />}
        {rotate.isError && <ErrorAlert error={rotate.error} />}
        {archived && (
          <Alert tone="warning" title="This asset is archived">
            It no longer counts toward your plan and can’t be handed over.
            {canManage && ' Restore it to track it again.'}
          </Alert>
        )}
      </div>

      <div className="mt-4 grid gap-6 lg:grid-cols-[minmax(0,1fr)_20rem]">
        <div className="space-y-6">
          <Card title="Details">
            <dl className="grid gap-x-6 gap-y-4 sm:grid-cols-2">
              <Detail label="Asset tag" mono>
                {asset.asset_tag}
              </Detail>
              <Detail label="Category">{asset.category}</Detail>
              <Detail label="Brand">{asset.brand}</Detail>
              <Detail label="Model">{asset.model}</Detail>
              <Detail label="Serial number" mono>
                {asset.serial_number}
              </Detail>
              <Detail label="Condition">{CONDITION_LABEL[asset.condition]}</Detail>
              <Detail label="Location">{asset.location_id ? (locationName ?? '…') : null}</Detail>
              <Detail label="Department">
                {asset.department_id ? (departmentName ?? '…') : null}
              </Detail>
              <Detail label="Added">
                {formatDateTime(asset.created_at)}
                {createdBy ? ` by ${createdBy}` : ''}
              </Detail>
              <Detail label="Last updated">{formatDateTime(asset.updated_at)}</Detail>
              {asset.description && (
                <div className="sm:col-span-2">
                  <dt className="text-xs font-medium text-ink-muted">Description</dt>
                  <dd className="mt-1 text-sm whitespace-pre-line text-ink">{asset.description}</dd>
                </div>
              )}
            </dl>
          </Card>

          <Photos assetId={asset.id} archived={archived} />

          <History assetId={asset.id} />
        </div>

        <div className="space-y-6">
          <Card title="QR label">
            <div className="flex flex-col items-center gap-3">
              <div className="rounded-lg border border-outline-variant bg-white p-3">
                <QrImage
                  payload={assetQrPayload(asset.qr_token)}
                  alt={`QR code for ${asset.name}`}
                  className="size-40"
                />
              </div>
              <p className="font-mono text-xs text-ink-muted">{asset.asset_tag}</p>
            </div>
            {pngError != null && (
              <div className="mt-3">
                <ErrorAlert error={pngError} />
              </div>
            )}
            <div className="mt-4 grid gap-2">
              <Button variant="secondary" onClick={() => void downloadPng()} loading={pngBusy}>
                <Icon name="download" className="size-4" />
                Download PNG
              </Button>
              {canManage && (
                <>
                  <Button
                    variant="secondary"
                    onClick={() => {
                      saveLabelSelection(orgId, [asset.id]);
                      void navigate('/labels');
                    }}
                  >
                    <Icon name="printer" className="size-4" />
                    Print on label sheet
                  </Button>
                  <Button variant="ghost" onClick={() => setConfirm('rotate')}>
                    <Icon name="refresh" className="size-4" />
                    Replace QR code…
                  </Button>
                </>
              )}
            </div>
          </Card>
        </div>
      </div>

      <ConfirmDialog
        open={confirm === 'archive'}
        title={archived ? `Restore ${asset.name}?` : `Archive ${asset.name}?`}
        confirmLabel={archived ? 'Restore' : 'Archive'}
        tone={archived ? 'primary' : 'danger'}
        busy={archive.isPending}
        onClose={() => setConfirm(null)}
        onConfirm={() =>
          archive.mutate(
            { id: asset.id, archived: !archived },
            {
              onSuccess: () => {
                setConfirm(null);
                setNotice(archived ? 'Asset restored.' : 'Asset archived.');
              },
              onError: () => setConfirm(null),
            },
          )
        }
      >
        {archived ? (
          <p>The asset becomes active again and counts toward your plan’s asset limit.</p>
        ) : (
          <p>
            Archived assets are hidden from lists and can’t be handed over. Their history is kept,
            and you can restore them later.
          </p>
        )}
      </ConfirmDialog>

      <ConfirmDialog
        open={confirm === 'rotate'}
        title="Replace this QR code?"
        confirmLabel="Replace QR code"
        tone="danger"
        busy={rotate.isPending}
        onClose={() => setConfirm(null)}
        onConfirm={() =>
          rotate.mutate(asset.id, {
            onSuccess: () => {
              setConfirm(null);
              setNotice('QR code replaced. Print a new label and stick it over the old one.');
            },
            onError: () => setConfirm(null),
          })
        }
      >
        <p>
          <strong className="text-ink">
            Labels already printed for this asset will stop working immediately.
          </strong>{' '}
          Scanning them will show “asset not found”.
        </p>
        <p>
          Do this when a label was lost, copied or shared outside your organization. You’ll need to
          print and attach a new label.
        </p>
      </ConfirmDialog>
    </>
  );
}

function Detail({
  label,
  children,
  mono = false,
}: {
  label: string;
  children: ReactNode;
  mono?: boolean;
}) {
  const empty = children === null || children === undefined || children === '';
  return (
    <div>
      <dt className="text-xs font-medium text-ink-muted">{label}</dt>
      <dd
        className={`mt-1 text-sm ${empty ? 'text-ink-muted' : 'text-ink'} ${mono && !empty ? 'font-mono' : ''}`}
      >
        {empty ? '—' : children}
      </dd>
    </div>
  );
}

function Photos({ assetId, archived }: { assetId: string; archived: boolean }) {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const canManage = can.manageAssets(current.role) && !archived;
  const photos = useAssetPhotos(orgId, assetId);
  const upload = useUploadAssetPhoto(orgId);
  const remove = useRemoveAssetPhoto(orgId);
  const setPrimary = useSetPrimaryPhoto(orgId);
  const fileRef = useRef<HTMLInputElement>(null);
  const [fileError, setFileError] = useState<string | undefined>();
  const [removeTarget, setRemoveTarget] = useState<PhotoWithUrl | null>(null);
  const count = photos.data?.length ?? 0;
  const error = upload.error ?? remove.error ?? setPrimary.error;

  return (
    <Card
      title="Photos"
      description={
        canManage
          ? `${count} of ${MAX_ASSET_PHOTOS}. Photos are resized and location data is removed before upload.`
          : 'Managers add photos here or in the Handover app.'
      }
      actions={
        canManage && (
          <>
            <input
              ref={fileRef}
              type="file"
              accept={ACCEPTED_IMAGE_TYPES}
              className="sr-only"
              tabIndex={-1}
              aria-hidden="true"
              onChange={(e) => {
                const file = e.target.files?.[0];
                e.target.value = '';
                if (!file) return;
                const found = validatePhotoFile(file, count);
                setFileError(found);
                if (found) return;
                upload.mutate({ assetId, file, makePrimary: count === 0 });
              }}
            />
            <Button
              size="sm"
              variant="secondary"
              loading={upload.isPending}
              disabled={count >= MAX_ASSET_PHOTOS}
              onClick={() => fileRef.current?.click()}
            >
              <Icon name="upload" className="size-4" />
              Add photo
            </Button>
          </>
        )
      }
    >
      {(fileError || error) && (
        <div className="mb-4">
          {fileError ? <Alert tone="error">{fileError}</Alert> : <ErrorAlert error={error} />}
        </div>
      )}
      {photos.isPending ? (
        <div className="flex justify-center py-6 text-brand-600">
          <Spinner label="Loading photos" />
        </div>
      ) : photos.isError ? (
        <ErrorAlert error={photos.error} />
      ) : photos.data.length === 0 ? (
        <p className="text-sm text-ink-muted">No photos yet.</p>
      ) : (
        <ul className="grid grid-cols-2 gap-3 sm:grid-cols-3 xl:grid-cols-4">
          {photos.data.map((photo, index) => (
            <li key={photo.id} className="space-y-1.5">
              <div className="relative aspect-square overflow-hidden rounded-lg border border-outline-variant bg-surface-variant">
                {photo.url ? (
                  <a
                    href={photo.url}
                    target="_blank"
                    rel="noreferrer noopener"
                    className="block size-full"
                  >
                    <img
                      src={photo.url}
                      alt={`Photo ${index + 1}${photo.isPrimary ? ' (main photo)' : ''}`}
                      loading="lazy"
                      className="size-full object-cover"
                    />
                  </a>
                ) : (
                  <div className="flex size-full items-center justify-center text-xs text-ink-muted">
                    Unavailable
                  </div>
                )}
                {photo.isPrimary && (
                  <span className="absolute top-2 left-2">
                    <Badge tone="navy">Main</Badge>
                  </span>
                )}
              </div>
              {canManage && (
                <div className="flex flex-wrap gap-0.5">
                  {!photo.isPrimary && (
                    <Button
                      size="sm"
                      variant="ghost"
                      className="h-7 px-1.5 text-xs"
                      loading={setPrimary.isPending && setPrimary.variables.photoId === photo.id}
                      onClick={() => setPrimary.mutate({ assetId, photoId: photo.id })}
                      aria-label={`Make photo ${index + 1} the main photo`}
                    >
                      <Icon name="star" className="size-3.5" />
                      Set main
                    </Button>
                  )}
                  <Button
                    size="sm"
                    variant="ghost"
                    className="h-7 px-1.5 text-xs"
                    onClick={() => setRemoveTarget(photo)}
                    aria-label={`Remove photo ${index + 1}`}
                  >
                    <Icon name="trash" className="size-3.5" />
                    Remove
                  </Button>
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
      <ConfirmDialog
        open={removeTarget !== null}
        title="Remove this photo?"
        confirmLabel="Remove photo"
        tone="danger"
        busy={remove.isPending}
        onClose={() => setRemoveTarget(null)}
        onConfirm={() => {
          if (removeTarget)
            remove.mutate(
              { assetId, photo: removeTarget },
              { onSettled: () => setRemoveTarget(null) },
            );
        }}
      >
        <p>
          The asset’s history records that a photo was removed. Photos taken during handovers are
          not affected.
        </p>
      </ConfirmDialog>
    </Card>
  );
}

function History({ assetId }: { assetId: string }) {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const history = useAssetHistory(orgId, assetId);
  const members = useMembers(orgId);
  const names = new Map((members.data ?? []).map((m) => [m.id, m.fullName]));

  return (
    <Card
      title="History"
      description="Every change to this asset, newest first. History can’t be edited."
    >
      {history.isPending ? (
        <div className="flex justify-center py-6 text-brand-600">
          <Spinner label="Loading history" />
        </div>
      ) : history.isError ? (
        <ErrorAlert error={history.error} />
      ) : history.data.length === 0 ? (
        <p className="text-sm text-ink-muted">No history yet.</p>
      ) : (
        <ol className="relative space-y-5 pl-6">
          <span
            aria-hidden="true"
            className="absolute top-2 bottom-2 left-[4.5px] w-px bg-outline"
          />
          {history.data.map((row) => (
            <li key={row.id} className="relative">
              <span
                className={`absolute top-1.5 -left-6 size-2.5 rounded-full ring-4 ring-surface ${
                  row.event === 'qr_rotated' || row.event === 'archived'
                    ? 'bg-warning-700'
                    : row.event === 'created'
                      ? 'bg-success-700'
                      : 'bg-brand-600'
                }`}
                aria-hidden="true"
              />
              <p className="text-sm font-medium text-ink">
                {describeHistoryEvent(row.event, row.details)}
              </p>
              <p className="text-xs text-ink-muted">
                <time dateTime={row.occurred_at} title={formatDateTime(row.occurred_at)}>
                  {formatRelative(row.occurred_at)}
                </time>
                {row.actor_member_id && <> · {names.get(row.actor_member_id) ?? 'A team member'}</>}
                {!row.actor_member_id && <> · System</>}
                {row.handover_id &&
                (row.event.startsWith('handover_') || row.event === 'returned') ? (
                  <>
                    {' · '}
                    <Link
                      to={`/handovers/${row.handover_id}`}
                      className="font-medium text-brand-700 hover:underline"
                    >
                      View handover
                    </Link>
                  </>
                ) : null}
              </p>
            </li>
          ))}
        </ol>
      )}
    </Card>
  );
}
