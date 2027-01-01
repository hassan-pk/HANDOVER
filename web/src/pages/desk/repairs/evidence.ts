import { partyOf } from '../../../desk/people';
import { longDay, shortDay } from '../../../desk/schedule';
import { localTime, money } from '../../../desk/scheduleMessages';
import type { Case, CaseDecision, DeskData } from '../../../desk/types';

export const DECISIONS: readonly { value: CaseDecision; title: string; says: string }[] = [
  { value: 'repair', title: 'Repair it', says: 'It stays out of use until it is back' },
  { value: 'claim', title: 'Use warranty or insurance', says: 'Someone else pays, often slower' },
  { value: 'replace', title: 'Replace it', says: 'A new one takes its place' },
  { value: 'keep', title: 'Keep using it', says: 'Recorded as it is' },
  { value: 'settled', title: 'Settled with the person', says: 'You agreed on it together' },
];

/** Where a case stands, in a few words. */
export function caseState(item: Case, today: string): string {
  if (item.status === 'closed') return 'Closed';
  if (item.status === 'open' || !item.decision) return 'Needs a decision';
  const until = item.dueOn ? ` until ${shortDay(item.dueOn, today)}` : '';
  return {
    repair: `In repair${until}`,
    claim: `Claim running${until}`,
    replace: `Being replaced${until}`,
    keep: 'Stays in use',
    settled: 'Settled',
  }[item.decision];
}

export interface Evidence {
  id: string;
  /** Whose initials stand next to it; null for the office. */
  who: string | null;
  title: string;
  detail: string;
  at: string;
}

/** What the record says around a case: who had the item, who signed, what was reported. */
export function evidence(data: DeskData, item: Case): Evidence[] {
  const day = (iso: string) => longDay(localTime(iso, data.timeZone).day, data.today);
  const list: Evidence[] = [];

  // The last loan that began before the problem was written down.
  const loan = data.loans
    .filter((l) => l.assetId === item.assetId && l.outAt !== null && l.outAt <= item.openedAt)
    .sort((a, b) => (b.outAt ?? '').localeCompare(a.outAt ?? ''))[0];
  if (loan?.outAt) {
    const who = partyOf(data, loan);
    const signed = (kind: 'out' | 'back') =>
      data.signatures.find((s) => s.loanId === loan.id && s.kind === kind)?.signedName;
    const proof = (kind: 'out' | 'back') => {
      const name = signed(kind);
      if (name) return `, signed by ${name}`;
      return loan.memberId ? ', both signed in the app' : '';
    };
    list.push({
      id: 'out',
      at: loan.outAt,
      who: who.name,
      title: `${who.name} got it${loan.conditionOut ? `, condition ${loan.conditionOut}` : ''}`,
      detail: `${day(loan.outAt)}${proof('out')}`,
    });
    if (loan.backAt) {
      list.push({
        id: 'back',
        at: loan.backAt,
        who: who.name,
        title: `It came back${loan.conditionBack ? `, condition ${loan.conditionBack}` : ''}`,
        detail: `${day(loan.backAt)}${proof('back')}${loan.note ? `. ${loan.note}` : ''}`,
      });
    }
  }
  const asset = data.items.find((i) => i.id === item.assetId);
  if (asset?.heldSince && asset.holderMemberId) {
    const holder = partyOf(data, { memberId: asset.holderMemberId, contactId: null });
    list.push({
      id: 'holder',
      at: asset.heldSince,
      who: holder.name,
      title: `${holder.name} has it now`,
      detail: `Since ${day(asset.heldSince)}, both signed in the app`,
    });
  }
  for (const takeBack of data.takeBacks.filter((t) => t.assetId === item.assetId)) {
    const holder = partyOf(data, { memberId: takeBack.memberId, contactId: null });
    list.push({
      id: takeBack.id,
      at: takeBack.createdAt,
      who: holder.name,
      title: `Taken back without ${holder.name}`,
      detail: `${day(takeBack.createdAt)}. ${takeBack.note}`,
    });
  }
  list.push({
    id: 'opened',
    at: item.openedAt,
    who: null,
    title: item.discrepancyId ? 'Reported when it changed hands' : 'The problem was written down',
    detail: day(item.openedAt),
  });
  return list.sort((a, b) => a.at.localeCompare(b.at));
}

/** What the item has cost in cases so far, one amount for each currency. */
export function spentText(cases: readonly Case[], assetId: string): string {
  const sums = new Map<string, number>();
  for (const c of cases) {
    if (c.assetId !== assetId || !c.costCents || c.status === 'open') continue;
    sums.set(c.currency, (sums.get(c.currency) ?? 0) + c.costCents);
  }
  return sums.size === 0
    ? 'Nothing yet'
    : [...sums].map(([currency, cents]) => money(cents, currency)).join(' and ');
}

export function warrantyText(until: string | null, today: string): string {
  if (!until) return 'Not recorded';
  const date = longDay(until, today).replace(/^\w+, /, '');
  const year = until.slice(0, 4) === today.slice(0, 4) ? ` ${until.slice(0, 4)}` : '';
  return `${until >= today ? 'Until' : 'Ended on'} ${date}${year}`;
}
