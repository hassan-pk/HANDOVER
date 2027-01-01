import { readFileSync } from 'node:fs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { friendly } from '../lib/errors';
import { BadResponse } from '../lib/decode';
import { deskData, hqData } from './decoders';
import { demoHqData, supabaseHqApi } from './hqApi';
import { supabaseApi } from './supabaseApi';

const rpc = vi.fn();
vi.mock('../lib/supabase', () => ({ getSupabase: () => ({ rpc }) }));

/** Written by the database tests from a real `desk_data` answer. */
function contract(): Record<string, unknown> {
  // Vitest runs in web/.
  const file = readFileSync('../supabase/tests/fixtures/desk_contract.json', 'utf8');
  return JSON.parse(file) as Record<string, unknown>;
}

beforeEach(() => rpc.mockReset());

describe('desk_data', () => {
  it('reads the answer the database really gives', async () => {
    const raw = contract();
    rpc.mockResolvedValue({ data: raw, error: null });
    const data = await supabaseApi.load('org');
    expect(rpc).toHaveBeenCalledWith('desk_data', { p_organization_id: 'org' });
    expect(data.organizationName).toBe(raw.organization_name);
    const loan = data.loans.find((l) => l.status === 'out');
    expect(loan?.contactId).toEqual(expect.any(String));
    expect(data.items.find((i) => i.id === loan?.assetId)?.holderContactId).toBe(loan?.contactId);
    expect(data.journeys.flatMap((j) => j.kit).length).toBeGreaterThan(0);
    expect(data.formerStaff?.length).toBeGreaterThan(0);
  });

  it('understands every key the database sends', () => {
    const raw = contract();
    const back = JSON.stringify(deskData(raw, ''));
    // Nothing is dropped: both sides have the same number of values.
    const values = (v: unknown): number =>
      typeof v === 'object' && v !== null
        ? Object.values(v).reduce<number>((n, x) => n + values(x), 0)
        : 1;
    expect(values(JSON.parse(back))).toBe(values(raw));
  });

  it('accepts items without a QR token, as members get them', () => {
    const raw = contract();
    raw.items = (raw.items as Record<string, unknown>[]).map((item) =>
      Object.fromEntries(Object.entries(item).filter(([key]) => key !== 'qr_token')),
    );
    expect(deskData(raw, '').items[0]).not.toHaveProperty('qrToken');
  });

  it('names the place of a wrong value, without the value', () => {
    const raw = contract();
    (raw.loans as Record<string, unknown>[])[0]!.status = 'Petra’s secret';
    try {
      deskData(raw, '');
      expect.unreachable();
    } catch (error) {
      expect(error).toBeInstanceOf(BadResponse);
      expect((error as BadResponse).where).toMatch(/^loans\[0\]\.status: expected asked \|/);
      expect((error as BadResponse).where).not.toContain('secret');
      expect(friendly(error).code).toBe('BAD_RESPONSE');
    }
    delete raw.companies;
    expect(() => deskData(raw, '')).toThrow(BadResponse);
  });

  it('never takes a signature that would load a picture from elsewhere', () => {
    const raw = contract();
    (raw.signatures as Record<string, unknown>[])[0]!.signature = 'https://tracker.example/x.png';
    expect(() => deskData(raw, '')).toThrow(BadResponse);
  });
});

describe('writes', () => {
  it('sends snake_case and leaves out what should stay as it is', async () => {
    rpc.mockResolvedValue({ data: 'new-id', error: null });
    await expect(
      supabaseApi.askForLoan('org', {
        assetId: 'a',
        memberId: null,
        contactId: 'c',
        startsOn: '2027-01-05',
        dueOn: '2027-01-06',
        book: true,
      }),
    ).resolves.toBe('new-id');
    expect(rpc).toHaveBeenLastCalledWith('ask_for_loan', {
      p: {
        organization_id: 'org',
        asset_id: 'a',
        member_id: null,
        contact_id: 'c',
        starts_on: '2027-01-05',
        due_on: '2027-01-06',
        book: true,
      },
    });
    await supabaseApi.decideCase('case', { decision: 'repair', costCents: 100, currency: 'CHF' });
    expect(rpc).toHaveBeenLastCalledWith('decide_case', {
      p_case_id: 'case',
      p: { decision: 'repair', cost_cents: 100, currency: 'CHF' },
    });
    await supabaseApi.moveLoan('loan', 'approved');
    expect(rpc).toHaveBeenLastCalledWith('move_loan', {
      p_loan_id: 'loan',
      p_to: 'approved',
      p: {},
    });
  });

  it('turns a refused booking into a friendly text', async () => {
    rpc.mockResolvedValue({
      data: null,
      error: { code: 'P0001', message: 'LOAN_CONFLICT', details: 'Taken until Wednesday.' },
    });
    await expect(supabaseApi.extendLoan('loan', '2027-01-09')).rejects.toMatchObject({
      friendly: {
        title: 'This item is already taken for some of these days.',
        description: 'Taken until Wednesday.',
        code: 'LOAN_CONFLICT',
      },
    });
  });
});

describe('hq', () => {
  it('reads hq_data, including handovers30d', () => {
    const snake = (v: unknown): unknown =>
      Array.isArray(v)
        ? v.map(snake)
        : typeof v === 'object' && v !== null
          ? Object.fromEntries(
              Object.entries(v).map(([k, x]) => [
                k.replace(/[A-Z]/g, (c) => `_${c.toLowerCase()}`),
                snake(x),
              ]),
            )
          : v;
    const demo = demoHqData();
    const raw = snake(demo) as { accounts: object[] };
    expect(raw.accounts[0]).toHaveProperty('handovers30d');
    expect(hqData(raw, '')).toEqual(demo);
  });

  it('is not an admin unless the server says true', async () => {
    rpc.mockResolvedValue({ data: false, error: null });
    await expect(supabaseHqApi.isAdmin()).resolves.toBe(false);
    rpc.mockResolvedValue({ data: 'yes', error: null });
    await expect(supabaseHqApi.isAdmin()).rejects.toThrow(BadResponse);
  });
});
