import {
  kitCandidates,
  kitState,
  kitSummary,
  leaverItems,
  sortJourneys,
  takeBackText,
} from './scheduleJourney';
import type { Item, Journey, TakeBack } from './types';

const item = (id: string, over: Partial<Item> = {}): Item => ({
  id,
  name: id,
  tag: null,
  category: 'Phones',
  status: 'available',
  condition: 'good',
  locationName: null,
  holderMemberId: null,
  holderContactId: null,
  heldSince: null,
  warrantyUntil: null,
  ...over,
});
const takeBack = (assetId: string, memberId = 'jonas'): TakeBack => ({
  id: `t-${assetId}`,
  assetId,
  memberId,
  reason: 'left',
  note: 'n',
  condition: 'good',
  createdByMemberId: 'sara',
  createdAt: '2027-01-04T10:00:00Z',
});
const journey = (over: Partial<Journey> = {}): Journey => ({
  id: 'j',
  kind: 'leaver',
  memberId: 'jonas',
  personName: 'Jonas Weber',
  onDate: '2027-01-08',
  place: null,
  meetingAt: null,
  doneAt: null,
  kit: [],
  ...over,
});

describe('leaverItems', () => {
  const held = { status: 'assigned' as const, holderMemberId: 'jonas' };
  const items = [item('laptop', held), item('phone'), item('key'), item('other')];

  it('lists what is held, what was taken back and what was seen going back', () => {
    const list = leaverItems({ items, takeBacks: [takeBack('key')] }, journey(), [
      'laptop',
      'phone',
      'key',
    ]);
    expect(list.map((l) => [l.item.id, l.state])).toEqual([
      ['key', 'taken'],
      ['laptop', 'held'],
      ['phone', 'returned'],
    ]);
  });

  it('shows an item as held again when it was handed out after a take-back', () => {
    const list = leaverItems({ items, takeBacks: [takeBack('laptop')] }, journey());
    expect(list).toHaveLength(1);
    expect(list[0]?.state).toBe('held');
  });

  it('keeps take-backs from other people out, and needs a linked person', () => {
    expect(leaverItems({ items, takeBacks: [takeBack('key', 'mia')] }, journey())).toHaveLength(1);
    expect(leaverItems({ items, takeBacks: [] }, journey({ memberId: null }))).toEqual([]);
  });
});

describe('kit', () => {
  const items = [
    item('laptop'),
    item('card', { status: 'assigned', holderMemberId: 'mia' }),
    item('gone', { status: 'assigned', holderMemberId: 'omar' }),
    item('broken', { status: 'maintenance' }),
  ];
  const kit = (...ids: (string | null)[]) =>
    ids.map((assetId, i) => ({ id: String(i), label: assetId ?? 'Phone', assetId }));

  it('knows where each thing stands', () => {
    const state = (assetId: string | null) => kitState({ assetId }, items, 'mia');
    expect([state(null), state('laptop'), state('card'), state('gone'), state('broken')]).toEqual([
      'choose',
      'ready',
      'given',
      'taken',
      'unusable',
    ]);
  });

  it('is complete only when everything is ready or given', () => {
    const mia = { memberId: 'mia', kit: kit('laptop', 'card', null) };
    expect(kitSummary(mia, items)).toEqual({
      total: 3,
      ready: 1,
      given: 1,
      missing: ['Phone'],
      complete: false,
    });
    expect(kitSummary({ memberId: 'mia', kit: kit('laptop', 'card') }, items).complete).toBe(true);
    expect(kitSummary({ memberId: 'mia', kit: [] }, items).complete).toBe(false);
  });

  it('offers only items on the shelf that no other joiner was promised', () => {
    const shelf = [item('a'), item('b'), item('c', { status: 'lost' })];
    const journeys = [journey({ kind: 'joiner', kit: kit('a') })];
    expect(kitCandidates({ items: shelf, journeys }).map((i) => i.id)).toEqual(['b']);
    expect(kitCandidates({ items: shelf, journeys }, '', 'a').map((i) => i.id)).toEqual(['a', 'b']);
    expect(kitCandidates({ items: shelf, journeys }, 'phones b').map((i) => i.id)).toEqual(['b']);
  });
});

it('sorts open journeys by date and finished ones last', () => {
  const list = [
    journey({ id: 'done', doneAt: '2026-12-01T00:00:00Z' }),
    journey({ id: 'later', onDate: '2027-02-01' }),
    journey({ id: 'soon' }),
  ];
  expect(sortJourneys(list).map((j) => j.id)).toEqual(['soon', 'later', 'done']);
});

describe('takeBackText', () => {
  const base = {
    managerName: 'Sara Haddad',
    holderName: 'Jonas Weber',
    item: { name: 'Key', tag: 'KEY-0008' },
    note: ' Called twice. ',
    condition: 'good' as const,
    on: '2027-01-04',
  };
  it('says who did it, why, and that the holder did not sign', () => {
    expect(takeBackText({ ...base, reason: 'left' })).toBe(
      'Sara Haddad took back Key, KEY-0008, on 4 January 2027. They left without returning it. Condition: good. Jonas Weber did not sign. Note: Called twice.',
    );
    expect(takeBackText({ ...base, reason: 'lost', note: '' })).toBe(
      'Sara Haddad marked Key, KEY-0008, as lost on 4 January 2027. Jonas Weber did not sign.',
    );
  });
});
