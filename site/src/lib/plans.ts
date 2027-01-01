import type { Plan, Price } from '../config/plans';

export const formatCount = (n: number) => (n === Infinity ? 'No limit' : n.toLocaleString('en-US'));

export function isListed(price: Plan['price']): price is Price {
  return 'monthly' in price;
}

/** The switch between monthly and yearly is only honest when every listed plan has both prices. */
export function hasAllPrices(plans: readonly Plan[]): boolean {
  const listed = plans.map((p) => p.price).filter(isListed);
  return listed.length > 0 && listed.every((p) => p.monthly !== null && p.yearly !== null);
}

export type Fit = { plan: Plan; why: string };

/** The smallest plan that holds this many items and people, and why the one below does not. */
export function fitPlan(plans: readonly Plan[], items: number, people: number): Fit | null {
  const at = plans.findIndex((p) => items <= p.items && people <= p.people);
  const plan = plans[at];
  if (!plan) return null;
  const below = plans[at - 1];
  if (!below) {
    return {
      plan,
      why: `Up to ${formatCount(plan.items)} items and ${formatCount(plan.people)} people cost nothing.`,
    };
  }
  const reasons = [
    items > below.items &&
      `${formatCount(items)} items are more than ${below.name} holds (${formatCount(below.items)})`,
    people > below.people &&
      `${formatCount(people)} people are more than ${below.name} holds (${formatCount(below.people)})`,
  ].filter((r) => r !== false);
  return { plan, why: `${reasons.join(', and ')}.` };
}

/** Reads what was typed into a number field. null = nothing usable yet. */
export function readCount(text: string, min: number): number | null {
  if (text.trim() === '') return null;
  const n = Math.floor(Number(text));
  return Number.isFinite(n) && n >= min ? n : null;
}
