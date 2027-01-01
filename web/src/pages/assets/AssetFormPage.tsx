import { useRef } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { useOrg } from '../../org/OrgContext';
import { useAsset, useCategories, useCreateAsset, useUpdateAsset } from '../../data/assets';
import { useDepartments, useLocations } from '../../data/organization';
import {
  EMPTY_ASSET_FORM,
  formValuesFromAsset,
  toCreatePayload,
  toUpdatePayload,
} from '../../lib/assetForm';
import { PageHeader, EmptyState } from '../../components/Card';
import { ErrorAlert } from '../../components/Alert';
import { Spinner } from '../../components/Spinner';
import { Icon } from '../../components/Icon';
import { buttonClasses } from '../../components/buttonStyles';
import { AssetForm } from './AssetForm';

export default function AssetFormPage() {
  const { assetId } = useParams();
  const mode = assetId ? 'edit' : 'create';
  const { current } = useOrg();
  const orgId = current.organization.id;
  const navigate = useNavigate();
  const asset = useAsset(orgId, assetId ?? '');
  const categories = useCategories(orgId);
  const locations = useLocations(orgId);
  const departments = useDepartments(orgId);
  const create = useCreateAsset(orgId);
  const update = useUpdateAsset(orgId);
  // One idempotency key per form visit, so a double submit or retry can't create two assets.
  const clientId = useRef<string>(crypto.randomUUID());

  const back = assetId ? `/items/${assetId}` : '/items';

  if (mode === 'edit') {
    if (asset.isPending) {
      return (
        <div className="flex justify-center py-24 text-brand-600">
          <Spinner size="lg" label="Loading item" />
        </div>
      );
    }
    if (asset.isError) return <ErrorAlert error={asset.error} />;
    if (!asset.data) {
      return (
        <EmptyState
          title="Item not found"
          action={
            <Link to="/items" className={buttonClasses('secondary')}>
              Back to items
            </Link>
          }
        />
      );
    }
    if (asset.data.archived_at) {
      return (
        <EmptyState
          title="Archived items can’t be edited"
          action={
            <Link to={back} className={buttonClasses('secondary')}>
              Back to item
            </Link>
          }
        >
          Restore it first.
        </EmptyState>
      );
    }
  }

  const existing = asset.data ?? null;

  return (
    <div className="mx-auto max-w-3xl">
      <PageHeader
        back={
          <Link
            to={back}
            className="-ml-1 inline-flex min-h-11 items-center gap-1 font-semibold text-blue hover:text-blue-deep"
          >
            <Icon name="chevronLeft" className="size-4" />
            {mode === 'edit' ? existing?.name : 'Items'}
          </Link>
        }
        title={mode === 'create' ? 'Add item' : 'Edit item'}
        description={
          mode === 'create'
            ? 'It gets its own QR code. You can print the label afterwards.'
            : undefined
        }
      />
      <AssetForm
        key={existing?.id ?? 'new'}
        mode={mode}
        initial={existing ? formValuesFromAsset(existing) : EMPTY_ASSET_FORM}
        categories={categories.data ?? []}
        locations={locations.data ?? []}
        departments={departments.data ?? []}
        onCancel={() => void navigate(back)}
        onSubmit={async (values) => {
          if (mode === 'create') {
            const created = await create.mutateAsync(
              toCreatePayload(values, orgId, clientId.current),
            );
            void navigate(`/items/${created.id}`, { replace: true });
          } else if (existing) {
            await update.mutateAsync({
              id: existing.id,
              update: toUpdatePayload(values, existing),
            });
            void navigate(`/items/${existing.id}`, { replace: true });
          }
        }}
      />
    </div>
  );
}
