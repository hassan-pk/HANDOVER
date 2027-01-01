/**
 * Messages and calendar files. The Desk never sends anything itself: it opens the user's own mail
 * program with a finished text, or hands over an .ics file for their calendar.
 */
import type { DeskData, Item, Loan } from './types';
import { firstName, partyOf } from './people';
import { bookingAtRisk, isLate, longDay } from './schedule';

export interface Message {
  to: string | null;
  subject: string;
  body: string;
}

/** `encodeURIComponent` keeps spaces as %20; mail programs show the "+" of URLSearchParams. */
export function mailtoHref({ to, subject, body }: Message): string {
  const address = to ? encodeURIComponent(to).replace(/%40/g, '@') : '';
  const text = body.replace(/\r?\n/g, '\r\n');
  return `mailto:${address}?subject=${encodeURIComponent(subject)}&body=${encodeURIComponent(text)}`;
}

export const itemTitle = (item: Pick<Item, 'name' | 'tag'>) =>
  item.tag ? `${item.name} (${item.tag})` : item.name;

/** The message that fits where the loan stands. */
export function loanMessage(data: DeskData, loan: Loan): Message {
  const who = partyOf(data, loan);
  const item = data.items.find((i) => i.id === loan.assetId);
  const name = item ? itemTitle(item) : 'item';
  const message = (subject: string, text: string): Message => ({
    to: who.email,
    subject: `${subject}: ${name}`,
    body: `Hello ${firstName(who.person)},\n\n${text}\n\nThank you,\n${data.me.name}\n${data.organizationName}`,
  });
  const due = longDay(loan.dueOn, data.today);
  const starts = longDay(loan.startsOn, data.today);
  if (isLate(loan, data.today)) {
    const next = bookingAtRisk(data.loans, loan, data.today);
    const need = !next
      ? 'Could you bring it back today or tomorrow, or tell us if you need it longer?'
      : next.startsOn <= data.today
        ? 'It is already promised to someone else. Could you bring it back today?'
        : `We need it again on ${longDay(next.startsOn, data.today)}. Could you bring it back before then?`;
    return message('Please return', `The ${name} was due back on ${due}. ${need}`);
  }
  switch (loan.status) {
    case 'out':
      return message(
        'Due back soon',
        loan.dueOn === data.today
          ? `A short reminder: the ${name} is due back today. Do you need it longer? Just reply.`
          : `A short reminder: the ${name} is due back on ${due}. Do you need it longer? Just reply.`,
      );
    case 'ready':
      return message(
        'Ready to collect',
        `The ${name} is ready for you. It is yours from ${starts} until ${due}.`,
      );
    case 'approved':
      return message(
        'Booked for you',
        `The ${name} is booked for you from ${starts} until ${due}.`,
      );
    case 'asked':
      return message(
        'Your request',
        `Thank you for asking for the ${name} from ${starts} until ${due}. I will come back to you shortly.`,
      );
    case 'declined':
      return message(
        'Your request',
        `I can’t lend you the ${name} from ${starts} until ${due}.${loan.note ? ` ${loan.note}` : ''}`,
      );
    default:
      return message('Returned', `The ${name} is back with us. Thank you for returning it.`);
  }
}

/** The address a guest opens to sign, see docs/desk.md rule 5. */
export function guestLink(token: string, origin: string): string {
  return `${origin.replace(/\/+$/, '')}/s/${encodeURIComponent(token)}`;
}

/** Minutes `timeZone` is ahead of UTC at an instant. */
function offsetMinutes(at: number, timeZone: string): number {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone,
    hourCycle: 'h23',
    year: 'numeric',
    month: 'numeric',
    day: 'numeric',
    hour: 'numeric',
    minute: 'numeric',
  }).formatToParts(at);
  const get = (type: string) => Number(parts.find((p) => p.type === type)?.value ?? 0);
  const local = Date.UTC(get('year'), get('month') - 1, get('day'), get('hour'), get('minute'));
  return Math.round((local - Math.floor(at / 60_000) * 60_000) / 60_000);
}

/** The instant at which clocks in `timeZone` show `day` and `time` (HH:MM). */
export function zonedTime(day: string, time: string, timeZone: string): string {
  const wall = Date.parse(`${day}T${time}:00Z`);
  // Twice, because the first guess can fall on the other side of a clock change.
  let at = wall - offsetMinutes(wall, timeZone) * 60_000;
  at = wall - offsetMinutes(at, timeZone) * 60_000;
  return new Date(at).toISOString();
}

/** Day and time that clocks in `timeZone` show at an instant. */
export function localTime(iso: string, timeZone: string): { day: string; time: string } {
  const at = Date.parse(iso);
  const wall = new Date(at + offsetMinutes(at, timeZone) * 60_000).toISOString();
  return { day: wall.slice(0, 10), time: wall.slice(11, 16) };
}

/** RFC 5545 text: escaped, and lines folded at 75 bytes without cutting a character. */
function icsLine(name: string, value: string): string {
  const encoder = new TextEncoder();
  const lines: string[] = [];
  let line = '';
  let size = 0;
  for (const char of `${name}:${value}`) {
    const bytes = encoder.encode(char).length;
    if (size + bytes > 74) {
      lines.push(line);
      line = '';
      size = 0;
    }
    line += char;
    size += bytes;
  }
  lines.push(line);
  return lines.join('\r\n ');
}
const icsText = (text: string) =>
  text
    .replace(/\\/g, '\\\\')
    .replace(/([;,])/g, '\\$1')
    .replace(/\r?\n/g, '\\n');
const icsTime = (iso: string) => iso.replace(/\.\d+/, '').replace(/[-:]/g, '');

export function meetingIcs(meeting: {
  uid: string;
  startsAt: string;
  minutes: number;
  title: string;
  description: string;
  place: string | null;
  now: string;
}): string {
  const start = new Date(meeting.startsAt);
  const end = new Date(start.getTime() + meeting.minutes * 60_000);
  return [
    'BEGIN:VCALENDAR',
    'VERSION:2.0',
    'PRODID:-//Handover//Handover Desk//EN',
    'CALSCALE:GREGORIAN',
    'METHOD:PUBLISH',
    'BEGIN:VEVENT',
    icsLine('UID', `${meeting.uid}@handover`),
    `DTSTAMP:${icsTime(new Date(meeting.now).toISOString())}`,
    `DTSTART:${icsTime(start.toISOString())}`,
    `DTEND:${icsTime(end.toISOString())}`,
    icsLine('SUMMARY', icsText(meeting.title)),
    icsLine('DESCRIPTION', icsText(meeting.description)),
    ...(meeting.place ? [icsLine('LOCATION', icsText(meeting.place))] : []),
    'END:VEVENT',
    'END:VCALENDAR',
    '',
  ].join('\r\n');
}

/** "€640", "€12.50": whole amounts without cents, in the currency of the case. */
export function money(cents: number, currency: string): string {
  try {
    return new Intl.NumberFormat('en-IE', {
      style: 'currency',
      currency,
      minimumFractionDigits: cents % 100 === 0 ? 0 : 2,
      maximumFractionDigits: 2,
    }).format(cents / 100);
  } catch {
    // A currency code this browser does not know.
    return `${(cents / 100).toFixed(2)} ${currency}`;
  }
}

/** Reads "640", "1,120", "12,50" or "1.120,50" as cents. Null when it is not an amount. */
export function parseMoney(text: string): number | null {
  const plain = text.trim().replace(/[\s€$£]/g, '');
  if (!/^\d[\d.,]*$/.test(plain)) return null;
  // The last separator is a decimal point only when one or two digits follow it.
  const match = /^(.*?)(?:[.,](\d{1,2}))?$/.exec(plain);
  const whole = (match?.[1] ?? '').replace(/[.,]/g, '');
  const cents = (match?.[2] ?? '').padEnd(2, '0');
  const value = Number(whole || '0') * 100 + Number(cents);
  return Number.isSafeInteger(value) && value <= 1_000_000_000 ? value : null;
}
