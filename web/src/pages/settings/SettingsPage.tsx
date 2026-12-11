import { useMemo, useState, type SubmitEvent } from 'react';
import { useOrg } from '../../org/OrgContext';
import { useSubscription, useUpdateOrganization } from '../../data/organization';
import { can } from '../../lib/roles';
import {
  orgSettingsFrom,
  timezoneOptions,
  toOrganizationUpdate,
  validateOrgSettings,
  type OrgSettingsErrors,
  type OrgSettingsValues,
} from '../../lib/orgSettings';
import { Card, PageHeader } from '../../components/Card';
import { CheckboxField, SelectField, TextField } from '../../components/Field';
import { Alert, ErrorAlert } from '../../components/Alert';
import { Button } from '../../components/Button';
import { Badge } from '../../components/Badge';
import { NamedList } from './NamedList';

export default function SettingsPage() {
  const { current } = useOrg();
  const org = current.organization;
  return (
    <>
      <PageHeader title="Settings" description={`Organization settings for ${org.name}.`} />
      <div className="space-y-6">
        <OrganizationSettings key={`${org.id}:${org.updated_at}`} />
        <PlanCard />
        <div className="grid gap-6 xl:grid-cols-2">
          <NamedList
            kind="departments"
            title="Departments"
            description="Group people by team. Owners and admins manage departments."
            canEdit={can.manageDepartments(current.role)}
          />
          <NamedList
            kind="locations"
            title="Locations"
            description="Where assets are kept. Managers and above manage locations."
            canEdit={can.manageLocations(current.role)}
          />
        </div>
      </div>
    </>
  );
}

function OrganizationSettings() {
  const { current } = useOrg();
  const editable = can.editOrganization(current.role);
  const update = useUpdateOrganization(current.organization.id);
  const [values, setValues] = useState<OrgSettingsValues>(() =>
    orgSettingsFrom(current.organization),
  );
  const [errors, setErrors] = useState<OrgSettingsErrors>({});
  const [saved, setSaved] = useState(false);
  const zones = useMemo(
    () => timezoneOptions(current.organization.timezone),
    [current.organization.timezone],
  );
  const zoneSet = useMemo(() => new Set(zones), [zones]);

  const set = <K extends keyof OrgSettingsValues>(key: K, value: OrgSettingsValues[K]) => {
    setValues((v) => ({ ...v, [key]: value }));
    setSaved(false);
  };

  function submit(event: SubmitEvent) {
    event.preventDefault();
    const found = validateOrgSettings(values, zoneSet);
    setErrors(found);
    if (Object.values(found).some(Boolean)) return;
    update.mutate(toOrganizationUpdate(values), { onSuccess: () => setSaved(true) });
  }

  return (
    <Card
      title="Organization"
      description={editable ? undefined : 'Only owners and admins can change these settings.'}
    >
      <form noValidate onSubmit={submit} className="space-y-5">
        {update.isError && <ErrorAlert error={update.error} />}
        {saved && <Alert tone="success">Settings saved.</Alert>}
        <fieldset disabled={!editable || update.isPending} className="grid gap-5 sm:grid-cols-2">
          <legend className="sr-only">Organization settings</legend>
          <TextField
            label="Name"
            required
            maxLength={120}
            value={values.name}
            onChange={(e) => set('name', e.target.value)}
            error={errors.name}
            containerClassName="sm:col-span-2"
          />
          <SelectField
            label="Time zone"
            value={values.timezone}
            onChange={(e) => set('timezone', e.target.value)}
            error={errors.timezone}
            hint="Used for receipts and reports."
          >
            {zones.map((z) => (
              <option key={z} value={z}>
                {z.replace(/_/g, ' ')}
              </option>
            ))}
          </SelectField>
          <TextField
            label="Receipt prefix"
            maxLength={6}
            value={values.receipt_prefix}
            onChange={(e) => set('receipt_prefix', e.target.value.toUpperCase())}
            error={errors.receipt_prefix}
            hint={`Receipts are numbered ${values.receipt_prefix || 'HO'}-000123.`}
            className="font-mono uppercase"
          />
          <TextField
            label="Pending handovers expire after (hours)"
            type="number"
            inputMode="numeric"
            min={1}
            max={720}
            value={values.pending_expiry_hours}
            onChange={(e) => set('pending_expiry_hours', e.target.value)}
            error={errors.pending_expiry_hours}
            hint="Unanswered handovers expire after this many hours (1–720)."
          />
          <div className="space-y-4 sm:col-span-2">
            <CheckboxField
              label="Allow peer transfers"
              hint="Members can hand items they hold directly to a colleague, without a manager."
              checked={values.allow_peer_transfers}
              onChange={(e) => set('allow_peer_transfers', e.target.checked)}
            />
            <CheckboxField
              label="Require a signature"
              hint="Both people sign on the device to complete a handover."
              checked={values.require_signature}
              onChange={(e) => set('require_signature', e.target.checked)}
            />
          </div>
        </fieldset>
        {editable && (
          <div className="flex justify-end">
            <Button type="submit" loading={update.isPending}>
              Save settings
            </Button>
          </div>
        )}
      </form>
    </Card>
  );
}

const TIER_LABEL = {
  free: 'Free',
  pro: 'Pro',
  business: 'Business',
  enterprise: 'Enterprise',
} as const;

function PlanCard() {
  const { current } = useOrg();
  const subscription = useSubscription(current.organization.id);
  if (!subscription.data) return null;
  const s = subscription.data;
  const active = s.status === 'active' || s.status === 'grace_period';
  return (
    <Card title="Plan" description="Plans are managed in the Handover Android app.">
      <div className="flex flex-wrap items-center gap-3 text-sm text-ink">
        <span className="text-lg font-semibold">{active ? TIER_LABEL[s.tier] : 'Free'}</span>
        {active ? (
          <Badge tone="success">Active</Badge>
        ) : (
          <Badge tone="warning">{s.status.replace('_', ' ')} — free limits apply</Badge>
        )}
      </div>
    </Card>
  );
}
