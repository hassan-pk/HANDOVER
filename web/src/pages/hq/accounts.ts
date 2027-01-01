/** What the counts of an account say about it. Pure, so the page and the tests agree. */
import type { HqAccount, HqData, EarlyAccessRequest } from '../../desk/types';

export const STEPS = ['Signed up', 'Team in', 'Items added', 'First handover', 'Paying'] as const;
/** Days without any activity after which an account that is still setting up counts as stuck. */
export const STUCK_DAYS = 5;
const NEAR = 0.9;

export const PLAN_LABEL: Record<HqAccount['plan'], string> = {
  free: 'Free',
  pro: 'Pro',
  business: 'Business',
  enterprise: 'Enterprise',
};

/**
 * How far the account is, 1 to 5. Each step needs the one before, except that a handover or a paid
 * plan proves by itself that the setup is behind them.
 */
export function stepOf(a: HqAccount): number {
  if (a.plan !== 'free') return 5;
  if (a.handovers > 0) return 4;
  if (a.members < 2) return 1;
  return a.items > 0 ? 3 : 2;
}

export function quietDays(a: HqAccount, now: number): number {
  const last = Date.parse(a.lastActivityAt ?? a.createdAt);
  return Math.max(0, Math.floor((now - last) / 86_400_000));
}

/** Days without activity while setting up, or 0 when it is not stuck. */
export function stuckDays(a: HqAccount, now: number): number {
  const days = quietDays(a, now);
  return stepOf(a) < 4 && days >= STUCK_DAYS ? days : 0;
}

export function share(used: number, limit: number | null): number {
  return limit ? used / limit : 0;
}

/** The counts that are close to what the plan allows. */
export function nearLimits(a: HqAccount): ('people' | 'items')[] {
  const near: ('people' | 'items')[] = [];
  // A new account with two of three seats taken is not a sign of growth; an active one is.
  if (stepOf(a) >= 4 && share(a.members, a.memberLimit) >= NEAR) near.push('people');
  if (share(a.items, a.itemLimit) >= NEAR) near.push('items');
  return near;
}

export type Filter = 'all' | 'stuck' | 'near';

/** The accounts of a filter; who needs attention first, then how far they are. */
export function accountsFor(data: HqData, filter: Filter, now: number): HqAccount[] {
  return data.accounts
    .filter(
      (a) =>
        filter === 'all' || (filter === 'stuck' ? stuckDays(a, now) > 0 : nearLimits(a).length > 0),
    )
    .sort(
      (a, b) =>
        stuckDays(b, now) - stuckDays(a, now) ||
        stepOf(a) - stepOf(b) ||
        a.name.localeCompare(b.name),
    );
}

export function noteOf(a: HqAccount, now: number): string {
  const stuck = stuckDays(a, now);
  if (stuck) return `Stuck for ${stuck} days`;
  if (a.paymentProblem) return 'Payment problem';
  if (nearLimits(a).length) return `Near the ${PLAN_LABEL[a.plan]} limit`;
  return PLAN_LABEL[a.plan];
}

const NUMBERS = ['No', 'One', 'Two', 'Three', 'Four', 'Five', 'Six', 'Seven', 'Eight', 'Nine'];

export function spell(n: number): string {
  return NUMBERS[n] ?? String(n);
}

export function headline(data: HqData, now: number): string {
  if (data.accounts.length === 0) return 'No customers yet';
  const stuck = data.accounts.filter((a) => stuckDays(a, now) > 0).length;
  if (stuck === 0) return 'Nobody is stuck in setup';
  return stuck === 1
    ? 'One company is stuck in setup'
    : `${spell(stuck)} companies are stuck in setup`;
}

/** Why the account is where it is, and what would help, from nothing but its counts. */
export function adviceOf(a: HqAccount, now: number): string {
  if (a.paymentProblem) {
    return 'Their last payment did not go through. If they use Handover every week, a friendly note is usually enough.';
  }
  const near = nearLimits(a);
  const step = stepOf(a);
  if (near.length && a.itemLimit !== null && near.includes('items')) {
    const left = a.itemLimit - a.items;
    return left > 0
      ? `${spell(left)} more ${left === 1 ? 'item' : 'items'} and they reach the limit of the ${PLAN_LABEL[a.plan]} plan. Tell them before they hit it.`
      : `They have reached the item limit of the ${PLAN_LABEL[a.plan]} plan and can’t add more.`;
  }
  if (near.length && a.memberLimit !== null) {
    return `${a.members} of ${a.memberLimit} places are taken. They may need a bigger plan soon.`;
  }
  if (step === 1) {
    return a.items > 0
      ? 'One person added items but is still alone. Nobody else can accept a handover yet.'
      : 'One person signed up and is still alone. Nobody else can accept a handover yet.';
  }
  if (step === 2) {
    return 'They invited the team but have not added an item. Importing a list is the quickest way forward.';
  }
  if (step === 3) {
    return 'The team and the first items are in, but nothing has changed hands yet. A short walk through the first handover would help.';
  }
  const quiet = quietDays(a, now);
  return quiet >= 30
    ? `Nothing has happened for ${quiet} days. It may be worth asking how things are going.`
    : 'Steady use, nothing to do.';
}

/** Opens in the owner's own mail program; the console itself never sends anything. */
export function inviteMail(request: EarlyAccessRequest): string {
  const first = request.name.trim().split(/\s+/)[0] ?? request.name;
  const body = [
    `Hello ${first},`,
    '',
    `thank you for asking about Handover for ${request.company}. You can start now.`,
    '',
    'Reply to this email and I will help you with the first steps.',
  ].join('\n');
  return `mailto:${encodeURIComponent(request.email).replace('%40', '@')}?subject=${encodeURIComponent('Your early access to Handover')}&body=${encodeURIComponent(body)}`;
}
