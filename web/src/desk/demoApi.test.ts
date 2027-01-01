import { describe, expect, it } from 'vitest';
import { AppError } from '../lib/errors';
import { createDemoApi } from './demoApi';
import { demoData } from './demoData';

const ORG = 'demo';
const code = (work: Promise<unknown>) =>
  work.then(
    () => 'worked',
    (e: unknown) => (e instanceof AppError ? e.friendly.code : String(e)),
  );

function setup(scenario?: Parameters<typeof demoData>[0]) {
  const api = createDemoApi(demoData(scenario));
  const load = () => api.load(ORG);
  const loan = async (tag: string, status: string) =>
    (await load()).loans.find((l) => l.assetId === `item-${tag}` && l.status === status)?.id ?? '';
  const item = async (tag: string) => (await load()).items.find((i) => i.id === `item-${tag}`);
  return { api, load, loan, item };
}

describe('the sample company', () => {
  it('hands out copies, so a page cannot change the data by accident', async () => {
    const { load } = setup();
    (await load()).items.length = 0;
    expect((await load()).items).toHaveLength(48);
  });

  it('gives each item its own label secret', async () => {
    const tokens = (await setup().load()).items.map((i) => i.qrToken);
    expect(new Set(tokens).size).toBe(48);
  });

  it('refuses a booking that overlaps another', async () => {
    const { api } = setup();
    const ask = { memberId: 'daniel', contactId: null, assetId: 'item-cam-0002' };
    const days = { startsOn: '2027-01-08', dueOn: '2027-01-09' };
    expect(await code(api.askForLoan(ORG, { ...ask, ...days, book: true }))).toBe('LOAN_CONFLICT');
    // Asking is always possible; the answer comes later.
    expect(await code(api.askForLoan(ORG, { ...ask, ...days }))).toBe('worked');
  });

  it('moves a request along its line and not across it', async () => {
    const { api, loan } = setup();
    const id = await loan('cam-0002', 'asked');
    expect(await code(api.moveLoan(id, 'ready'))).toBe('LOAN_STATE');
    expect(await code(api.moveLoan(id, 'approved'))).toBe('worked');
    expect(await code(api.moveLoan(id, 'asked'))).toBe('worked');
  });

  it('leaves the handing over to the app and the guest', async () => {
    const { api, loan } = setup();
    const staff = await loan('tl-0011', 'out');
    expect(await code(api.moveLoan(staff, 'back', { condition: 'good' }))).toBe(
      'LOAN_NEEDS_HANDOVER',
    );
    const guest = await loan('tl-0024', 'ready');
    expect(await code(api.moveLoan(guest, 'out'))).toBe('LOAN_STATE');
    expect((await api.createGuestLink(guest, 'out')).token.length).toBeGreaterThan(16);
    expect(await code(api.createGuestLink(guest, 'back'))).toBe('LOAN_STATE');
  });

  it('puts a broken return aside for a repair', async () => {
    const { api, loan, item } = setup();
    await api.moveLoan(await loan('tl-0007', 'out'), 'back', { condition: 'damaged' });
    expect(await item('tl-0007')).toMatchObject({
      status: 'maintenance',
      holderContactId: null,
      condition: 'damaged',
    });
    await api.moveLoan(await loan('tl-0018', 'out'), 'back', { condition: 'good' });
    expect((await item('tl-0018'))?.status).toBe('available');
  });

  it('extends a late loan only up to the next booking', async () => {
    const { api, loan } = setup();
    const id = await loan('tl-0007', 'out');
    expect(await code(api.extendLoan(id, '2027-01-07'))).toBe('LOAN_CONFLICT');
    expect(await code(api.extendLoan(id, '2027-01-06'))).toBe('worked');
  });

  it('ends custody without the holder, for the record', async () => {
    const { api, load, item } = setup();
    const details = { reason: 'lost', note: 'Lost on site.', condition: null } as const;
    expect(await code(api.finishJourney('journey-jonas'))).toBe('MEMBER_HOLDS_ASSETS');
    await api.takeBack('item-key-0008', details);
    expect((await item('key-0008'))?.status).toBe('lost');
    expect((await load()).takeBacks[0]).toMatchObject({ memberId: 'jonas', note: 'Lost on site.' });
  });

  it('erases a person but not that something was lent', async () => {
    const { api, load, loan } = setup();
    expect(await code(api.eraseContact('petra'))).toBe('CONTACT_HOLDS_ITEMS');
    await api.moveLoan(await loan('tl-0007', 'out'), 'back', { condition: 'good' });
    await api.eraseContact('petra');
    const data = await load();
    expect(JSON.stringify([data.contacts, data.signatures])).not.toContain('Petra');
    expect(data.loans.filter((l) => l.contactId === 'petra')).not.toHaveLength(0);
  });

  it('keeps the currency of a decision', async () => {
    const { api, load } = setup();
    await api.decideCase('case-sleeve', { decision: 'replace', costCents: 3900, currency: 'CHF' });
    expect((await load()).cases.find((c) => c.id === 'case-sleeve')).toMatchObject({
      status: 'decided',
      currency: 'CHF',
      costCents: 3900,
    });
  });

  it('lets a member ask for themselves and withdraw, and nothing else', async () => {
    const { api, loan } = setup('member');
    expect(await code(api.saveCompany(ORG, { name: 'X', kind: 'client' }))).toBe('NOT_AUTHORIZED');
    const days = { assetId: 'item-cam-0005', startsOn: '2027-01-08', dueOn: '2027-01-08' };
    const ask = (memberId: string, book = false) =>
      code(api.askForLoan(ORG, { memberId, contactId: null, ...days, book }));
    expect(await ask('daniel')).toBe('NOT_AUTHORIZED');
    expect(await ask('omar', true)).toBe('NOT_AUTHORIZED');
    expect(await ask('omar')).toBe('worked');
    expect(await code(api.moveLoan(await loan('cam-0002', 'asked'), 'cancelled'))).toBe('worked');
  });
});
