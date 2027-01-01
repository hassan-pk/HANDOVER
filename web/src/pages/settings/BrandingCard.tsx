import { useId, useRef, useState } from 'react';
import { useOrg } from '../../org/OrgContext';
import {
  useBillingStatus,
  useBranding,
  useLogoUrl,
  useRemoveLogo,
  useSetBrandColor,
  useUploadLogo,
} from '../../data/branding';
import { useTeamOverview } from '../../data/team';
import { useDashboardSummary } from '../../data/handovers';
import { can } from '../../lib/roles';
import { formatDate } from '../../lib/format';
import {
  ACCEPTED_IMAGE_TYPES,
  contrastWithWhite,
  parseBrandColor,
  validateLogoFile,
} from '../../lib/uploads';
import type { PlanTier } from '../../lib/database.types';
import { Card } from '../../components/Card';
import { Alert, ErrorAlert } from '../../components/Alert';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { PlanHelp } from '../account/PlanHelp';
import { LoadingBlock } from '../../components/Loading';

const TIER_LABEL: Record<PlanTier, string> = {
  free: 'Free',
  pro: 'Pro',
  business: 'Business',
  enterprise: 'Enterprise',
};

export function BrandingCard() {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const editable = can.editBranding(current.role);
  const branding = useBranding(orgId);
  const billing = useBillingStatus(orgId);
  const upload = useUploadLogo(orgId);
  const remove = useRemoveLogo(orgId);
  const setColor = useSetBrandColor(orgId);
  const logoPath = branding.data?.logo_path ?? null;
  const logo = useLogoUrl(orgId, logoPath, branding.dataUpdatedAt);
  const fileRef = useRef<HTMLInputElement>(null);
  const [fileError, setFileError] = useState<string | undefined>();
  const [color, setColorDraft] = useState<string | null>(null);
  const [colorError, setColorError] = useState<string | undefined>();
  const [saved, setSaved] = useState<string | null>(null);
  const colorId = useId();

  if (branding.isPending || billing.isPending) {
    return (
      <Card title="Branding">
        <LoadingBlock label="Loading branding" padding="py-6" />
      </Card>
    );
  }
  if (branding.isError) {
    return (
      <Card title="Branding">
        <ErrorAlert error={branding.error} />
      </Card>
    );
  }

  const b = branding.data;
  const paid = billing.data ? billing.data.effective_tier !== 'free' : b.tier !== 'free';
  const stored = b.brand_color ?? '';
  const draft = color ?? stored;
  const parsed = parseBrandColor(draft);
  const preview = parsed.ok && parsed.value ? parsed.value : '#3977D5';
  const mutationError = upload.error ?? remove.error ?? setColor.error;
  const canChange = editable && paid;

  return (
    <Card
      title="Branding"
      description="Your logo and brand colour appear on PDF receipts. A Pro plan feature."
    >
      <div className="space-y-5">
        {!paid && (
          <Alert tone="info" title="Custom branding needs the Pro plan">
            Receipts use Handover’s styling on the Free plan.
            {(b.logo_path || b.brand_color) &&
              ' Your saved logo and colour are kept and come back if you upgrade.'}{' '}
            <PlanHelp />
          </Alert>
        )}
        {!editable && (
          <p className="text-[15px] text-ink-muted">Only owners and admins can change branding.</p>
        )}
        {mutationError && <ErrorAlert error={mutationError} />}
        {saved && <Alert tone="success">{saved}</Alert>}

        <section aria-labelledby={`${colorId}-logo`} className="flex flex-wrap items-start gap-5">
          <div className="flex size-24 items-center justify-center overflow-hidden rounded-lg border border-outline-variant bg-white">
            {logo.data ? (
              <img
                src={logo.data}
                alt="Organization logo"
                className="max-h-full max-w-full object-contain"
              />
            ) : (
              <span className="px-2 text-center text-sm text-ink-muted">
                {logoPath ? 'Loading…' : 'No logo'}
              </span>
            )}
          </div>
          <div className="min-w-0 flex-1 space-y-2">
            <h3 id={`${colorId}-logo`} className="text-[15px] font-semibold text-ink">
              Logo
            </h3>
            <p className="text-sm text-ink-muted">
              PNG, JPEG or WebP, at most 1 MB. Square or wide logos work best.
            </p>
            {fileError && (
              <p className="text-sm font-medium text-error-700" role="alert">
                {fileError}
              </p>
            )}
            <div className="flex flex-wrap gap-2">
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
                  const found = validateLogoFile(file);
                  setFileError(found);
                  setSaved(null);
                  if (found) return;
                  upload.mutate(
                    { file, previousPath: logoPath },
                    { onSuccess: () => setSaved('Logo saved.') },
                  );
                }}
              />
              {editable && (
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={!canChange}
                  loading={upload.isPending}
                  onClick={() => fileRef.current?.click()}
                >
                  {logoPath ? 'Replace logo' : 'Upload logo'}
                </Button>
              )}
              {logoPath && editable && (
                <Button
                  variant="ghost"
                  size="sm"
                  loading={remove.isPending}
                  onClick={() => {
                    setSaved(null);
                    remove.mutate(logoPath, { onSuccess: () => setSaved('Logo removed.') });
                  }}
                >
                  Remove
                </Button>
              )}
            </div>
          </div>
        </section>

        <section className="space-y-2 border-t border-outline-variant pt-5">
          <label htmlFor={colorId} className="block text-[15px] font-semibold text-ink">
            Brand colour
          </label>
          <div className="flex flex-wrap items-center gap-3">
            <input
              type="color"
              aria-label="Pick a brand colour"
              value={preview.toLowerCase()}
              disabled={!canChange}
              onChange={(e) => {
                setColorDraft(e.target.value.toUpperCase());
                setColorError(undefined);
              }}
              className="h-12 w-14 cursor-pointer rounded-lg border border-outline bg-surface p-1 disabled:cursor-not-allowed"
            />
            <input
              id={colorId}
              value={draft}
              placeholder="#1A73E8"
              maxLength={7}
              disabled={!canChange}
              aria-invalid={colorError ? true : undefined}
              aria-describedby={`${colorId}-hint`}
              onChange={(e) => {
                setColorDraft(e.target.value);
                setColorError(undefined);
              }}
              className="h-12 w-36 rounded-lg border border-outline bg-white px-4 uppercase text-ink focus:border-brand-600 focus:ring-2 focus:ring-brand-600/40 focus:outline-none disabled:bg-surface-variant"
            />
            <Button
              size="sm"
              disabled={!canChange || draft === stored}
              loading={setColor.isPending}
              onClick={() => {
                const result = parseBrandColor(draft);
                if (!result.ok) {
                  setColorError(result.error);
                  return;
                }
                setSaved(null);
                setColor.mutate(result.value, {
                  onSuccess: () => {
                    setColorDraft(null);
                    setSaved(result.value ? 'Brand colour saved.' : 'Brand colour cleared.');
                  },
                });
              }}
            >
              Save colour
            </Button>
            {stored && editable && (
              <Button
                size="sm"
                variant="ghost"
                loading={setColor.isPending && setColor.variables === null}
                onClick={() => {
                  setSaved(null);
                  setColor.mutate(null, {
                    onSuccess: () => {
                      setColorDraft(null);
                      setSaved('Brand colour cleared.');
                    },
                  });
                }}
              >
                Use default
              </Button>
            )}
          </div>
          <p
            id={`${colorId}-hint`}
            className={`text-sm ${colorError ? 'font-medium text-error-700' : 'text-ink-muted'}`}
          >
            {colorError ??
              (parsed.ok && parsed.value && contrastWithWhite(parsed.value) < 3
                ? 'This colour is light: headings on receipts may be hard to read.'
                : 'Used for headings and the receipt number on receipts. Hex, like #1A73E8.')}
          </p>
          <div className="flex items-center gap-2 text-[15px] text-ink" aria-hidden="true">
            <span className="h-4 w-1 rounded" style={{ background: preview }} />
            <span className="font-semibold" style={{ color: preview }}>
              Handover Receipt
            </span>
            <span className="text-sm" style={{ color: preview }}>
              {current.organization.receipt_prefix}-{new Date().getFullYear()}-000042
            </span>
          </div>
        </section>
      </div>
    </Card>
  );
}

export function PlanCard() {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const billing = useBillingStatus(orgId);
  const team = useTeamOverview(orgId);
  const summary = useDashboardSummary(orgId);
  if (billing.isError) {
    return (
      <Card title="Plan">
        <ErrorAlert error={billing.error} />
      </Card>
    );
  }
  const s = billing.data;
  if (!s) return null;
  const lapsed = s.tier !== s.effective_tier;
  return (
    <Card title="Plan and usage" description="Plans are managed in the Handover Android app.">
      <div className="flex flex-wrap items-center gap-3 text-[15px] text-ink">
        <span className="text-lg font-semibold">{TIER_LABEL[s.effective_tier]}</span>
        {lapsed ? (
          <Badge tone="warning">
            {TIER_LABEL[s.tier]} {s.status.replace('_', ' ')} — free limits apply
          </Badge>
        ) : s.status === 'grace_period' ? (
          <Badge tone="warning">Payment issue — grace period</Badge>
        ) : (
          <Badge tone="success">Active</Badge>
        )}
        {s.current_period_end && s.effective_tier !== 'free' && (
          <span className="text-ink-muted">Renews or ends {formatDate(s.current_period_end)}</span>
        )}
      </div>
      <dl className="mt-5 grid gap-5 sm:grid-cols-2">
        <Usage
          label="Active members"
          used={team.data?.plan.members_active}
          limit={s.members_limit}
        />
        <Usage label="Active items" used={summary.data?.total_assets} limit={s.assets_limit} />
      </dl>
    </Card>
  );
}

function Usage({
  label,
  used,
  limit,
}: {
  label: string;
  used: number | undefined;
  limit: number | null;
}) {
  const share = used !== undefined && limit ? Math.min(100, Math.round((used / limit) * 100)) : 0;
  return (
    <div>
      <dt className="text-[15px] text-ink-muted">{label}</dt>
      <dd className="mt-1 text-[15px] text-ink">
        <span className="text-xl font-semibold tabular-nums">{used ?? '…'}</span>{' '}
        {limit === null ? 'of unlimited' : `of ${limit}`}
      </dd>
      {limit !== null && used !== undefined && (
        <dd>
          <div
            className="mt-2 h-2 overflow-hidden rounded-full bg-surface-variant"
            role="meter"
            aria-label={`${label} used`}
            aria-valuemin={0}
            aria-valuemax={limit}
            aria-valuenow={used}
          >
            <div
              className={`h-full rounded-full ${share >= 90 ? 'bg-warning-700' : 'bg-brand-700'}`}
              style={{ width: `${share}%` }}
            />
          </div>
        </dd>
      )}
    </div>
  );
}
