import { describe, expect, it } from 'vitest';
import { demoData } from './demoData';
import {
  comingBack,
  comingBackNote,
  dayWord,
  directory,
  isDueSoon,
  itemPlaces,
  list,
  matches,
  pastLoans,
  reliability,
  tasks,
  timeline,
  todayTitle,
} from './derive';
import type { DeskData } from './types';

const klein = ['petra', 'tim'];

describe('tasks', () => {
  it('finds the five things of the sample, the most urgent first', () => {
    const found = tasks(demoData());
    expect(found.map((t) => t.kind)).toEqual(['late', 'ask', 'leaver', 'joiner', 'case']);
    expect(found.map((t) => t.title)).toEqual([
      'Klein Elektro is 3 days late',
      'Daniel Meyer asks for the Canon EOS R6',
      'Jonas Weber leaves on Friday',
      'Mia Krüger starts next Monday',
      'The iPad arrived without its sleeve',
    ]);
    expect(todayTitle(found.length)).toBe('Five things need you');
  });

  it('says who needs the late item and how reliable the borrower is', () => {
    const [late] = tasks(demoData());
    expect(late?.body).toBe(
      'Daniel Meyer needs it on Thursday. Klein Elektro has returned 6 of 7 loans on time.',
    );
  });

  it('keeps several requests for one item together and mentions the others', () => {
    const ask = tasks(demoData()).filter((t) => t.kind === 'ask');
    expect(ask).toHaveLength(1);
    expect(ask[0]?.body).toContain('Omar Said also asks for it.');
  });

  it('warns when the item is taken on the asked days', () => {
    const data = demoData();
    data.loans = data.loans.filter((l) => !(l.status === 'asked' && l.memberId === 'daniel'));
    const ask = tasks(data).find((t) => t.kind === 'ask');
    expect(ask?.head).toBe('The Canon EOS R6 is taken on those days');
    expect(ask?.body).toContain('Lena Fischer');
  });

  it('drops a leaver without items and a joiner whose kit is ready', () => {
    const data = demoData();
    for (const item of data.items) if (item.holderMemberId === 'jonas') item.holderMemberId = null;
    const phone = data.items.find((i) => i.tag === 'PHN-0009');
    for (const kit of data.journeys.flatMap((j) => j.kit)) kit.assetId ??= phone?.id ?? null;
    expect(tasks(data).map((t) => t.kind)).toEqual(['late', 'ask', 'case']);
  });

  it('puts someone who left with items before everything that still has time', () => {
    const data = demoData();
    const jonas = data.journeys.find((j) => j.memberId === 'jonas');
    if (jonas) jonas.onDate = '2026-12-20';
    const [first] = tasks(data);
    expect(first).toMatchObject({ kind: 'leaver', title: 'Jonas Weber has left', tone: 'late' });
  });

  it('is empty for an empty organization', () => {
    expect(tasks(demoData('empty'))).toEqual([]);
    expect(todayTitle(0)).toBe('Nothing needs you today');
    expect(todayTitle(12)).toBe('12 things need you');
  });
});

describe('the week', () => {
  it('counts loans and what a leaver brings on the last day', () => {
    expect(comingBack(demoData()).map((d) => d.count)).toEqual([2, 1, 0, 3, 4]);
    expect(comingBackNote(demoData())).toBe('Friday is Jonas Weber’s last day: 4 items.');
  });

  it('counts an item on loan to a leaver once', () => {
    const data = demoData();
    const item = data.items.find((i) => i.tag === 'PHN-0006');
    const like = data.loans.find((l) => l.memberId === 'daniel' && l.status === 'out');
    if (!item || !like) throw new Error('sample changed');
    data.loans.push({ ...like, id: 'x', assetId: item.id, memberId: 'jonas', dueOn: '2027-01-08' });
    expect(comingBack(data).at(-1)?.count).toBe(4);
  });

  it('shows a weekend day only when something is due', () => {
    const data: DeskData = { ...demoData(), today: '2027-01-08' };
    expect(comingBack(data).map((d) => d.day)).toEqual([
      '2027-01-08',
      '2027-01-11',
      '2027-01-12',
      '2027-01-13',
      '2027-01-14',
    ]);
    const open = data.loans.find((l) => l.status === 'out');
    if (open) open.dueOn = '2027-01-09';
    expect(comingBack(data).map((d) => d.day)).toContain('2027-01-09');
  });
});

describe('places', () => {
  it('adds up to all items, without retired ones', () => {
    const data = demoData();
    const counts = () => itemPlaces(data).places.map((p) => [p.key, p.count]);
    expect(itemPlaces(data).total).toBe(48);
    expect(counts()).toEqual([
      ['stock', 26],
      ['staff', 11],
      ['contractor', 4],
      ['client', 3],
      ['repair', 4],
    ]);
    const ladder = data.items.find((i) => i.tag === 'TL-0024');
    if (ladder) ladder.status = 'retired';
    expect(itemPlaces(data).total).toBe(47);
  });
});

describe('directory', () => {
  const rows = directory(demoData());
  const row = (name: string) => rows.find((r) => r.name === name);

  it('starts with who is late', () => {
    expect(rows[0]).toMatchObject({ name: 'Klein Elektro', last: 'Today, call' });
    expect(rows[0]?.due).toMatchObject({ text: '3 days late', tone: 'late' });
    expect(rows[0]?.holding.map((h) => [h.item.name, h.back])).toEqual([
      ['Hilti TE 30', '3 days late'],
      ['Laser level', 'Back Thu 7 Jan'],
    ]);
  });

  it('describes leavers, joiners and workshops', () => {
    expect(row('Jonas Weber')).toMatchObject({
      role: 'Technician, last day Fri 8 Jan',
      note: 'Everything has to come back by Friday, 8 January.',
    });
    expect(row('Mia Krüger')?.note).toContain('Still to choose: phone.');
    expect(row('Autohaus Lindner')?.due.text).toBe('In repair');
  });

  it('finds people by what they hold', () => {
    const found = rows.filter((r) => matches(r.search, 'tl-0007'));
    expect(found.map((r) => r.name)).toEqual(['Klein Elektro']);
    expect(rows.filter(isDueSoon)).toHaveLength(5);
  });

  it('leaves out archived companies and erased people', () => {
    const data = demoData();
    data.contacts.push({
      id: 'x',
      companyId: null,
      name: 'Former contact',
      title: null,
      email: null,
      phone: null,
    });
    const supplier = data.companies.find((c) => c.id === 'baer-werkzeug');
    if (supplier) supplier.archivedAt = '2027-01-01T00:00:00Z';
    const names = directory(data).map((r) => r.name);
    expect(names).not.toContain('Former contact');
    expect(names).not.toContain('Bär Werkzeugservice');
  });
});

describe('the history with someone', () => {
  it('mixes entries, loans and what was due, the newest first', () => {
    const events = timeline(demoData(), klein, 'klein-elektro');
    expect(events.slice(0, 5).map((e) => e.title)).toEqual([
      'Daniel spoke to Tim',
      'Hilti TE 30 was due back',
      'Laser level lent to Klein Elektro',
      'Hilti TE 30 lent to Klein Elektro',
      'Petra asked for the drill',
    ]);
    expect(events.at(-1)).toMatchObject({ kind: 'deal', tag: { text: 'Valid to Mon 1 Mar' } });
  });

  it('does not call a take-back signed', () => {
    const data = demoData();
    data.takeBacks.push({
      id: 't',
      assetId: 'item-key-0005',
      memberId: 'jonas',
      reason: 'left',
      note: 'Left without returning it.',
      condition: null,
      createdByMemberId: 'sara',
      createdAt: '2027-01-04T10:00:00Z',
    });
    expect(timeline(data, ['jonas'])[0]?.tag?.text).toBe('Not signed by the holder');
  });

  it('sums up how reliably items come back', () => {
    const data = demoData();
    const record = reliability(pastLoans(data, klein), data.today);
    expect(record).toMatchObject({ title: 'Nearly always on time', onTime: 6, total: 7 });
    expect(record?.text).toContain('One was 2 days late');
    expect(reliability([], data.today)).toBeNull();
  });
});

describe('words', () => {
  it('names near days and lists', () => {
    expect(dayWord('2027-01-04', '2027-01-04')).toBe('Today');
    expect(dayWord('2027-01-03', '2027-01-04')).toBe('Yesterday');
    expect(dayWord('2026-12-31', '2027-01-04')).toBe('Thu 31 Dec');
    expect(dayWord('2026-03-02', '2027-01-04')).toBe('Mon 2 Mar 2026');
    expect(list(['a'])).toBe('a');
    expect(list(['a', 'b', 'c'])).toBe('a, b and c');
  });
});
