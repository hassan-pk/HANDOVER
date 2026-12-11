import type { IconName } from '../components/Icon';
import type { MemberRole } from '../lib/database.types';
import { hasRoleAtLeast } from '../lib/roles';

export type NavItem = {
  to: string;
  label: string;
  icon: IconName;
  end?: boolean;
  min?: MemberRole;
};

export const NAV: readonly NavItem[] = [
  { to: '/', label: 'Overview', icon: 'overview', end: true },
  { to: '/assets', label: 'Assets', icon: 'assets' },
  { to: '/handovers', label: 'Handovers', icon: 'handover' },
  { to: '/discrepancies', label: 'Discrepancies', icon: 'alert', min: 'manager' },
  { to: '/reports', label: 'Reports', icon: 'report', min: 'manager' },
  { to: '/analytics', label: 'Analytics', icon: 'chart', min: 'manager' },
  { to: '/team', label: 'Team', icon: 'team' },
  { to: '/settings', label: 'Settings', icon: 'settings' },
];

/** Manager-only pages are hidden from members; their routes are guarded as well. */
export function navItemsFor(role: MemberRole): NavItem[] {
  return NAV.filter((item) => !item.min || hasRoleAtLeast(role, item.min));
}
