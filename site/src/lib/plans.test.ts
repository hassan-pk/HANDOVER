import { describe, expect, it } from 'vitest';
import { plans, type Plan } from '../config/plans';
import { fitPlan, hasAllPrices, readCount } from './plans';

describe('fitPlan', () => {
  it('picks the smallest plan that holds both numbers', () => {
    expect(fitPlan(plans, 25, 3)?.plan.id).toBe('free');
    expect(fitPlan(plans, 26, 3)?.plan.id).toBe('pro');
    expect(fitPlan(plans, 5, 11)?.plan.id).toBe('business');
    expect(fitPlan(plans, 5001, 1)?.plan.id).toBe('enterprise');
  });

  it('names only the limits that are really passed', () => {
    expect(fitPlan(plans, 48, 9)?.why).toBe(
      '48 items are more than Free holds (25), and 9 people are more than Free holds (3).',
    );
    expect(fitPlan(plans, 48, 2)?.why).toBe('48 items are more than Free holds (25).');
  });
});

describe('hasAllPrices', () => {
  const priced = (monthly: string | null, yearly: string | null): Plan[] => [
    { id: 'free', name: 'Free', items: 1, people: 1, price: { words: 'No cost', note: '' } },
    { id: 'pro', name: 'Pro', items: 2, people: 2, price: { monthly, yearly } },
  ];
  it('needs both prices of every listed plan', () => {
    expect(hasAllPrices(priced(null, null))).toBe(false);
    expect(hasAllPrices(priced('€1', null))).toBe(false);
    expect(hasAllPrices(priced('€1', '€10'))).toBe(true);
  });
});

describe('readCount', () => {
  it('refuses what is not a usable number', () => {
    expect(readCount('', 0)).toBeNull();
    expect(readCount('-3', 0)).toBeNull();
    expect(readCount('0', 1)).toBeNull();
    expect(readCount('12.7', 0)).toBe(12);
  });
});
