import { partyOf } from '../people';
import {
  daysLate,
  isLate,
  longDay,
  rangeText,
  returnedOn,
  shortDay,
  type Availability,
} from '../schedule';
import type { Condition, DeskData, Item, Loan } from '../types';

export const itemOf = (data: DeskData, assetId: string): Item | undefined =>
  data.items.find((item) => item.id === assetId);

/** The line of a loan that says when: "3 days late", "Back Thu 7 Jan", "Tue 5 to Wed 6 Jan". */
export function loanWhen(
  loan: Loan,
  { today, timeZone }: Pick<DeskData, 'today' | 'timeZone'>,
): string {
  const late = daysLate(loan, today);
  if (late > 0) return late === 1 ? '1 day late' : `${late} days late`;
  switch (loan.status) {
    case 'out':
      return loan.dueOn === today ? 'Back today' : `Back ${shortDay(loan.dueOn, today)}`;
    case 'back':
      return `Returned ${shortDay(returnedOn(loan, timeZone) ?? loan.dueOn, today)}`;
    case 'ready':
      return loan.startsOn === today
        ? 'Pick-up today'
        : `Pick-up ${shortDay(loan.startsOn, today)}`;
    default:
      return rangeText(loan.startsOn, loan.dueOn);
  }
}

/** What stands in the way of a loan, as a sentence. */
export function blockedText(
  data: DeskData,
  item: Item,
  state: Extract<Availability, { free: false }>,
): string {
  switch (state.reason) {
    case 'loan': {
      const who = partyOf(data, state.loan).name;
      if (isLate(state.loan, data.today)) return `${who} has not brought it back yet`;
      if (state.loan.status === 'out') {
        return `${who} has it until ${longDay(state.loan.dueOn, data.today)}`;
      }
      return `${who} has it booked, ${rangeText(state.loan.startsOn, state.loan.dueOn)}`;
    }
    case 'held': {
      const held = item.holderMemberId ?? item.holderContactId;
      const who = held
        ? partyOf(data, { memberId: item.holderMemberId, contactId: item.holderContactId }).name
        : 'Someone';
      return `${who} has it, with no day to bring it back`;
    }
    case 'maintenance':
      return 'It is in repair';
    case 'retired':
      return 'It is no longer in use';
    case 'lost':
      return 'It is lost';
  }
}

/** What a return leads to. The server takes a damaged item out of stock (docs/api/desk.md). */
export function returnText(name: string, condition: Condition | null): string {
  return condition === 'damaged' || condition === 'unusable'
    ? `${name} is back, and out of stock until it is repaired`
    : `${name} is back in stock`;
}

/** Where an item is, in a few words. */
export function whereText(data: DeskData, item: Item): string {
  switch (item.status) {
    case 'available':
      return item.locationName ? `In stock, ${item.locationName}` : 'In stock';
    case 'assigned':
      return `With ${partyOf(data, { memberId: item.holderMemberId, contactId: item.holderContactId }).name}`;
    case 'maintenance':
      return 'In repair';
    case 'retired':
      return 'No longer in use';
    case 'lost':
      return 'Lost';
  }
}
