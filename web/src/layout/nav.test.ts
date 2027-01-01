import { describe, expect, it } from 'vitest';
import { locate, navItemsFor } from './nav';

describe('navigation', () => {
  it('shows managers and above the whole Desk, in the approved order', () => {
    for (const role of ['owner', 'admin', 'manager'] as const) {
      expect(navItemsFor(role).map((i) => i.label)).toEqual([
        'Today',
        'People and companies',
        'Requests',
        'Loans',
        'Joiners and leavers',
        'Repairs and problems',
        'Items',
        'Reports',
      ]);
    }
  });

  it('leaves members their own items, requests and handovers', () => {
    const items = navItemsFor('member');
    expect(items.map((i) => i.label)).toEqual(['Today', 'Requests', 'Items']);
    expect(items[2]?.tabs?.map((t) => t.label)).toEqual(['All items', 'Handovers']);
  });

  it('marks the main link for pages inside it', () => {
    const items = navItemsFor('owner');
    const at = (path: string) => {
      const found = locate(items, path);
      return [found?.item.label, found?.tab?.label];
    };
    expect(at('/')).toEqual(['Today', undefined]);
    expect(at('/people/company/1')).toEqual(['People and companies', undefined]);
    expect(at('/items/new')).toEqual(['Items', 'All items']);
    expect(at('/handovers/1')).toEqual(['Items', 'Handovers']);
    expect(at('/reports/assets')).toEqual(['Reports', 'Reports']);
    expect(at('/discrepancies')).toEqual(['Reports', 'Reported problems']);
    expect(locate(items, '/account')).toBeNull();
  });
});
