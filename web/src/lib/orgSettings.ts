import type { OrganizationRow, OrganizationUpdate } from './database.types';

export type OrgSettingsValues = {
  name: string;
  timezone: string;
  receipt_prefix: string;
  allow_peer_transfers: boolean;
  require_signature: boolean;
  pending_expiry_hours: string;
};

export type OrgSettingsErrors = Partial<Record<keyof OrgSettingsValues, string>>;

export function orgSettingsFrom(org: OrganizationRow): OrgSettingsValues {
  return {
    name: org.name,
    timezone: org.timezone,
    receipt_prefix: org.receipt_prefix,
    allow_peer_transfers: org.allow_peer_transfers,
    require_signature: org.require_signature,
    pending_expiry_hours: String(org.pending_expiry_hours),
  };
}

/** Mirrors the CHECK constraints on public.organizations. */
export function validateOrgSettings(
  v: OrgSettingsValues,
  knownTimezones?: ReadonlySet<string>,
): OrgSettingsErrors {
  const errors: OrgSettingsErrors = {};
  const name = v.name.trim();
  if (!name) errors.name = 'Enter the organization’s name.';
  else if (name.length > 120) errors.name = 'Use at most 120 characters.';

  if (!v.timezone) errors.timezone = 'Choose a time zone.';
  else if (knownTimezones && !knownTimezones.has(v.timezone))
    errors.timezone = 'Choose a time zone from the list.';

  if (!/^[A-Z0-9]{1,6}$/.test(v.receipt_prefix)) {
    errors.receipt_prefix = 'Use 1–6 capital letters or digits, e.g. HO.';
  }

  const hours = Number(v.pending_expiry_hours);
  if (
    !/^\d+$/.test(v.pending_expiry_hours.trim()) ||
    !Number.isInteger(hours) ||
    hours < 1 ||
    hours > 720
  ) {
    errors.pending_expiry_hours = 'Enter a whole number of hours from 1 to 720 (30 days).';
  }
  return errors;
}

/** Exactly the columns `authenticated` may update on organizations. */
export function toOrganizationUpdate(v: OrgSettingsValues): OrganizationUpdate {
  return {
    name: v.name.trim(),
    timezone: v.timezone,
    receipt_prefix: v.receipt_prefix,
    allow_peer_transfers: v.allow_peer_transfers,
    require_signature: v.require_signature,
    pending_expiry_hours: Number(v.pending_expiry_hours),
  };
}

export function timezoneOptions(current: string): string[] {
  let zones: string[];
  try {
    zones = Intl.supportedValuesOf('timeZone');
  } catch {
    zones = [];
  }
  const set = new Set(['UTC', ...zones]);
  if (current) set.add(current);
  return [...set].sort((a, b) => (a === 'UTC' ? -1 : b === 'UTC' ? 1 : a.localeCompare(b)));
}
