import { describe, expect, it } from 'vitest';
import { looksLikeServiceRoleKey, readSupabaseConfig } from './env';
import { describeHistoryEvent } from './format';
import { assetQrPayload, inviteLink, labelFileName } from './qr';
import { validateOrgSettings, orgSettingsFrom, toOrganizationUpdate } from './orgSettings';
import { validateEmail, validateLogin, validateName } from './validation';
import { chooseOrganization, type Membership } from '../org/OrgContext';
import type { OrganizationRow } from './database.types';

function jwt(payload: object) {
  const b64 = (o: object) => btoa(JSON.stringify(o)).replace(/=+$/, '');
  return `${b64({ alg: 'HS256' })}.${b64(payload)}.sig`;
}

describe('readSupabaseConfig', () => {
  it('accepts a URL and anon key', () => {
    expect(
      readSupabaseConfig({
        VITE_SUPABASE_URL: 'https://x.supabase.co/',
        VITE_SUPABASE_ANON_KEY: jwt({ role: 'anon' }),
      }),
    ).toMatchObject({
      ok: true,
      url: 'https://x.supabase.co',
    });
  });

  it('reports missing and invalid values', () => {
    expect(readSupabaseConfig({})).toEqual({
      ok: false,
      missing: ['VITE_SUPABASE_URL', 'VITE_SUPABASE_ANON_KEY'],
      invalid: [],
    });
    expect(
      readSupabaseConfig({ VITE_SUPABASE_URL: 'ftp://x', VITE_SUPABASE_ANON_KEY: 'k' }),
    ).toEqual({
      ok: false,
      missing: [],
      invalid: ['VITE_SUPABASE_URL'],
    });
  });

  it('refuses service-role and secret keys', () => {
    expect(looksLikeServiceRoleKey(jwt({ role: 'service_role' }))).toBe(true);
    expect(looksLikeServiceRoleKey('sb_secret_abc')).toBe(true);
    expect(looksLikeServiceRoleKey('sb_publishable_abc')).toBe(false);
    expect(
      readSupabaseConfig({
        VITE_SUPABASE_URL: 'https://x.co',
        VITE_SUPABASE_ANON_KEY: 'sb_secret_x',
      }),
    ).toMatchObject({
      ok: false,
      invalid: ['VITE_SUPABASE_ANON_KEY'],
    });
  });
});

describe('links', () => {
  it('builds the QR and invitation payloads', () => {
    expect(assetQrPayload('abc_DEF-123')).toBe('handover://a/abc_DEF-123');
    expect(inviteLink('tok', 'https://web.example/')).toBe('https://web.example/invite/tok');
    expect(inviteLink('tok')).toBe(`${window.location.origin}/invite/tok`);
    expect(labelFileName('AST/0001 x')).toBe('label-AST-0001-x.png');
    expect(labelFileName('///')).toBe('label-asset.png');
  });
});

describe('describeHistoryEvent', () => {
  it('describes known events', () => {
    expect(describeHistoryEvent('status_changed', { from: 'available', to: 'maintenance' })).toBe(
      'Status changed from Available to Maintenance',
    );
    expect(
      describeHistoryEvent('updated', {
        changes: { serial_number: { old: null, new: 'X' }, location_id: {} },
      }),
    ).toBe('Updated serial number, location');
    expect(describeHistoryEvent('handover_completed', {})).toBe('Handover completed');
  });
});

const org = (id: string, name: string) => ({ id, name }) as OrganizationRow;

describe('chooseOrganization', () => {
  const list: Membership[] = [
    { memberId: 'm1', role: 'owner', organization: org('a', 'Acme') },
    { memberId: 'm2', role: 'member', organization: org('b', 'Beta') },
  ];
  it('prefers the remembered organization, else the first', () => {
    expect(chooseOrganization(list, 'b')?.memberId).toBe('m2');
    expect(chooseOrganization(list, 'gone')?.memberId).toBe('m1');
    expect(chooseOrganization([], 'b')).toBeNull();
  });
});

describe('form validation', () => {
  it('validates login', () => {
    expect(validateLogin('', '')).toEqual({
      email: 'Enter your email address.',
      password: 'Enter your password.',
    });
    expect(validateEmail('nope')).toMatch(/valid email/);
    expect(validateLogin('a@b.co', 'x')).toEqual({});
  });

  it('validates department and location names', () => {
    const items = [{ id: '1', name: 'Sales' }];
    expect(validateName(' ', items)).toBe('Enter a name.');
    expect(validateName('sales', items)).toBe('That name is already used.');
    expect(validateName('sales', items, '1')).toBeUndefined();
    expect(validateName('x'.repeat(81), items)).toMatch(/80/);
  });

  it('validates organization settings like the CHECK constraints', () => {
    const base = orgSettingsFrom({
      name: 'Acme',
      timezone: 'UTC',
      receipt_prefix: 'HO',
      allow_peer_transfers: false,
      require_signature: true,
      pending_expiry_hours: 72,
    } as OrganizationRow);
    expect(validateOrgSettings(base, new Set(['UTC']))).toEqual({});
    const bad = validateOrgSettings(
      {
        ...base,
        name: '',
        receipt_prefix: 'ho-1',
        pending_expiry_hours: '721',
        timezone: 'Mars/Base',
      },
      new Set(['UTC']),
    );
    expect(Object.keys(bad).sort()).toEqual([
      'name',
      'pending_expiry_hours',
      'receipt_prefix',
      'timezone',
    ]);
    expect(
      validateOrgSettings({ ...base, pending_expiry_hours: '1.5' }).pending_expiry_hours,
    ).toBeDefined();
    expect(toOrganizationUpdate(base)).toEqual({
      name: 'Acme',
      timezone: 'UTC',
      receipt_prefix: 'HO',
      allow_peer_transfers: false,
      require_signature: true,
      pending_expiry_hours: 72,
    });
  });
});
