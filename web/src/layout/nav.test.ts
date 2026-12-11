import { describe, expect, it } from 'vitest';
import { navItemsFor } from './nav';

describe('navigation gating', () => {
  it('shows reports, analytics and discrepancies to managers and above', () => {
    for (const role of ['owner', 'admin', 'manager'] as const) {
      expect(navItemsFor(role).map((i) => i.label)).toEqual([
        'Overview',
        'Assets',
        'Handovers',
        'Discrepancies',
        'Reports',
        'Analytics',
        'Team',
        'Settings',
      ]);
    }
  });

  it('hides manager-only pages from members but keeps their handovers', () => {
    expect(navItemsFor('member').map((i) => i.label)).toEqual([
      'Overview',
      'Assets',
      'Handovers',
      'Team',
      'Settings',
    ]);
  });
});
