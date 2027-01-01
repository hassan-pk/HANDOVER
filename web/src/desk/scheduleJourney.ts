/** Joiners and leavers: what has to come back, what is in the kit, and the words of the record. */
import type {
  Condition,
  DeskData,
  Item,
  Journey,
  KitItem,
  TakeBack,
  TakeBackReason,
} from './types';
import { longDay } from './schedule';

const byName = (a: Item, b: Item) =>
  a.name.localeCompare(b.name) || (a.tag ?? '').localeCompare(b.tag ?? '');

export function holdings(items: readonly Item[], memberId: string | null): Item[] {
  if (!memberId) return [];
  return items.filter((item) => item.holderMemberId === memberId).sort(byName);
}

export type LeaverItem =
  | { state: 'held'; item: Item }
  | { state: 'returned'; item: Item }
  | { state: 'taken'; item: Item; takeBack: TakeBack };

/**
 * What a leaver has to return: everything they hold, plus what already left their hands.
 *
 * The record knows who holds an item now and every take-back. A return signed in the app simply
 * ends the holding, so the page passes the ids it has seen with this person (`seenIds`) and the
 * row moves over instead of vanishing.
 */
export function leaverItems(
  data: Pick<DeskData, 'items' | 'takeBacks'>,
  journey: Pick<Journey, 'memberId'>,
  seenIds: readonly string[] = [],
): LeaverItem[] {
  const memberId = journey.memberId;
  if (!memberId) return [];
  const latest = new Map<string, TakeBack>();
  for (const takeBack of data.takeBacks) {
    if (takeBack.memberId !== memberId) continue;
    const known = latest.get(takeBack.assetId);
    if (!known || known.createdAt < takeBack.createdAt) latest.set(takeBack.assetId, takeBack);
  }
  const held: LeaverItem[] = holdings(data.items, memberId).map((item) => ({
    state: 'held',
    item,
  }));
  const heldIds = new Set(held.map(({ item }) => item.id));
  const gone: LeaverItem[] = [];
  for (const item of data.items) {
    if (heldIds.has(item.id)) continue;
    const takeBack = latest.get(item.id);
    if (takeBack) gone.push({ state: 'taken', item, takeBack });
    else if (seenIds.includes(item.id)) gone.push({ state: 'returned', item });
  }
  // By name whatever the state, so a row stays in its place when its item comes back.
  return [...held, ...gone].sort((a, b) => byName(a.item, b.item));
}

export type KitState = 'choose' | 'ready' | 'given' | 'taken' | 'unusable';

/** Where one thing of a kit stands. `taken` means that someone else has it. */
export function kitState(
  kitItem: Pick<KitItem, 'assetId'>,
  items: readonly Item[],
  memberId: string | null,
): KitState {
  const item = items.find((i) => i.id === kitItem.assetId);
  if (!item) return 'choose';
  if (memberId && item.holderMemberId === memberId) return 'given';
  if (item.status === 'available') return 'ready';
  return item.status === 'assigned' ? 'taken' : 'unusable';
}

export interface KitSummary {
  total: number;
  ready: number;
  given: number;
  /** Labels that still need an item, in the order of the kit. */
  missing: string[];
  complete: boolean;
}

export function kitSummary(
  journey: Pick<Journey, 'kit' | 'memberId'>,
  items: readonly Item[],
): KitSummary {
  const states = journey.kit.map((kitItem) => ({
    kitItem,
    state: kitState(kitItem, items, journey.memberId),
  }));
  const ready = states.filter(({ state }) => state === 'ready').length;
  const given = states.filter(({ state }) => state === 'given').length;
  return {
    total: states.length,
    ready,
    given,
    missing: states
      .filter(({ state }) => state !== 'ready' && state !== 'given')
      .map(({ kitItem }) => kitItem.label),
    complete: states.length > 0 && ready + given === states.length,
  };
}

/** Items that can go into a kit: on the shelf and not promised to another joiner. */
export function kitCandidates(
  data: Pick<DeskData, 'items' | 'journeys'>,
  search = '',
  keepAssetId: string | null = null,
): Item[] {
  const promised = new Set(
    data.journeys
      .filter((journey) => !journey.doneAt)
      .flatMap((journey) => journey.kit.map((kitItem) => kitItem.assetId)),
  );
  const words = search.trim().toLowerCase().split(/\s+/).filter(Boolean);
  return data.items.filter((item) => {
    if (item.id !== keepAssetId && (item.status !== 'available' || promised.has(item.id))) {
      return false;
    }
    const text = `${item.name} ${item.tag ?? ''} ${item.category}`.toLowerCase();
    return words.every((word) => text.includes(word));
  });
}

/** Open journeys by date, then the finished ones, the latest first. */
export function sortJourneys(journeys: readonly Journey[]): Journey[] {
  return [...journeys].sort((a, b) => {
    if (Boolean(a.doneAt) !== Boolean(b.doneAt)) return a.doneAt ? 1 : -1;
    return a.doneAt
      ? (b.doneAt ?? '').localeCompare(a.doneAt)
      : a.onDate.localeCompare(b.onDate) || a.personName.localeCompare(b.personName);
  });
}

export const TAKE_BACK_REASONS: readonly { value: TakeBackReason; label: string; says: string }[] =
  [
    {
      value: 'left',
      label: 'They left without returning it',
      says: 'They left without returning it.',
    },
    { value: 'lost', label: 'It is lost', says: '' },
    { value: 'unreachable', label: 'They can’t be reached', says: 'They could not be reached.' },
    { value: 'refused', label: 'They refused to sign', says: 'They refused to sign.' },
    { value: 'other', label: 'Something else', says: '' },
  ];

/** The sentence a take-back leaves in the record, shown before it is written. */
export function takeBackText(details: {
  managerName: string;
  holderName: string;
  item: Pick<Item, 'name' | 'tag'>;
  reason: TakeBackReason;
  note: string;
  condition: Condition | null;
  on: string;
}): string {
  const { managerName, holderName, item, reason, note, condition, on } = details;
  const what = item.tag ? `${item.name}, ${item.tag},` : item.name;
  const day = longDay(on).replace(/^\w+, /, '');
  const lost = reason === 'lost';
  const parts = [
    `${managerName} ${lost ? `marked ${what} as lost` : `took back ${what}`} on ${day} ${on.slice(0, 4)}.`,
    TAKE_BACK_REASONS.find((r) => r.value === reason)?.says ?? '',
    !lost && condition ? `Condition: ${condition}.` : '',
    `${holderName} did not sign.`,
    note.trim() ? `Note: ${note.trim()}` : '',
  ];
  return parts.filter(Boolean).join(' ');
}
