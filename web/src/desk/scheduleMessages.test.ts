import {
  guestLink,
  localTime,
  loanMessage,
  mailtoHref,
  meetingIcs,
  money,
  parseMoney,
  zonedTime,
} from './scheduleMessages';
import type { DeskData, Loan } from './types';

describe('mailtoHref', () => {
  it('encodes spaces, line breaks and umlauts, and cannot be given extra headers', () => {
    expect(mailtoHref({ to: 'a@example.com', subject: 'Zurück & more', body: 'Hi\nyou' })).toBe(
      'mailto:a@example.com?subject=Zur%C3%BCck%20%26%20more&body=Hi%0D%0Ayou',
    );
    expect(
      mailtoHref({ to: 'a@example.com?bcc=x@example.com', subject: 's', body: 'b' }),
    ).toContain('a@example.com%3Fbcc%3Dx@example.com?subject=s');
  });
});

describe('loanMessage', () => {
  const loan = {
    id: 'l',
    assetId: 'drill',
    status: 'out',
    memberId: null,
    contactId: 'petra',
    startsOn: '2026-12-18',
    dueOn: '2027-01-01',
  } as Loan;
  const data = {
    today: '2027-01-04',
    me: { name: 'Sara Haddad' },
    organizationName: 'Nordbau GmbH',
    staff: [],
    companies: [],
    contacts: [{ id: 'petra', companyId: null, name: 'Petra Klein', email: 'petra@example.com' }],
    items: [{ id: 'drill', name: 'Hilti TE 30', tag: 'TL-0007' }],
    loans: [
      loan,
      { ...loan, id: 'n', status: 'approved', startsOn: '2027-01-07', dueOn: '2027-01-08' },
    ],
  } as unknown as DeskData;

  it('asks for a late item and mentions the next booking without naming anyone', () => {
    const message = loanMessage(data, loan);
    expect(message.to).toBe('petra@example.com');
    expect(message.body).toContain('due back on Friday, 1 January');
    expect(message.body).toContain('We need it again on Thursday, 7 January.');
    expect(message.body).toMatch(/^Hello Petra,/);
  });

  it('reminds kindly when it is due today', () => {
    expect(loanMessage(data, { ...loan, dueOn: '2027-01-04' }).body).toContain('is due back today');
  });
});

describe('time zones', () => {
  it('round-trips a local time in winter and summer', () => {
    expect(zonedTime('2027-01-08', '10:00', 'Europe/Berlin')).toBe('2027-01-08T09:00:00.000Z');
    expect(zonedTime('2027-07-08', '10:00', 'Europe/Berlin')).toBe('2027-07-08T08:00:00.000Z');
    expect(zonedTime('2027-01-08', '00:30', 'Asia/Kolkata')).toBe('2027-01-07T19:00:00.000Z');
    expect(localTime('2027-01-07T19:00:00Z', 'Asia/Kolkata')).toEqual({
      day: '2027-01-08',
      time: '00:30',
    });
  });
});

describe('meetingIcs', () => {
  const ics = meetingIcs({
    uid: 'j1',
    startsAt: '2027-01-08T09:00:00Z',
    minutes: 30,
    title: 'Return items, Jonas',
    description: `Bring:\nThinkPad; charger\n${'Schlüssel '.repeat(20)}`,
    place: 'Berlin',
    now: '2027-01-04T08:00:00Z',
  });
  it('uses UTC times, escapes text and folds long lines at 75 bytes', () => {
    expect(ics).toContain('DTSTART:20270108T090000Z\r\n');
    expect(ics).toContain('DTEND:20270108T093000Z\r\n');
    expect(ics).toContain('SUMMARY:Return items\\, Jonas');
    expect(ics).toContain('Bring:\\nThinkPad\\; charger');
    for (const line of ics.split('\r\n')) {
      expect(new TextEncoder().encode(line).length).toBeLessThanOrEqual(75);
    }
  });
});

it('builds a signing link', () => {
  expect(guestLink('abc_-1', 'https://desk.example.com/')).toBe(
    'https://desk.example.com/s/abc_-1',
  );
});

describe('money', () => {
  it('writes whole amounts without cents', () => {
    expect(money(64000, 'EUR')).toBe('€640');
    expect(money(1250, 'EUR')).toBe('€12.50');
    expect(money(100, 'not a code')).toBe('1.00 not a code');
  });
  it('reads both ways of writing decimals', () => {
    expect(['640', '1,120', '1.120', '12,50', '12.5', '1.120,50', '€ 0'].map(parseMoney)).toEqual([
      64000, 112000, 112000, 1250, 1250, 112050, 0,
    ]);
    expect(['', 'abc', '-5', '99999999999'].map(parseMoney)).toEqual([null, null, null, null]);
  });
});
