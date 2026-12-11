import { useId, useState, type SubmitEvent } from 'react';
import {
  ASSET_LIMITS,
  EDITABLE_STATUSES,
  validateAssetForm,
  type AssetFormErrors,
  type AssetFormValues,
} from '../../lib/assetForm';
import type {
  AssetCondition,
  AssetStatus,
  DepartmentRow,
  LocationRow,
} from '../../lib/database.types';
import { CONDITION_LABEL, CONDITIONS, STATUS_LABEL } from '../../lib/format';
import { SelectField, TextAreaField, TextField } from '../../components/Field';
import { Button } from '../../components/Button';
import { ErrorAlert } from '../../components/Alert';
import { Card } from '../../components/Card';

export type AssetFormProps = {
  mode: 'create' | 'edit';
  initial: AssetFormValues;
  categories: readonly string[];
  locations: readonly Pick<LocationRow, 'id' | 'name'>[];
  departments: readonly Pick<DepartmentRow, 'id' | 'name'>[];
  onSubmit: (values: AssetFormValues) => Promise<void>;
  onCancel: () => void;
};

export function AssetForm({
  mode,
  initial,
  categories,
  locations,
  departments,
  onSubmit,
  onCancel,
}: AssetFormProps) {
  const [values, setValues] = useState<AssetFormValues>(initial);
  const [errors, setErrors] = useState<AssetFormErrors>({});
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const categoryListId = useId();
  const idPrefix = useId();
  const assigned = initial.status === 'assigned';

  const set = <K extends keyof AssetFormValues>(key: K, value: AssetFormValues[K]) => {
    setValues((v) => ({ ...v, [key]: value }));
    if (errors[key]) setErrors((e) => ({ ...e, [key]: undefined }));
  };

  async function handleSubmit(event: SubmitEvent) {
    event.preventDefault();
    const found = validateAssetForm(values, mode);
    setErrors(found);
    setSubmitError(null);
    const firstInvalid = (Object.keys(found) as (keyof AssetFormValues)[]).find((k) => found[k]);
    if (firstInvalid) {
      document.getElementById(`${idPrefix}-${firstInvalid}`)?.focus();
      return;
    }
    setBusy(true);
    try {
      await onSubmit(values);
    } catch (error) {
      setSubmitError(error);
    } finally {
      setBusy(false);
    }
  }

  const fid = (key: keyof AssetFormValues) => `${idPrefix}-${key}`;

  return (
    <form
      noValidate
      onSubmit={handleSubmit}
      className="space-y-6"
      aria-label={mode === 'create' ? 'Add asset' : 'Edit asset'}
    >
      {submitError != null && <ErrorAlert error={submitError} />}

      <Card title="Basics">
        <div className="grid gap-5 sm:grid-cols-2">
          <TextField
            id={fid('name')}
            label="Name"
            required
            maxLength={ASSET_LIMITS.name}
            value={values.name}
            onChange={(e) => set('name', e.target.value)}
            error={errors.name}
            placeholder="e.g. MacBook Pro 14”"
            containerClassName="sm:col-span-2"
          />
          <TextField
            id={fid('category')}
            label="Category"
            required
            maxLength={ASSET_LIMITS.category}
            list={categoryListId}
            value={values.category}
            onChange={(e) => set('category', e.target.value)}
            error={errors.category}
            placeholder="e.g. Laptop"
          />
          <datalist id={categoryListId}>
            {categories.map((c) => (
              <option key={c} value={c} />
            ))}
          </datalist>
          <TextField
            id={fid('asset_tag')}
            label="Asset tag"
            required={mode === 'edit'}
            maxLength={ASSET_LIMITS.asset_tag}
            value={values.asset_tag}
            onChange={(e) => set('asset_tag', e.target.value)}
            error={errors.asset_tag}
            hint={
              mode === 'create'
                ? 'Leave blank to number it automatically (AST-0001, …).'
                : 'Must be unique in your organization.'
            }
            className="font-mono"
          />
          <SelectField
            id={fid('condition')}
            label="Condition"
            value={values.condition}
            onChange={(e) => set('condition', e.target.value as AssetCondition)}
          >
            {CONDITIONS.map((c) => (
              <option key={c} value={c}>
                {CONDITION_LABEL[c]}
              </option>
            ))}
          </SelectField>
          {mode === 'edit' && (
            <SelectField
              id={fid('status')}
              label="Status"
              value={values.status}
              disabled={assigned}
              onChange={(e) => set('status', e.target.value as AssetStatus)}
              hint={
                assigned
                  ? 'Assigned assets change status through handovers in the app.'
                  : '“Assigned” is set by handovers only.'
              }
            >
              {assigned && <option value="assigned">{STATUS_LABEL.assigned}</option>}
              {EDITABLE_STATUSES.map((s) => (
                <option key={s} value={s}>
                  {STATUS_LABEL[s]}
                </option>
              ))}
            </SelectField>
          )}
        </div>
      </Card>

      <Card title="Identification">
        <div className="grid gap-5 sm:grid-cols-3">
          <TextField
            id={fid('brand')}
            label="Brand"
            maxLength={ASSET_LIMITS.brand}
            value={values.brand}
            onChange={(e) => set('brand', e.target.value)}
            error={errors.brand}
          />
          <TextField
            id={fid('model')}
            label="Model"
            maxLength={ASSET_LIMITS.model}
            value={values.model}
            onChange={(e) => set('model', e.target.value)}
            error={errors.model}
          />
          <TextField
            id={fid('serial_number')}
            label="Serial number"
            maxLength={ASSET_LIMITS.serial_number}
            value={values.serial_number}
            onChange={(e) => set('serial_number', e.target.value)}
            error={errors.serial_number}
            className="font-mono"
          />
          <TextAreaField
            id={fid('description')}
            label="Description"
            rows={4}
            maxLength={ASSET_LIMITS.description}
            value={values.description}
            onChange={(e) => set('description', e.target.value)}
            error={errors.description}
            hint="Accessories, notes, purchase details…"
            containerClassName="sm:col-span-3"
          />
        </div>
      </Card>

      <Card title="Where it belongs">
        <div className="grid gap-5 sm:grid-cols-2">
          <SelectField
            id={fid('location_id')}
            label="Location"
            value={values.location_id}
            onChange={(e) => set('location_id', e.target.value)}
          >
            <option value="">No location</option>
            {locations.map((l) => (
              <option key={l.id} value={l.id}>
                {l.name}
              </option>
            ))}
          </SelectField>
          <SelectField
            id={fid('department_id')}
            label="Department"
            value={values.department_id}
            onChange={(e) => set('department_id', e.target.value)}
          >
            <option value="">No department</option>
            {departments.map((d) => (
              <option key={d.id} value={d.id}>
                {d.name}
              </option>
            ))}
          </SelectField>
        </div>
      </Card>

      <div className="flex justify-end gap-2">
        <Button variant="secondary" onClick={onCancel} disabled={busy}>
          Cancel
        </Button>
        <Button type="submit" loading={busy}>
          {mode === 'create' ? 'Add asset' : 'Save changes'}
        </Button>
      </div>
    </form>
  );
}
