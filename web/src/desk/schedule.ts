/**
 * Loans on a calendar: who has an item when, what clashes and what is free. Pure functions on
 * ISO days, so the pages, the demo and the tests agree. Ranges include both their days: an item
 * due back on Wednesday can be lent again from Thursday.
 */
import { addDays, daysBetween, todayIn } from '../lib/dates';
import { itemKind } from './ui/itemKind';
import type { Borrower, DeskData, Item, Loan, LoanStatus } from './types';

/** Later than any date a person can enter. */
export const NO_END = '9999-12-31';

/** Statuses that reserve an item. A request on its own reserves nothing. */
export const BLOCKING: readonly LoanStatus[] = ['approved', 'ready', 'out'];

export function isBlocking(loan: Pick<Loan, 'status'>): boolean {
  return BLOCKING.includes(loan.status);
}

export function isLate(loan: Pick<Loan, 'status' | 'dueOn'>, today: string): boolean {
  return loan.status === 'out' && loan.dueOn < today;
}

/** Whole days past the due day, 0 when it is not late. */
export function daysLate(loan: Pick<Loan, 'status' | 'dueOn'>, today: string): number {
  return isLate(loan, today) ? daysBetween(loan.dueOn, today) : 0;
}

/** The day a loan came back, by the clocks of the organization. Null while it has not. */
export function returnedOn(loan: Pick<Loan, 'status' | 'backAt'>, timeZone: string): string | null {
  return loan.status === 'back' && loan.backAt ? todayIn(timeZone, new Date(loan.backAt)) : null;
}

/** The last day a loan keeps its item. Nobody knows when a late item returns, so it has no end. */
export function blockedUntil(loan: Pick<Loan, 'status' | 'dueOn'>, today: string): string {
  return isLate(loan, today) ? NO_END : loan.dueOn;
}

export function overlaps(aFrom: string, aTo: string, bFrom: string, bTo: string): boolean {
  return aFrom <= bTo && bFrom <= aTo;
}

/** Loans that keep `assetId` during the range, the earliest first. */
export function conflictsFor(
  loans: readonly Loan[],
  assetId: string,
  startsOn: string,
  dueOn: string,
  today: string,
  ignoreLoanId?: string,
): Loan[] {
  return loans
    .filter(
      (loan) =>
        loan.assetId === assetId &&
        loan.id !== ignoreLoanId &&
        isBlocking(loan) &&
        overlaps(loan.startsOn, blockedUntil(loan, today), startsOn, dueOn),
    )
    .sort((a, b) => a.startsOn.localeCompare(b.startsOn));
}

export type Availability =
  | { free: true }
  | { free: false; reason: 'loan'; loan: Loan }
  | { free: false; reason: 'held' | 'maintenance' | 'retired' | 'lost' };

/** Whether an item can be lent for the range, and if not, what is in the way. */
export function availability(
  item: Item,
  loans: readonly Loan[],
  startsOn: string,
  dueOn: string,
  today: string,
  ignoreLoanId?: string,
): Availability {
  if (item.status === 'maintenance' || item.status === 'retired' || item.status === 'lost') {
    return { free: false, reason: item.status };
  }
  const clash = conflictsFor(loans, item.id, startsOn, dueOn, today, ignoreLoanId)[0];
  if (clash) return { free: false, reason: 'loan', loan: clash };
  // Someone has it without a loan, so there is no day on which it comes back.
  if (
    item.status === 'assigned' &&
    !loans.some((loan) => loan.assetId === item.id && loan.status === 'out')
  ) {
    return { free: false, reason: 'held' };
  }
  return { free: true };
}

/**
 * Free items that could stand in, for the same days. The same kind of thing comes first, then
 * what is on the shelf, then what people borrow most.
 */
export function similarFreeItems(
  data: Pick<DeskData, 'items' | 'loans' | 'today'>,
  assetId: string,
  startsOn: string,
  dueOn: string,
): Item[] {
  const wanted = data.items.find((item) => item.id === assetId);
  if (!wanted) return [];
  const kind = itemKind(wanted.category, wanted.name);
  const other = (item: Item) => (itemKind(item.category, item.name) === kind ? 0 : 1);
  const shelf = (item: Item) => (item.status === 'available' ? 0 : 1);
  const borrowed = (item: Item) => data.loans.filter((loan) => loan.assetId === item.id).length;
  return data.items
    .filter(
      (item) =>
        item.id !== assetId &&
        item.category === wanted.category &&
        item.condition !== 'damaged' &&
        item.condition !== 'unusable' &&
        availability(item, data.loans, startsOn, dueOn, data.today).free,
    )
    .sort(
      (a, b) =>
        other(a) - other(b) ||
        shelf(a) - shelf(b) ||
        borrowed(b) - borrowed(a) ||
        a.name.localeCompare(b.name),
    );
}

// Days and words

export interface DayColumn {
  day: string;
  /** "Mon", or "Today". */
  label: string;
  number: number;
  weekend: boolean;
  today: boolean;
  /** Set on the first column and on the first day of a month. */
  month: string | null;
}

const format = (options: Intl.DateTimeFormatOptions) => {
  const formatter = new Intl.DateTimeFormat('en-GB', { ...options, timeZone: 'UTC' });
  return (day: string) => formatter.format(new Date(`${day}T00:00:00Z`));
};
const weekdayShort = format({ weekday: 'short' });
const weekdayLong = format({ weekday: 'long' });
// en-GB shortens September to "Sept"; the rest of the Desk uses three letters.
const monthShort = (day: string) => monthLong(day).slice(0, 3);
const monthLong = format({ month: 'long' });
const dayNumber = (day: string) => Number(day.slice(8, 10));

export function weekday(day: string): string {
  return weekdayLong(day);
}

/** 0 for Monday to 6 for Sunday. */
function weekdayIndex(day: string): number {
  return (new Date(`${day}T00:00:00Z`).getUTCDay() + 6) % 7;
}

export function startOfWeek(day: string): string {
  return addDays(day, -weekdayIndex(day));
}

export function dayColumns(from: string, count: number, today: string): DayColumn[] {
  return Array.from({ length: count }, (_, i) => {
    const day = addDays(from, i);
    return {
      day,
      label: day === today ? 'Today' : weekdayShort(day),
      number: dayNumber(day),
      weekend: weekdayIndex(day) > 4,
      today: day === today,
      month: i === 0 || dayNumber(day) === 1 ? monthLong(day) : null,
    };
  });
}

/** "Tue 5 Jan", with the year when it is not the year of `today`. */
export function shortDay(day: string, today?: string): string {
  const year = today && day.slice(0, 4) !== today.slice(0, 4) ? ` ${day.slice(0, 4)}` : '';
  return `${weekdayShort(day)} ${dayNumber(day)} ${monthShort(day)}${year}`;
}

/** "Tuesday, 5 January", with the year when it is not the year of `today`. */
export function longDay(day: string, today?: string): string {
  const year = today && day.slice(0, 4) !== today.slice(0, 4) ? ` ${day.slice(0, 4)}` : '';
  return `${weekdayLong(day)}, ${dayNumber(day)} ${monthLong(day)}${year}`;
}

/** "Fri 8 Jan", "Tue 5 to Wed 6 Jan" or "Thu 31 Dec to Sat 2 Jan". */
export function rangeText(from: string, to: string): string {
  if (from === to) return shortDay(from);
  const start =
    from.slice(0, 7) === to.slice(0, 7)
      ? `${weekdayShort(from)} ${dayNumber(from)}`
      : shortDay(from);
  return `${start} to ${shortDay(to)}`;
}

/** "30 December to 12 January", for the line under a title. */
export function windowText(from: string, to: string): string {
  const start =
    from.slice(0, 7) === to.slice(0, 7)
      ? String(dayNumber(from))
      : `${dayNumber(from)} ${monthLong(from)}`;
  return `${start} to ${dayNumber(to)} ${monthLong(to)}`;
}

export function countDays(n: number): string {
  return n === 1 ? '1 day' : `${n} days`;
}

// The timeline

export interface Bar {
  loan: Loan;
  /** `late` is the tail of an overdue loan, from the day after it was due until today. */
  look: 'out' | 'late' | 'booked' | 'asked' | 'back';
  /** First and last column, counted from 0 and cut to the window. */
  from: number;
  to: number;
  startsBefore: boolean;
  endsAfter: boolean;
}

export interface Gap {
  from: number;
  to: number;
}

export interface TimelineRow {
  item: Item;
  bars: Bar[];
  gaps: Gap[];
}

const LOOK: Partial<Record<LoanStatus, Bar['look']>> = {
  asked: 'asked',
  approved: 'booked',
  ready: 'booked',
  out: 'out',
  back: 'back',
};

/** The bars of one loan inside the window: none, one, or two when it is late. */
export function barsFor(
  loan: Loan,
  from: string,
  count: number,
  today: string,
  timeZone: string,
): Bar[] {
  const look = LOOK[loan.status];
  if (!look) return [];
  const end = addDays(from, count - 1);
  const cut = (look: Bar['look'], start: string, stop: string): Bar[] =>
    start > stop || !overlaps(start, stop, from, end)
      ? []
      : [
          {
            loan,
            look,
            from: Math.max(0, daysBetween(from, start)),
            to: Math.min(count - 1, daysBetween(from, stop)),
            startsBefore: start < from,
            endsAfter: stop > end,
          },
        ];
  if (isLate(loan, today)) {
    return [
      ...cut('out', loan.startsOn, loan.dueOn),
      ...cut('late', addDays(loan.dueOn, 1), today),
    ];
  }
  // A returned loan kept its item until the day it really came back.
  const returned = returnedOn(loan, timeZone);
  const stop = returned && returned >= loan.startsOn ? returned : loan.dueOn;
  return cut(look, loan.startsOn, stop);
}

/** Runs of columns, from today on, in which nobody has or wants the item. */
export function freeGaps(
  bars: readonly Pick<Bar, 'from' | 'to'>[],
  from: string,
  count: number,
  today: string,
): Gap[] {
  const busy = Array.from({ length: count }, () => false);
  for (const bar of bars) busy.fill(true, bar.from, bar.to + 1);
  const gaps: Gap[] = [];
  let open: number | null = null;
  for (let i = Math.max(0, daysBetween(from, today)); i <= count; i++) {
    const free = i < count && !busy[i];
    if (free && open === null) open = i;
    if (!free && open !== null) {
      gaps.push({ from: open, to: i - 1 });
      open = null;
    }
  }
  return gaps;
}

export type LoanFilter = 'all' | 'week' | 'next';

/** "Due this week" includes what is late; "Coming up" is what has not started. */
export function matchesFilter(loan: Loan, filter: LoanFilter, today: string): boolean {
  if (filter === 'next') return ['asked', 'approved', 'ready'].includes(loan.status);
  if (filter === 'week') {
    return loan.status === 'out' && loan.dueOn <= addDays(startOfWeek(today), 6);
  }
  return true;
}

/** One row for each item with a loan in the window. Late items come first, then by next due day. */
export function timelineRows(
  data: Pick<DeskData, 'items' | 'loans' | 'today' | 'timeZone'>,
  from: string,
  count: number,
  filter: LoanFilter = 'all',
  search = '',
): TimelineRow[] {
  const words = search.trim().toLowerCase().split(/\s+/).filter(Boolean);
  const rows: { row: TimelineRow; order: string }[] = [];
  for (const item of data.items) {
    const text = `${item.name} ${item.tag ?? ''} ${item.category}`.toLowerCase();
    if (!words.every((word) => text.includes(word))) continue;
    const loans = data.loans.filter((loan) => loan.assetId === item.id);
    const bars = loans
      .flatMap((loan) => barsFor(loan, from, count, data.today, data.timeZone))
      .sort((a, b) => a.from - b.from);
    // While searching, an item without a loan is an answer too: it is free.
    if (bars.length === 0 && (words.length === 0 || filter !== 'all')) continue;
    if (filter !== 'all' && !bars.some((bar) => matchesFilter(bar.loan, filter, data.today))) {
      continue;
    }
    const late = loans.some((loan) => isLate(loan, data.today));
    const lendable = item.status === 'available' || loans.some((loan) => loan.status === 'out');
    const due = loans
      .filter((loan) => loan.status === 'out')
      .map((loan) => loan.dueOn)
      .sort()[0];
    const next = loans
      .filter((loan) => matchesFilter(loan, 'next', data.today))
      .map((loan) => loan.startsOn)
      .sort()[0];
    rows.push({
      row: { item, bars, gaps: lendable ? freeGaps(bars, from, count, data.today) : [] },
      order: late ? `0${due ?? ''}` : `1${due ?? next ?? NO_END}`,
    });
  }
  return rows
    .sort(
      (a, b) => a.order.localeCompare(b.order) || a.row.item.name.localeCompare(b.row.item.name),
    )
    .map(({ row }) => row);
}

/** Bars that share days are stacked, so that two requests for one day can both be read. */
export function stackBars(bars: readonly Bar[]): { bar: Bar; lane: number }[] {
  const ends: number[] = [];
  return [...bars]
    .sort((a, b) => a.from - b.from)
    .map((bar) => {
      const free = ends.findIndex((end) => end < bar.from);
      const lane = free === -1 ? ends.length : free;
      ends[lane] = bar.to;
      return { bar, lane };
    });
}

/** A later booking that a late loan puts at risk, if there is one. */
export function bookingAtRisk(loans: readonly Loan[], late: Loan, today: string): Loan | undefined {
  if (!isLate(late, today)) return undefined;
  return loans
    .filter(
      (loan) =>
        loan.assetId === late.assetId &&
        (loan.status === 'approved' || loan.status === 'ready') &&
        loan.dueOn >= today,
    )
    .sort((a, b) => a.startsOn.localeCompare(b.startsOn))[0];
}

// The board

export type BoardStatus = 'asked' | 'approved' | 'ready' | 'out' | 'back';
export const BOARD: readonly BoardStatus[] = ['asked', 'approved', 'ready', 'out', 'back'];
export const BOARD_LABEL: Record<BoardStatus, string> = {
  asked: 'Asked',
  approved: 'Approved',
  ready: 'Ready',
  out: 'Out',
  back: 'Back',
};
/** Returned loans leave the board after two weeks. They stay in the history. */
export const BACK_DAYS = 14;

export function boardColumns({
  loans,
  today,
  timeZone,
}: Pick<DeskData, 'loans' | 'today' | 'timeZone'>): { status: BoardStatus; loans: Loan[] }[] {
  const recent = addDays(today, -BACK_DAYS);
  return BOARD.map((status) => {
    const list = loans.filter(
      (loan) =>
        loan.status === status &&
        (status !== 'back' || (returnedOn(loan, timeZone) ?? loan.dueOn) >= recent),
    );
    list.sort((a, b) => {
      if (status === 'back') return (b.backAt ?? '').localeCompare(a.backAt ?? '');
      if (status === 'out') return a.dueOn.localeCompare(b.dueOn);
      return a.startsOn.localeCompare(b.startsOn) || a.createdAt.localeCompare(b.createdAt);
    });
    return { status, loans: list };
  });
}

/** The days to show while deciding: whole weeks from the Monday before, at most three. */
export function decisionDays(startsOn: string, dueOn: string, today: string): DayColumn[] {
  const monday = startOfWeek(startsOn);
  const weeks = Math.min(3, Math.floor(daysBetween(monday, dueOn) / 7) + 1);
  return dayColumns(monday, weeks * 7, today);
}

// People

/** How reliably this borrower's company (or they themselves) brought things back. */
export function returnRecord(
  data: Pick<DeskData, 'contacts' | 'loans' | 'timeZone'>,
  borrower: Borrower,
): { onTime: number; total: number } {
  const companyId = data.contacts.find((c) => c.id === borrower.contactId)?.companyId;
  const contacts = companyId
    ? data.contacts.filter((c) => c.companyId === companyId).map((c) => c.id)
    : [borrower.contactId];
  const past = data.loans.filter(
    (loan) =>
      loan.status === 'back' &&
      loan.backAt !== null &&
      (borrower.memberId
        ? loan.memberId === borrower.memberId
        : loan.contactId !== null && contacts.includes(loan.contactId)),
  );
  return {
    onTime: past.filter((loan) => (returnedOn(loan, data.timeZone) ?? '') <= loan.dueOn).length,
    total: past.length,
  };
}
