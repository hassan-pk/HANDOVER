import type {
  AssetCondition,
  AssetRow,
  AssetStatus,
  AssetUpdate,
  CreateAssetPayload,
} from './database.types';

export type AssetFormValues = {
  name: string;
  category: string;
  asset_tag: string;
  brand: string;
  model: string;
  serial_number: string;
  description: string;
  condition: AssetCondition;
  status: AssetStatus;
  location_id: string;
  department_id: string;
};

export type AssetFormErrors = Partial<Record<keyof AssetFormValues, string>>;

export const EMPTY_ASSET_FORM: AssetFormValues = {
  name: '',
  category: '',
  asset_tag: '',
  brand: '',
  model: '',
  serial_number: '',
  description: '',
  condition: 'good',
  status: 'available',
  location_id: '',
  department_id: '',
};

/** Limits mirror the CHECK constraints and private.assets_normalize in the M2 migration. */
export const ASSET_LIMITS = {
  name: 120,
  category: 60,
  asset_tag: 32,
  brand: 120,
  model: 120,
  serial_number: 120,
  description: 2000,
} as const;

/** Statuses a manager may pick by hand; 'assigned' is set only by handovers. */
export const EDITABLE_STATUSES: readonly AssetStatus[] = [
  'available',
  'maintenance',
  'retired',
  'lost',
];

export function validateAssetForm(
  values: AssetFormValues,
  mode: 'create' | 'edit',
): AssetFormErrors {
  const errors: AssetFormErrors = {};
  const name = values.name.trim();
  const category = values.category.trim();
  const tag = values.asset_tag.trim();

  if (!name) errors.name = 'Enter a name.';
  else if (name.length > ASSET_LIMITS.name)
    errors.name = `Use at most ${ASSET_LIMITS.name} characters.`;

  if (!category) errors.category = 'Enter a category, e.g. Laptop.';
  else if (category.length > ASSET_LIMITS.category)
    errors.category = `Use at most ${ASSET_LIMITS.category} characters.`;

  if (mode === 'edit' && !tag) errors.asset_tag = 'The asset tag can’t be blank.';
  else if (tag.length > ASSET_LIMITS.asset_tag)
    errors.asset_tag = `Use at most ${ASSET_LIMITS.asset_tag} characters.`;

  for (const key of ['brand', 'model', 'serial_number'] as const) {
    if (values[key].trim().length > ASSET_LIMITS[key])
      errors[key] = `Use at most ${ASSET_LIMITS[key]} characters.`;
  }
  if (values.description.trim().length > ASSET_LIMITS.description) {
    errors.description = `Use at most ${ASSET_LIMITS.description} characters.`;
  }
  return errors;
}

const blankToNull = (value: string): string | null => {
  const trimmed = value.trim();
  return trimmed === '' ? null : trimmed;
};

export function toCreatePayload(
  values: AssetFormValues,
  organizationId: string,
  clientId: string,
): CreateAssetPayload {
  return {
    client_id: clientId,
    organization_id: organizationId,
    name: values.name.trim(),
    category: values.category.trim(),
    asset_tag: blankToNull(values.asset_tag),
    brand: blankToNull(values.brand),
    model: blankToNull(values.model),
    serial_number: blankToNull(values.serial_number),
    description: blankToNull(values.description),
    condition: values.condition,
    location_id: blankToNull(values.location_id),
    department_id: blankToNull(values.department_id),
  };
}

/**
 * The PATCH body for an edit: exactly the client-writable columns (grant update … on assets),
 * never organization_id, client_id, qr_token, created_by or timestamps. `status` is only sent
 * when the asset is not handover-managed ('assigned'), and archived_at is handled separately.
 */
export function toUpdatePayload(
  values: AssetFormValues,
  current: Pick<AssetRow, 'status'>,
): AssetUpdate {
  const update: AssetUpdate = {
    asset_tag: values.asset_tag.trim(),
    name: values.name.trim(),
    category: values.category.trim(),
    brand: blankToNull(values.brand),
    model: blankToNull(values.model),
    serial_number: blankToNull(values.serial_number),
    description: blankToNull(values.description),
    condition: values.condition,
    location_id: blankToNull(values.location_id),
    department_id: blankToNull(values.department_id),
  };
  if (current.status !== 'assigned' && values.status !== 'assigned') update.status = values.status;
  return update;
}

export function formValuesFromAsset(asset: AssetRow): AssetFormValues {
  return {
    name: asset.name,
    category: asset.category,
    asset_tag: asset.asset_tag,
    brand: asset.brand ?? '',
    model: asset.model ?? '',
    serial_number: asset.serial_number ?? '',
    description: asset.description ?? '',
    condition: asset.condition,
    status: asset.status,
    location_id: asset.location_id ?? '',
    department_id: asset.department_id ?? '',
  };
}
