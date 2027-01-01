import { describe, expect, it, vi } from 'vitest';
import { createDemoGuestApi, createGuestApi, encodeDemoToken, guestToken } from './guestApi';
import type { GuestView } from './types';

const TOKEN = 'AbC_dEf-0123456789xyz';
const config = { ok: true, url: 'https://x.supabase.co', anonKey: 'anon' } as const;

const answer = (status: number, body: unknown) =>
  vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify(body), { status }));

const raw = {
  kind: 'out',
  organization_name: 'Nordbau GmbH',
  item_name: 'Hilti TE 30',
  item_tag: null,
  category: 'Tools',
  condition: 'good',
  lender_name: 'Daniel Meyer',
  borrower_name: 'Petra Klein',
  due_on: '2027-01-08',
  signed_at: null,
};

describe('guestToken', () => {
  it('reads the token and forgives what mail programs add', () => {
    expect(guestToken(`/s/${TOKEN}`)).toBe(TOKEN);
    expect(guestToken(`/s/${TOKEN}/`)).toBe(TOKEN);
    expect(guestToken(`/s/${TOKEN}.`)).toBe(TOKEN);
    expect(guestToken('/s/short')).toBeNull();
    expect(guestToken(`/s/${TOKEN}/x`)).toBeNull();
    expect(guestToken('/s/<script>alert(1)</script>')).toBeNull();
  });
});

describe('guest requests', () => {
  it('asks as anon and reads the view', async () => {
    const fetched = answer(200, raw);
    const view = await createGuestApi(config).view(TOKEN);
    expect(view).toMatchObject({ itemName: 'Hilti TE 30', dueOn: '2027-01-08', signedAt: null });
    const [url, init] = fetched.mock.calls[0]!;
    expect(url).toBe('https://x.supabase.co/rest/v1/rpc/loan_link_view');
    expect(init?.body).toBe(JSON.stringify({ p_token: TOKEN }));
  });

  it('understands errors the function returns with status 400', async () => {
    answer(400, { code: 'P0001', message: 'LINK_EXPIRED', details: 'x', hint: null });
    await expect(createGuestApi(config).view(TOKEN)).rejects.toMatchObject({
      friendly: { code: 'LINK_EXPIRED' },
    });
  });

  it('treats a lost connection and a page that is not JSON as different problems', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new DOMException('slow', 'TimeoutError'));
    await expect(createGuestApi(config).view(TOKEN)).rejects.toMatchObject({
      friendly: { code: 'NETWORK' },
    });
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response('<html>', { status: 502 }));
    await expect(createGuestApi(config).view(TOKEN)).rejects.toMatchObject({
      friendly: { code: undefined },
    });
  });
});

describe('demo links', () => {
  it('carry their own data, also beyond ASCII', async () => {
    const view: GuestView = {
      kind: 'back',
      organizationName: 'Müller & Söhne',
      itemName: 'Schlüssel 🔑',
      itemTag: 'KEY-0008',
      category: 'Key',
      condition: 'new',
      lenderName: 'Sara Haddad',
      borrowerName: 'Zoë',
      dueOn: '2027-01-08',
      signedAt: null,
    };
    const token = encodeDemoToken(view);
    expect(guestToken(`/s/${token}`)).toBe(token);
    await expect(createDemoGuestApi().view(token)).resolves.toEqual(view);
  });
});
