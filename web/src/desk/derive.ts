/**
 * What the Desk says about its data: the tasks of Today, where the items are, who has what, and
 * the history with a person or company. Pure functions, so every sentence can be tested.
 */
import { addDays, daysBetween } from '../lib/dates';
import { CONDITION_LABEL } from '../lib/format';
import {
  firstName,
  holderOf,
  isErased,
  partyOf,
  possessive,
  profileHref,
  staffById,
} from './people';
import {
  bookingAtRisk,
  conflictsFor,
  daysLate,
  isLate,
  longDay,
  rangeText,
  shortDay,
  startOfWeek,
  weekday,
} from './schedule';
import { holdings, kitSummary } from './scheduleJourney';
import { localTime } from './scheduleMessages';
import type { Borrower, Case, Company, DeskData, Entry, Item, Journey, Loan } from './types';
import type { TagTone } from './ui/Tag';

// ── Words ───────────────────────────────────────────────────────────────────

const NUMBERS = ['No', 'One', 'Two', 'Three', 'Four', 'Five', 'Six', 'Seven', 'Eight', 'Nine'];

/** "One item", "3 items" in a sentence; `numberWord` at its start. */
export const plural = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`;
export const numberWord = (n: number) => NUMBERS[n] ?? String(n);

/** "a, b and c" */
export function list(words: readonly string[]): string {
  if (words.length < 2) return words[0] ?? '';
  return `${words.slice(0, -1).join(', ')} and ${words.at(-1) ?? ''}`;
}

/** "Today", "Yesterday" or "Fri 1 Jan"; the year only when it is more than half a year away. */
export function dayWord(day: string, today: string): string {
  if (day === today) return 'Today';
  if (day === addDays(today, -1)) return 'Yesterday';
  if (day === addDays(today, 1)) return 'Tomorrow';
  return Math.abs(daysBetween(day, today)) > 180 ? shortDay(day, today) : shortDay(day);
}

const lowerFirst = (text: string) => text.charAt(0).toLowerCase() + text.slice(1);
const dayOf = (data: DeskData, iso: string) => localTime(iso, data.timeZone).day;
const itemOf = (data: DeskData, assetId: string) => data.items.find((i) => i.id === assetId);
const itemName = (data: DeskData, assetId: string) => itemOf(data, assetId)?.name ?? 'An item';
const withTag = (item: Item | undefined) =>
  item ? (item.tag ? `${item.name}, ${item.tag}` : item.name) : 'An item';
const personName = (data: DeskData, memberId: string | null) =>
  staffById(data, memberId)?.name ?? 'A former colleague';

// ── Loan history ────────────────────────────────────────────────────────────

export interface PastLoan {
  loan: Loan;
  /** 0 when it came back in time. */
  lateBy: number;
}

/** Loans that are over, the oldest first. `ids` are member or contact ids. */
export function pastLoans(data: DeskData, ids: readonly string[]): PastLoan[] {
  return data.loans
    .filter((l) => l.status === 'back' && l.backAt && ids.includes(l.memberId ?? l.contactId ?? ''))
    .map((loan) => ({
      loan,
      lateBy: Math.max(0, daysBetween(loan.dueOn, dayOf(data, loan.backAt ?? loan.dueOn))),
    }))
    .sort((a, b) => (a.loan.backAt ?? '').localeCompare(b.loan.backAt ?? ''));
}

/** The people behind a borrower: everyone at the same company, or only themselves. */
function idsBehind(data: DeskData, borrower: Borrower): string[] {
  if (borrower.memberId) return [borrower.memberId];
  const company = partyOf(data, borrower).company;
  if (!company) return borrower.contactId ? [borrower.contactId] : [];
  return data.contacts.filter((c) => c.companyId === company.id).map((c) => c.id);
}

// ── Today ───────────────────────────────────────────────────────────────────

interface TaskBase {
  id: string;
  /** Whose initials the row shows, and the other end of the line. */
  who: string;
  /** True when the item travels to that person, false when it comes back from them. */
  outward: boolean;
  item: string;
  title: string;
  sub: string;
  when: string;
  tone: TagTone;
  head: string;
  body: string;
  rows: { label: string; value: string }[];
  /** Days until it hurts; negative when it already does. */
  urgency: number;
}

export type Task = TaskBase &
  (
    | { kind: 'late'; loan: Loan }
    | { kind: 'ask'; loan: Loan }
    | { kind: 'leaver' | 'joiner'; journey: Journey }
    | { kind: 'case'; case: Case }
  );

/** How far ahead a last day or first day shows up on Today. */
const LEAVER_DAYS = 30;
const JOINER_DAYS = 21;

const inDays = (n: number) => (n === 0 ? 'Today' : n === 1 ? 'Tomorrow' : `In ${n} days`);

function lateTask(data: DeskData, loan: Loan): Task {
  const who = partyOf(data, loan);
  const item = itemOf(data, loan.assetId);
  const name = item?.name ?? 'The item';
  const days = daysLate(loan, data.today);
  const next = bookingAtRisk(data.loans, loan, data.today);
  const past = pastLoans(data, idsBehind(data, loan));
  const onTime = past.filter((p) => p.lateBy === 0).length;
  const needed = next
    ? next.startsOn <= data.today
      ? `${partyOf(data, next).name} is already waiting for it.`
      : `${partyOf(data, next).name} needs it on ${weekday(next.startsOn)}.`
    : '';
  const record =
    past.length === 0
      ? 'This is their first loan.'
      : onTime === past.length
        ? `${who.name} has returned everything on time so far.`
        : `${who.name} has returned ${onTime} of ${past.length} loans on time.`;
  return {
    id: `late-${loan.id}`,
    kind: 'late',
    loan,
    who: who.name,
    outward: false,
    item: name,
    title: `${who.name} is ${plural(days, 'day')} late`,
    sub: loan.purpose ? `${name}, ${loan.purpose}` : name,
    when: 'Late',
    tone: 'late',
    head:
      days > 6
        ? `The ${name} was due on ${shortDay(loan.dueOn)}`
        : `The ${name} was due back on ${weekday(loan.dueOn)}`,
    body: [needed, record].filter(Boolean).join(' '),
    rows: [
      { label: 'Lent by', value: personName(data, loan.createdByMemberId) },
      { label: 'Due back', value: longDay(loan.dueOn) },
      { label: who.company ? 'Contact' : 'Item', value: who.company ? who.person : withTag(item) },
    ],
    urgency: -days,
  };
}

function askTask(data: DeskData, loan: Loan, others: Loan[]): Task {
  const who = partyOf(data, loan);
  const item = itemOf(data, loan.assetId);
  const name = item?.name ?? 'the item';
  const days = daysBetween(loan.startsOn, loan.dueOn) + 1;
  const [clash] = conflictsFor(
    data.loans,
    loan.assetId,
    loan.startsOn,
    loan.dueOn,
    data.today,
    loan.id,
  );
  const starts = daysBetween(data.today, loan.startsOn);
  const length = days === 1 ? `on ${weekday(loan.startsOn)}` : `for ${plural(days, 'day')}`;
  return {
    id: `ask-${loan.id}`,
    kind: 'ask',
    loan,
    who: who.name,
    outward: true,
    item: name,
    title: `${who.name} asks for the ${name}`,
    sub: [rangeText(loan.startsOn, loan.dueOn), loan.purpose].filter(Boolean).join(', '),
    when: starts < 0 ? 'Overdue' : starts === 0 ? 'Today' : dayWord(loan.startsOn, data.today),
    tone: starts <= 0 ? 'late' : 'calm',
    head: clash
      ? `The ${name} is taken on those days`
      : `Lend ${firstName(who.name)} the ${name} ${length}?`,
    body: [
      clash
        ? `${partyOf(data, clash).name} has it from ${rangeText(clash.startsOn, clash.dueOn)}. You can offer another item.`
        : 'It is free on those days.',
      others.length > 0 &&
        `${list(others.map((o) => partyOf(data, o).name))} also ${others.length === 1 ? 'asks' : 'ask'} for it.`,
    ]
      .filter(Boolean)
      .join(' '),
    rows: [
      { label: 'From', value: longDay(loan.startsOn) },
      { label: 'Back by', value: longDay(loan.dueOn) },
      { label: 'Purpose', value: loan.purpose ?? 'Not given' },
    ],
    urgency: starts,
  };
}

function leaverTask(data: DeskData, journey: Journey): Task | null {
  const items = holdings(data.items, journey.memberId);
  const days = daysBetween(data.today, journey.onDate);
  if (items.length === 0 || days > LEAVER_DAYS) return null;
  const name = journey.personName;
  const first = firstName(name);
  const over = days < 0;
  const shown = items.slice(0, items.length > 4 ? 3 : 4);
  const place = journey.place ? ` in the ${journey.place.replace(/^the /i, '')}` : '';
  return {
    id: `leaver-${journey.id}`,
    kind: 'leaver',
    journey,
    who: name,
    outward: false,
    item: plural(items.length, 'item'),
    title: over
      ? `${name} has left`
      : `${name} leaves ${days === 0 ? 'today' : days === 1 ? 'tomorrow' : days < 7 ? `on ${weekday(journey.onDate)}` : `on ${shortDay(journey.onDate)}`}`,
    sub: `${plural(items.length, 'item is', 'items are')} still with ${over ? 'them' : first}`,
    when: over ? 'Late' : inDays(days),
    tone: over || days === 0 ? 'late' : 'soon',
    head: over
      ? `Get ${plural(items.length, 'item')} back from ${first}`
      : `Get ${plural(items.length, 'item')} back before ${first} leaves`,
    body: over
      ? `The last day was ${longDay(journey.onDate)}. If ${first} cannot come, you can take items back without a signature.`
      : `The last day is ${longDay(journey.onDate)}${place}. One meeting covers everything.`,
    rows: [
      ...shown.map((i) => ({ label: withTag(i), value: CONDITION_LABEL[i.condition] })),
      ...(items.length > shown.length
        ? [{ label: 'And more', value: plural(items.length - shown.length, 'item') }]
        : []),
    ],
    urgency: days,
  };
}

function joinerTask(data: DeskData, journey: Journey): Task | null {
  const days = daysBetween(data.today, journey.onDate);
  const kit = kitSummary(journey, data.items);
  if (kit.complete || days > JOINER_DAYS) return null;
  const name = journey.personName;
  const first = firstName(name);
  const missing = list(kit.missing.map(lowerFirst));
  const none = kit.total === 0;
  const starts =
    days < 0
      ? `started ${shortDay(journey.onDate)}`
      : days === 0
        ? 'starts today'
        : days === 1
          ? 'starts tomorrow'
          : `starts ${days < 7 ? `on ${weekday(journey.onDate)}` : days < 14 && startOfWeek(journey.onDate) === addDays(startOfWeek(data.today), 7) ? `next ${weekday(journey.onDate)}` : `on ${shortDay(journey.onDate)}`}`;
  return {
    id: `joiner-${journey.id}`,
    kind: 'joiner',
    journey,
    who: name,
    outward: true,
    item: 'Starter kit',
    title: `${name} ${starts}`,
    sub: none ? 'The starter kit is still empty' : `The starter kit still needs: ${missing}`,
    when:
      days < 7 && days >= 0
        ? inDays(days)
        : days < 0
          ? 'Late'
          : shortDay(journey.onDate).replace(/^\w+ /, ''),
    tone: days <= 0 ? 'late' : 'soon',
    head: none
      ? `${possessive(first)} kit is still empty`
      : kit.missing.length === 1
        ? `One thing is missing from ${possessive(first)} kit`
        : `${numberWord(kit.missing.length)} things are missing from ${possessive(first)} kit`,
    body: none
      ? 'Choose what belongs in it, so everything is there on the first morning.'
      : `${kit.ready + kit.given} of ${kit.total} are ready. Choose the rest and the kit can be handed over.`,
    rows: journey.kit.map((k) => {
      const item = k.assetId ? itemOf(data, k.assetId) : undefined;
      const open = kit.missing.includes(k.label);
      return {
        label: k.label,
        value: !item
          ? 'Choose one'
          : open
            ? `${item.tag ?? item.name}, not free`
            : `${item.tag ?? item.name}, ready`,
      };
    }),
    urgency: days,
  };
}

function caseTask(data: DeskData, problem: Case): Task {
  const item = itemOf(data, problem.assetId);
  const holder = item?.status === 'assigned' ? partyOf(data, holderOf(item)) : null;
  const opened = dayOf(data, problem.openedAt);
  return {
    id: `case-${problem.id}`,
    kind: 'case',
    case: problem,
    who: holder?.name ?? item?.name ?? 'Problem',
    outward: false,
    item: item?.name ?? 'Item',
    title: problem.title,
    sub: withTag(item),
    when: 'Open',
    tone: 'calm',
    head: problem.title,
    body: problem.story ?? 'Decide what happens. Your decision joins the record of the item.',
    rows: [
      { label: 'Item', value: withTag(item) },
      { label: holder ? 'With' : 'Place', value: holder?.name ?? item?.locationName ?? 'Not set' },
      { label: 'Reported', value: longDay(opened) },
    ],
    // No deadline, so after everything that has one; the oldest first.
    urgency: 1000 - daysBetween(opened, data.today),
  };
}

/** What a manager has to decide or chase, the most urgent first. */
export function tasks(data: DeskData): Task[] {
  const asked = data.loans
    .filter((l) => l.status === 'asked')
    .sort((a, b) => a.startsOn.localeCompare(b.startsOn) || a.createdAt.localeCompare(b.createdAt));
  const seen = new Set<string>();
  // Several people who ask for one item are one decision: the answer to the first changes the rest.
  const asks = asked.flatMap((loan) => {
    if (seen.has(loan.assetId)) return [];
    seen.add(loan.assetId);
    return [
      askTask(
        data,
        loan,
        asked.filter((o) => o.assetId === loan.assetId && o !== loan),
      ),
    ];
  });
  const open = data.journeys.filter((j) => !j.doneAt);
  return [
    ...data.loans.filter((l) => isLate(l, data.today)).map((l) => lateTask(data, l)),
    ...asks,
    ...open.filter((j) => j.kind === 'leaver').map((j) => leaverTask(data, j)),
    ...open.filter((j) => j.kind === 'joiner').map((j) => joinerTask(data, j)),
    ...data.cases.filter((c) => c.status === 'open').map((c) => caseTask(data, c)),
  ]
    .filter((t) => t !== null)
    .sort((a, b) => a.urgency - b.urgency || a.title.localeCompare(b.title));
}

/** "Five things need you" */
export function todayTitle(n: number): string {
  if (n === 0) return 'Nothing needs you today';
  return n === 1 ? 'One thing needs you' : `${numberWord(n)} things need you`;
}

export interface DayCount {
  day: string;
  count: number;
}

/** Items expected back on the next five working days; a weekend day shows only with something due. */
export function comingBack(data: DeskData): DayCount[] {
  const leaving = data.journeys.filter((j) => j.kind === 'leaver' && !j.doneAt);
  const onLoan = new Set(data.loans.filter((l) => l.status === 'out').map((l) => l.assetId));
  const count = (day: string) =>
    data.loans.filter((l) => l.status === 'out' && l.dueOn === day).length +
    leaving
      .filter((j) => j.onDate === day)
      .flatMap((j) => holdings(data.items, j.memberId))
      .filter((i) => !onLoan.has(i.id)).length;
  const days: DayCount[] = [];
  let workdays = 0;
  for (let i = 0; workdays < 5; i += 1) {
    const day = addDays(data.today, i);
    const entry = { day, count: count(day) };
    const weekend = ['Saturday', 'Sunday'].includes(weekday(day));
    if (!weekend) workdays += 1;
    if (!weekend || entry.count > 0) days.push(entry);
  }
  return days;
}

/** One line under the week: the last day of someone, or the next return. */
export function comingBackNote(data: DeskData): string {
  const days = comingBack(data);
  const last = days.at(-1)?.day ?? data.today;
  const leaver = data.journeys
    .filter((j) => j.kind === 'leaver' && !j.doneAt && j.onDate >= data.today && j.onDate <= last)
    .map((j) => ({ j, held: holdings(data.items, j.memberId).length }))
    .find(({ held }) => held > 0);
  if (leaver) {
    return `${weekday(leaver.j.onDate)} is ${possessive(leaver.j.personName)} last day: ${plural(leaver.held, 'item')}.`;
  }
  if (days.every((d) => d.count === 0)) return 'Nothing is due back in the next days.';
  const next = data.loans
    .filter((l) => l.status === 'out' && l.dueOn >= data.today)
    .sort((a, b) => a.dueOn.localeCompare(b.dueOn))[0];
  return next
    ? `Next: the ${itemName(data, next.assetId)} from ${partyOf(data, next).name}.`
    : 'Everything expected is from people who leave.';
}

export interface Place {
  key: string;
  label: string;
  count: number;
  color: string;
}

/** Where the items are. Retired items are gone, so they do not count; places without items drop out. */
export function itemPlaces(data: DeskData): { total: number; places: Place[] } {
  const counts = { stock: 0, staff: 0, contractor: 0, client: 0, other: 0, repair: 0, lost: 0 };
  for (const item of data.items) {
    if (item.status === 'available') counts.stock += 1;
    else if (item.status === 'maintenance') counts.repair += 1;
    else if (item.status === 'lost') counts.lost += 1;
    else if (item.status === 'assigned') {
      if (!item.holderContactId) counts.staff += 1;
      else {
        const kind = partyOf(data, holderOf(item)).company?.kind;
        counts[kind === 'contractor' || kind === 'client' ? kind : 'other'] += 1;
      }
    }
  }
  const all: Place[] = [
    { key: 'stock', label: 'in stock', count: counts.stock, color: '#12805C' },
    { key: 'staff', label: 'with staff', count: counts.staff, color: '#1F4BFF' },
    { key: 'contractor', label: 'contractors', count: counts.contractor, color: '#0C1633' },
    { key: 'client', label: 'clients', count: counts.client, color: '#E0A100' },
    { key: 'other', label: 'others outside', count: counts.other, color: '#8FA2D6' },
    { key: 'repair', label: 'in repair', count: counts.repair, color: '#FF6B3D' },
    { key: 'lost', label: 'lost', count: counts.lost, color: '#B3261E' },
  ];
  return {
    total: Object.values(counts).reduce((sum, n) => sum + n, 0),
    places: all.filter((p) => p.count > 0),
  };
}

// ── People and companies ────────────────────────────────────────────────────

export type Group = 'staff' | 'contractor' | 'client' | 'supplier' | 'other';

export interface Holding {
  item: Item;
  loan: Loan | null;
  /** "3 days late", "Back Thu 7 Jan", "No end date", "In repair". */
  back: string;
  late: boolean;
}

export interface DirectoryRow {
  key: string;
  kind: 'staff' | 'contact' | 'company';
  id: string;
  name: string;
  role: string;
  group: Group;
  href: string;
  me: boolean;
  /** Who a message goes to. */
  person: string;
  email: string | null;
  holding: Holding[];
  due: { text: string; tone: TagTone; day: string | null };
  /** "Today, call" */
  last: string | null;
  note: string;
  /** Lower-case text the search looks in. */
  search: string;
}

const COMPANY_KIND: Record<Company['kind'], string> = {
  contractor: 'Contractor',
  client: 'Client',
  supplier: 'Supplier',
};
const ENTRY_WORD: Record<Entry['kind'], string> = {
  note: 'note',
  message: 'message',
  call: 'call',
  agreement: 'agreement',
};

/** What staff, a contact or a company has right now. */
export function holdingsOf(data: DeskData, ids: readonly string[], companyId?: string): Holding[] {
  const held = data.items
    .filter((i) => ids.includes(i.holderMemberId ?? i.holderContactId ?? ''))
    .map((item): Holding => {
      const loan =
        data.loans.find(
          (l) =>
            l.assetId === item.id &&
            l.status === 'out' &&
            ids.includes(l.memberId ?? l.contactId ?? ''),
        ) ?? null;
      const late = loan ? daysLate(loan, data.today) : 0;
      const back = !loan
        ? 'No end date'
        : late
          ? `${plural(late, 'day')} late`
          : loan.dueOn === data.today
            ? 'Back today'
            : `Back ${shortDay(loan.dueOn)}`;
      return { item, loan, back, late: late > 0 };
    })
    .sort(
      (a, b) =>
        (a.loan?.dueOn ?? '9999').localeCompare(b.loan?.dueOn ?? '9999') ||
        a.item.name.localeCompare(b.item.name),
    );
  const repairs = companyId
    ? data.cases
        .filter((c) => c.supplierId === companyId && c.status === 'decided')
        .flatMap((c): Holding[] => {
          const item = itemOf(data, c.assetId);
          return item && item.status === 'maintenance'
            ? [{ item, loan: null, back: 'In repair', late: false }]
            : [];
        })
    : [];
  return [...held, ...repairs];
}

/** The latest thing that happened between you: an entry, or an item that changed hands. */
function lastContact(data: DeskData, ids: readonly string[], companyId?: string): string | null {
  const events = [
    ...data.entries
      .filter(
        (e) =>
          (companyId && e.companyId === companyId) || ids.includes(e.contactId ?? e.memberId ?? ''),
      )
      .map((e) => ({ at: e.happenedAt, word: ENTRY_WORD[e.kind] })),
    ...data.loans
      .filter((l) => ids.includes(l.memberId ?? l.contactId ?? ''))
      .flatMap((l) => [
        ...(l.outAt ? [{ at: l.outAt, word: 'handover' }] : []),
        ...(l.backAt ? [{ at: l.backAt, word: 'return' }] : []),
        ...(l.memberId && l.status === 'asked' ? [{ at: l.createdAt, word: 'request' }] : []),
      ]),
    ...data.items
      .filter((i) => i.heldSince && ids.includes(i.holderMemberId ?? i.holderContactId ?? ''))
      .map((i) => ({ at: i.heldSince ?? '', word: 'handover' })),
  ].sort((a, b) => b.at.localeCompare(a.at));
  const [latest] = events;
  return latest ? `${dayWord(dayOf(data, latest.at), data.today)}, ${latest.word}` : null;
}

const weekAhead = (data: DeskData) => addDays(data.today, 6);

function dueOf(
  data: DeskData,
  holding: readonly Holding[],
  journey?: Journey,
): DirectoryRow['due'] {
  const late = holding.find((h) => h.late);
  if (late) return { text: late.back, tone: 'late', day: late.loan?.dueOn ?? null };
  const loan = holding.find((h) => h.loan)?.loan;
  const day =
    journey && (!loan || journey.onDate < loan.dueOn) ? journey.onDate : (loan?.dueOn ?? null);
  if (!day) {
    const repair = holding.some((h) => h.back === 'In repair');
    return { text: repair ? 'In repair' : 'No date', tone: 'plain', day: null };
  }
  return {
    text: dayWord(day, data.today),
    tone: day <= weekAhead(data) ? 'soon' : 'calm',
    day,
  };
}

function noteOf(
  data: DeskData,
  holding: readonly Holding[],
  ids: readonly string[],
  journey?: Journey,
) {
  const late = holding.filter((h) => h.late);
  const [first] = late;
  if (first?.loan) {
    return late.length > 1
      ? `${numberWord(late.length)} items are late. A reminder is ready to send.`
      : `The ${first.item.name} was due on ${longDay(first.loan.dueOn)}. A reminder is ready to send.`;
  }
  if (journey?.kind === 'leaver') {
    return holding.length
      ? `Everything has to come back by ${longDay(journey.onDate)}.`
      : `The last day is ${longDay(journey.onDate)}. Nothing is left to return.`;
  }
  if (journey) {
    const { total, missing } = kitSummary(journey, data.items);
    return total === 0
      ? `Starts on ${longDay(journey.onDate)}. The starter kit is still empty.`
      : missing.length
        ? `Starts on ${longDay(journey.onDate)}. Still to choose: ${list(missing.map(lowerFirst))}.`
        : `Starts on ${longDay(journey.onDate)}. The starter kit is ready.`;
  }
  const asked = data.loans.find((l) => l.status === 'asked' && ids.includes(l.memberId ?? ''));
  if (asked) {
    return `Asks for the ${itemName(data, asked.assetId)}, ${rangeText(asked.startsOn, asked.dueOn)}.`;
  }
  const soon = holding.filter((h) => h.loan && h.loan.dueOn <= weekAhead(data));
  const today = soon.filter((h) => h.loan?.dueOn === data.today).length;
  if (soon.length) {
    const word = numberWord(soon.length);
    return `${word} ${soon.length === 1 ? 'item comes' : 'items come'} back in the next days${
      today === 0
        ? ''
        : today === soon.length
          ? ', today'
          : `, ${numberWord(today).toLowerCase()} of them today`
    }.`;
  }
  const booked = data.loans
    .filter(
      (l) =>
        (l.status === 'approved' || l.status === 'ready') &&
        ids.includes(l.memberId ?? l.contactId ?? ''),
    )
    .sort((a, b) => a.startsOn.localeCompare(b.startsOn))[0];
  if (booked) {
    return `The ${itemName(data, booked.assetId)} is booked from ${longDay(booked.startsOn)}.`;
  }
  if (holding.some((h) => h.back === 'In repair')) {
    return `${list(holding.map((h) => `The ${h.item.name}`))} ${holding.length === 1 ? 'is' : 'are'} there for a repair.`;
  }
  return holding.length ? 'Nothing is due.' : 'Nothing is with them right now.';
}

/** Everyone who holds, lends or repairs items: what is late first, then by the next date. */
export function directory(data: DeskData): DirectoryRow[] {
  const journeyOf = (memberId: string) =>
    data.journeys.find((j) => j.memberId === memberId && !j.doneAt);
  const searchText = (words: (string | null)[], holding: readonly Holding[]) =>
    [...words, ...holding.flatMap((h) => [h.item.name, h.item.tag])].join(' ').toLowerCase();

  const staff = data.staff.map((s): DirectoryRow => {
    const journey = journeyOf(s.memberId);
    const ids = [s.memberId];
    const holding = holdingsOf(data, ids);
    const role = s.title ?? (s.role === 'member' ? 'Team member' : 'Manager');
    return {
      key: `staff-${s.memberId}`,
      kind: 'staff',
      id: s.memberId,
      name: s.name,
      role:
        journey && journey.onDate >= data.today
          ? journey.kind === 'leaver'
            ? `${role}, last day ${dayWord(journey.onDate, data.today).replace(/^(To|Ye)/, (w) => w.toLowerCase())}`
            : `Starts ${shortDay(journey.onDate)}`
          : role,
      group: 'staff',
      href: profileHref('staff', s.memberId),
      me: s.memberId === data.me.memberId,
      person: s.name,
      email: s.email,
      holding,
      due: dueOf(data, holding, journey),
      last: lastContact(data, ids),
      note: noteOf(data, holding, ids, journey),
      search: searchText([s.name, s.title, s.department, s.email], holding),
    };
  });

  const companies = data.companies
    .filter((c) => !c.archivedAt)
    .map((c): DirectoryRow => {
      const people = data.contacts.filter((p) => p.companyId === c.id);
      const ids = people.map((p) => p.id);
      const holding = holdingsOf(data, ids, c.id);
      const main = people.find((p) => p.email) ?? people.find((p) => !isErased(p));
      return {
        key: `company-${c.id}`,
        kind: 'company',
        id: c.id,
        name: c.name,
        role: [COMPANY_KIND[c.kind], main?.name].filter(Boolean).join(', '),
        group: c.kind,
        href: profileHref('company', c.id),
        me: false,
        person: main?.name ?? c.name,
        email: main?.email ?? null,
        holding,
        due: dueOf(data, holding),
        last: lastContact(data, ids, c.id),
        note: noteOf(data, holding, ids),
        search: searchText([c.name, c.about, ...people.map((p) => p.name)], holding),
      };
    });

  const shown = new Set(companies.map((c) => c.id));
  const alone = data.contacts
    .filter((p) => !isErased(p) && (!p.companyId || !shown.has(p.companyId)))
    .map((p): DirectoryRow => {
      const holding = holdingsOf(data, [p.id]);
      return {
        key: `contact-${p.id}`,
        kind: 'contact',
        id: p.id,
        name: p.name,
        role: p.title ?? 'Contact',
        group: 'other',
        href: profileHref('contact', p.id),
        me: false,
        person: p.name,
        email: p.email,
        holding,
        due: dueOf(data, holding),
        last: lastContact(data, [p.id]),
        note: noteOf(data, holding, [p.id]),
        search: searchText([p.name, p.title, p.email], holding),
      };
    });

  return [...companies, ...alone, ...staff].sort(
    (a, b) =>
      (a.due.day ?? '9999').localeCompare(b.due.day ?? '9999') ||
      b.holding.length - a.holding.length ||
      a.name.localeCompare(b.name),
  );
}

/** Late, or due within a week. */
export const isDueSoon = (row: DirectoryRow) => row.due.tone === 'late' || row.due.tone === 'soon';

export function matches(text: string, search: string): boolean {
  return search
    .toLowerCase()
    .split(/\s+/)
    .filter(Boolean)
    .every((word) => text.includes(word));
}

// ── A person or company ─────────────────────────────────────────────────────

export type EventKind = 'hand' | 'mail' | 'call' | 'note' | 'deal';

export interface TimelineEvent {
  id: string;
  at: string;
  day: string;
  kind: EventKind;
  title: string;
  text: string | null;
  tag?: { text: string; tone: TagTone };
  /** Draws the mark in orange. */
  late?: boolean;
}

const EVENT_OF: Record<Entry['kind'], EventKind> = {
  note: 'note',
  message: 'mail',
  call: 'call',
  agreement: 'deal',
};

/** Everything between you and someone, the newest first. Nothing in the future. */
export function timeline(
  data: DeskData,
  ids: readonly string[],
  companyId?: string,
): TimelineEvent[] {
  const events: TimelineEvent[] = [];
  const add = (event: Omit<TimelineEvent, 'day'>) =>
    events.push({ ...event, day: dayOf(data, event.at) });

  for (const e of data.entries) {
    if (
      !(companyId && e.companyId === companyId) &&
      !ids.includes(e.contactId ?? e.memberId ?? '')
    ) {
      continue;
    }
    add({
      id: e.id,
      at: e.happenedAt,
      kind: EVENT_OF[e.kind],
      title: e.title,
      text: e.body,
      ...(e.validUntil
        ? {
            tag:
              e.validUntil < data.today
                ? { text: `Ended ${shortDay(e.validUntil, data.today)}`, tone: 'late' as const }
                : { text: `Valid to ${shortDay(e.validUntil, data.today)}`, tone: 'calm' as const },
          }
        : {}),
    });
  }

  const loaned = new Set<string>();
  for (const loan of data.loans) {
    if (!ids.includes(loan.memberId ?? loan.contactId ?? '')) continue;
    const who = partyOf(data, loan);
    const name = itemName(data, loan.assetId);
    const signed = (kind: 'out' | 'back') =>
      data.signatures.find((s) => s.loanId === loan.id && s.kind === kind);
    const both = (kind: 'out' | 'back') =>
      signed(kind) || loan.handoverId
        ? { tag: { text: 'Signed by both', tone: 'ok' as const } }
        : {};
    if (loan.status === 'asked') {
      add({
        id: `${loan.id}-asked`,
        at: loan.createdAt,
        kind: 'mail',
        title: `${firstName(who.person)} asked for the ${name}`,
        text: [rangeText(loan.startsOn, loan.dueOn), loan.purpose].filter(Boolean).join('. '),
        tag: { text: 'Waiting for an answer', tone: 'soon' },
      });
    }
    if (loan.outAt) {
      loaned.add(loan.assetId);
      const to = signed('out')?.signedName ?? who.person;
      const condition = loan.conditionOut
        ? ` ${CONDITION_LABEL[loan.conditionOut]} condition.`
        : '';
      add({
        id: `${loan.id}-out`,
        at: loan.outAt,
        kind: 'hand',
        title: `${name} lent to ${who.name}`,
        text: `${personName(data, loan.createdByMemberId)} lent it to ${to} until ${shortDay(loan.dueOn)}.${condition}`,
        ...both('out'),
      });
    }
    if (isLate(loan, data.today)) {
      add({
        id: `${loan.id}-due`,
        // The end of that day, so it comes after anything that happened on it.
        at: `${loan.dueOn}T21:00:00.000Z`,
        kind: 'hand',
        title: `${name} was due back`,
        text: 'No return was recorded.',
        tag: { text: 'Late', tone: 'late' },
        late: true,
      });
    }
    if (loan.backAt) {
      const lateBy = Math.max(0, daysBetween(loan.dueOn, dayOf(data, loan.backAt)));
      const condition = loan.conditionBack
        ? `, ${lowerFirst(CONDITION_LABEL[loan.conditionBack])} condition`
        : '';
      add({
        id: `${loan.id}-back`,
        at: loan.backAt,
        kind: 'hand',
        title: `${name} came back`,
        text: `${lateBy ? `${plural(lateBy, 'day')} late` : 'On time'}${condition}.${loan.note ? ` ${loan.note}` : ''}`,
        ...(lateBy
          ? { tag: { text: `${plural(lateBy, 'day')} late`, tone: 'late' as const }, late: true }
          : both('back')),
      });
    }
  }

  for (const item of data.items) {
    if (!item.heldSince || loaned.has(item.id)) continue;
    const memberId = item.holderMemberId;
    if (!memberId || !ids.includes(memberId)) continue;
    add({
      id: `${item.id}-held`,
      at: item.heldSince,
      kind: 'hand',
      title: `${item.name} handed to ${firstName(personName(data, memberId))}`,
      text: `${withTag(item)}. No end date.`,
    });
  }

  for (const t of data.takeBacks) {
    if (!ids.includes(t.memberId)) continue;
    add({
      id: t.id,
      at: t.createdAt,
      kind: 'hand',
      title:
        t.reason === 'lost'
          ? `${itemName(data, t.assetId)} recorded as lost`
          : `${itemName(data, t.assetId)} taken back`,
      text: `${personName(data, t.createdByMemberId)} ended it without ${firstName(personName(data, t.memberId))}. ${t.note}`,
      tag: { text: 'Not signed by the holder', tone: 'late' },
      late: true,
    });
  }

  return events.sort((a, b) => b.at.localeCompare(a.at) || b.id.localeCompare(a.id));
}

/** "Nearly always on time", with the sentence below it. Null without an earlier loan. */
export function reliability(past: readonly PastLoan[], today: string) {
  if (past.length === 0) return null;
  const late = past.filter((p) => p.lateBy > 0);
  const onTime = past.length - late.length;
  const share = onTime / past.length;
  const worst = past.filter(
    ({ loan }) =>
      loan.conditionOut && loan.conditionBack && RANK[loan.conditionBack] < RANK[loan.conditionOut],
  ).length;
  const [only] = late;
  const title =
    share === 1
      ? 'Always on time'
      : share >= 0.8
        ? 'Nearly always on time'
        : share >= 0.5
          ? 'Sometimes late'
          : 'Often late';
  return {
    title,
    onTime,
    total: past.length,
    text: [
      `${onTime} of ${past.length} earlier ${past.length === 1 ? 'loan' : 'loans'} came back on time.`,
      late.length === 1 && only
        ? `One was ${plural(only.lateBy, 'day')} late, due ${dayWord(only.loan.dueOn, today)}.`
        : '',
      worst === 0
        ? 'Everything came back in the condition it left.'
        : `${numberWord(worst)} came back in a worse condition.`,
    ]
      .filter(Boolean)
      .join(' '),
  };
}

const RANK = { new: 5, good: 4, fair: 3, poor: 2, damaged: 1, unusable: 0 } as const;
