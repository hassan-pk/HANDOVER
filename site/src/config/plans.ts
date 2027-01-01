/**
 * The plans. This is the only file to change when prices are decided: fill in `monthly` and
 * `yearly` exactly as they should be read, for example '€12'. While a price is null the page says
 * that it is announced before launch; the monthly/yearly switch appears once all prices are there.
 *
 * The sizes are the ones the database enforces (private.plan_limit in supabase/migrations).
 */
export type Price = { monthly: string | null; yearly: string | null };

export type Plan = {
  id: 'free' | 'pro' | 'business' | 'enterprise';
  name: string;
  /** Infinity = no limit. */
  items: number;
  people: number;
  /** Plans without a price list say it in words. */
  price: Price | { words: string; note: string };
};

export const plans: readonly Plan[] = [
  {
    id: 'free',
    name: 'Free',
    items: 25,
    people: 3,
    price: { words: 'No cost', note: 'To try it with a few things' },
  },
  { id: 'pro', name: 'Pro', items: 250, people: 10, price: { monthly: '$28', yearly: null } },
  {
    id: 'business',
    name: 'Business',
    items: 5000,
    people: 250,
    price: { monthly: '$35', yearly: null },
  },
  {
    id: 'enterprise',
    name: 'Enterprise',
    items: Infinity,
    people: Infinity,
    price: { words: 'By arrangement', note: 'We agree it together' },
  },
];

/** What every plan has, and the one thing that Free does not. */
export const planFeatures: readonly { name: string; free: boolean; paid: boolean }[] = [
  { name: 'Signed handovers and PDF receipts', free: true, paid: true },
  { name: 'Full history of every item', free: true, paid: true },
  { name: 'Web dashboard, labels and reports', free: true, paid: true },
  { name: 'Your logo and colour on receipts', free: false, paid: true },
];
