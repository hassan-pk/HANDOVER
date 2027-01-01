import {
  availability,
  barsFor,
  boardColumns,
  bookingAtRisk,
  conflictsFor,
  dayColumns,
  daysLate,
  decisionDays,
  freeGaps,
  rangeText,
  returnRecord,
  shortDay,
  similarFreeItems,
  stackBars,
  timelineRows,
  windowText,
} from './schedule';
import type { Item, Loan } from './types';

const TODAY = '2027-01-04'; // a Monday
const ZONE = 'Europe/Berlin';

const loan = (over: Partial<Loan>): Loan => ({
  id: 'l1',
  assetId: 'cam',
  status: 'approved',
  memberId: 'lena',
  contactId: null,
  startsOn: '2027-01-07',
  dueOn: '2027-01-09',
  purpose: null,
  createdByMemberId: 'sara',
  note: null,
  outAt: null,
  backAt: null,
  conditionOut: null,
  conditionBack: null,
  handoverId: null,
  createdAt: '2027-01-01T08:00:00Z',
  ...over,
});
const item = (over: Partial<Item>): Item => ({
  id: 'cam',
  name: 'Canon EOS R6',
  tag: 'CAM-0002',
  category: 'Cameras',
  status: 'available',
  condition: 'good',
  locationName: 'Berlin',
  holderMemberId: null,
  holderContactId: null,
  heldSince: null,
  warrantyUntil: null,
  ...over,
});

describe('conflicts', () => {
  const booked = loan({});

  it('treats both ends of a range as taken', () => {
    expect(conflictsFor([booked], 'cam', '2027-01-05', '2027-01-06', TODAY)).toEqual([]);
    expect(conflictsFor([booked], 'cam', '2027-01-05', '2027-01-07', TODAY)).toEqual([booked]);
    expect(conflictsFor([booked], 'cam', '2027-01-09', '2027-01-12', TODAY)).toEqual([booked]);
    expect(conflictsFor([booked], 'cam', '2027-01-10', '2027-01-12', TODAY)).toEqual([]);
  });

  it('ignores requests, finished loans, other items and the loan being changed', () => {
    for (const status of ['asked', 'back', 'declined', 'cancelled'] as const) {
      expect(
        conflictsFor([loan({ status })], 'cam', '2027-01-07', '2027-01-07', TODAY),
      ).toHaveLength(0);
    }
    expect(conflictsFor([booked], 'other', '2027-01-07', '2027-01-07', TODAY)).toHaveLength(0);
    expect(conflictsFor([booked], 'cam', '2027-01-07', '2027-01-07', TODAY, 'l1')).toHaveLength(0);
  });

  it('lets a late loan block every later day until the item is back', () => {
    const late = loan({ status: 'out', startsOn: '2026-12-18', dueOn: '2027-01-01' });
    expect(daysLate(late, TODAY)).toBe(3);
    expect(conflictsFor([late], 'cam', '2027-06-01', '2027-06-02', TODAY)).toEqual([late]);
    // Due today is not late.
    const due = loan({ status: 'out', startsOn: '2026-12-18', dueOn: TODAY });
    expect(daysLate(due, TODAY)).toBe(0);
    expect(conflictsFor([due], 'cam', '2027-01-05', '2027-01-06', TODAY)).toEqual([]);
  });

  it('says what is in the way', () => {
    const ask = (i: Item, loans: Loan[] = []) =>
      availability(i, loans, '2027-01-11', '2027-01-12', TODAY);
    expect(ask(item({}))).toEqual({ free: true });
    expect(ask(item({ status: 'maintenance' }))).toEqual({ free: false, reason: 'maintenance' });
    expect(ask(item({ status: 'assigned', holderMemberId: 'omar' }))).toEqual({
      free: false,
      reason: 'held',
    });
    // Out on a loan that ends in time: it can be booked for afterwards.
    expect(ask(item({ status: 'assigned' }), [loan({ status: 'out' })])).toEqual({ free: true });
  });

  it('offers free items of the same category, without damaged ones', () => {
    const items = [
      item({}),
      item({ id: 'sony', name: 'Sony A7 IV' }),
      item({ id: 'broken', condition: 'damaged' }),
      item({ id: 'busy' }),
      item({ id: 'drill', category: 'Tools' }),
    ];
    const loans = [loan({}), loan({ id: 'l2', assetId: 'busy' })];
    expect(
      similarFreeItems({ items, loans, today: TODAY }, 'cam', '2027-01-08', '2027-01-08').map(
        (i) => i.id,
      ),
    ).toEqual(['sony']);
  });
});

describe('days', () => {
  it('builds columns across a year and names the month where it changes', () => {
    const days = dayColumns('2026-12-30', 14, TODAY);
    expect(days).toHaveLength(14);
    expect(days[0]).toMatchObject({ label: 'Wed', number: 30, month: 'December' });
    expect(days[2]).toMatchObject({ label: 'Fri', number: 1, month: 'January' });
    expect(days[3]?.weekend).toBe(true);
    expect(days[5]).toMatchObject({ label: 'Today', today: true, number: 4 });
  });

  it('writes ranges the way people say them', () => {
    expect(rangeText('2027-01-05', '2027-01-06')).toBe('Tue 5 to Wed 6 Jan');
    expect(rangeText('2026-12-31', '2027-01-02')).toBe('Thu 31 Dec to Sat 2 Jan');
    expect(rangeText('2027-01-08', '2027-01-08')).toBe('Fri 8 Jan');
    expect(windowText('2026-12-30', '2027-01-12')).toBe('30 December to 12 January');
    expect(shortDay('2026-12-31', TODAY)).toBe('Thu 31 Dec 2026');
    expect(shortDay('2027-09-01', TODAY)).toBe('Wed 1 Sep');
  });

  it('shows whole weeks while deciding, at most three', () => {
    expect(decisionDays('2027-01-08', '2027-01-08', TODAY).map((d) => d.number)).toEqual([
      4, 5, 6, 7, 8, 9, 10,
    ]);
    expect(decisionDays('2027-01-10', '2027-01-11', TODAY)).toHaveLength(14);
    expect(decisionDays('2027-01-04', '2027-06-01', TODAY)).toHaveLength(21);
  });
});

describe('timeline', () => {
  const from = '2026-12-30';

  it('splits a late loan into the agreed days and the late ones', () => {
    const late = loan({ status: 'out', startsOn: '2026-12-18', dueOn: '2027-01-01' });
    expect(barsFor(late, from, 14, TODAY, ZONE)).toMatchObject([
      { look: 'out', from: 0, to: 2, startsBefore: true, endsAfter: false },
      { look: 'late', from: 3, to: 5 },
    ]);
    // Once the window has moved on, only the late part is left, and then nothing.
    expect(barsFor(late, '2027-01-03', 14, TODAY, ZONE)).toMatchObject([
      { look: 'late', from: 0, to: 1 },
    ]);
    expect(barsFor(late, '2027-01-05', 14, TODAY, ZONE)).toEqual([]);
  });

  it('ends a returned loan on the day it came back and hides declined ones', () => {
    const back = loan({ status: 'back', startsOn: '2026-12-30', backAt: '2026-12-31T10:00:00Z' });
    expect(barsFor(back, from, 14, TODAY, ZONE)).toMatchObject([{ look: 'back', from: 0, to: 1 }]);
    expect(barsFor(loan({ status: 'declined' }), from, 14, TODAY, ZONE)).toEqual([]);
  });

  it('finds the free days from today on', () => {
    const bars = [
      { from: 0, to: 5 },
      { from: 8, to: 9 },
    ];
    expect(freeGaps(bars, from, 14, TODAY)).toEqual([
      { from: 6, to: 7 },
      { from: 10, to: 13 },
    ]);
    expect(freeGaps([], '2026-12-01', 14, TODAY)).toEqual([]);
    expect(freeGaps([], '2027-01-10', 3, TODAY)).toEqual([{ from: 0, to: 2 }]);
  });

  it('puts late items first, filters, and finds items without loans by search', () => {
    const items = [
      item({}),
      item({ id: 'drill', name: 'Hilti TE 30', tag: 'TL-0007' }),
      item({ id: 'ladder', name: 'Ladder', tag: 'TL-0024' }),
    ];
    const loans = [
      loan({}),
      loan({
        id: 'l2',
        assetId: 'drill',
        status: 'out',
        startsOn: '2026-12-18',
        dueOn: '2027-01-01',
      }),
    ];
    const rows = (...args: [('all' | 'week' | 'next')?, string?]) =>
      timelineRows({ items, loans, today: TODAY, timeZone: ZONE }, from, 14, ...args).map(
        (r) => r.item.id,
      );
    expect(rows()).toEqual(['drill', 'cam']);
    expect(rows('week')).toEqual(['drill']);
    expect(rows('next')).toEqual(['cam']);
    expect(rows('all', 'tl-00')).toEqual(['drill', 'ladder']);
  });

  it('stacks bars that share a day', () => {
    const bars = [
      ...barsFor(
        loan({ id: 'a', startsOn: '2027-01-05', dueOn: '2027-01-06' }),
        from,
        14,
        TODAY,
        ZONE,
      ),
      ...barsFor(
        loan({ id: 'b', startsOn: '2027-01-06', dueOn: '2027-01-07' }),
        from,
        14,
        TODAY,
        ZONE,
      ),
      ...barsFor(
        loan({ id: 'c', startsOn: '2027-01-07', dueOn: '2027-01-08' }),
        from,
        14,
        TODAY,
        ZONE,
      ),
    ];
    expect(stackBars(bars).map(({ bar, lane }) => [bar.loan.id, lane])).toEqual([
      ['a', 0],
      ['b', 1],
      ['c', 0],
    ]);
  });

  it('warns about the booking after a late loan', () => {
    const late = loan({ id: 'late', status: 'out', dueOn: '2027-01-01' });
    const next = loan({ id: 'next' });
    expect(bookingAtRisk([late, next], late, TODAY)).toBe(next);
    expect(bookingAtRisk([late, next], { ...late, dueOn: TODAY }, TODAY)).toBeUndefined();
  });
});

describe('board', () => {
  it('sorts each column by what is next and drops old returns', () => {
    const columns = boardColumns({
      today: TODAY,
      timeZone: ZONE,
      loans: [
        loan({ id: 'late', status: 'out', dueOn: '2027-01-01' }),
        loan({ id: 'due', status: 'out', dueOn: '2027-01-07' }),
        loan({ id: 'b', status: 'asked', startsOn: '2027-01-08' }),
        loan({ id: 'a', status: 'asked', startsOn: '2027-01-05' }),
        loan({ id: 'new', status: 'back', backAt: '2026-12-31T09:00:00Z' }),
        loan({ id: 'old', status: 'back', backAt: '2026-12-01T09:00:00Z' }),
        loan({ id: 'no', status: 'declined' }),
      ],
    });
    expect(columns.map((c) => [c.status, c.loans.map((l) => l.id)])).toEqual([
      ['asked', ['a', 'b']],
      ['approved', []],
      ['ready', []],
      ['out', ['late', 'due']],
      ['back', ['new']],
    ]);
  });
});

describe('borrowers', () => {
  const contacts = [
    {
      id: 'petra',
      companyId: 'ke',
      name: 'Petra Klein',
      title: null,
      email: 'p@example.com',
      phone: null,
    },
    { id: 'tim', companyId: 'ke', name: 'Tim Klein', title: null, email: null, phone: null },
  ];
  it('counts returns for the whole company', () => {
    const past = (id: string, contactId: string, backAt: string) =>
      loan({ id, memberId: null, contactId, status: 'back', dueOn: '2026-12-10', backAt });
    const loans = [
      past('1', 'petra', '2026-12-10T18:00:00Z'),
      past('2', 'tim', '2026-12-12T08:00:00Z'),
      loan({ id: '3', status: 'back', backAt: '2026-12-01T08:00:00Z' }),
    ];
    expect(
      returnRecord({ contacts, loans, timeZone: ZONE }, { memberId: null, contactId: 'petra' }),
    ).toEqual({
      onTime: 1,
      total: 2,
    });
  });

  it('counts days where the organization is, not in UTC', () => {
    const evening = loan({
      id: 'e',
      memberId: null,
      contactId: 'petra',
      status: 'back',
      startsOn: '2027-01-01',
      dueOn: '2027-01-02',
      // 17:30 on the 2nd in Los Angeles.
      backAt: '2027-01-03T01:30:00Z',
    });
    const petra = { memberId: null, contactId: 'petra' };
    const record = (timeZone: string) =>
      returnRecord({ contacts, loans: [evening], timeZone }, petra).onTime;
    expect([record('America/Los_Angeles'), record('UTC')]).toEqual([1, 0]);
    const end = (timeZone: string) => barsFor(evening, '2027-01-01', 14, TODAY, timeZone)[0]?.to;
    expect([end('America/Los_Angeles'), end('UTC')]).toEqual([1, 2]);
  });
});
