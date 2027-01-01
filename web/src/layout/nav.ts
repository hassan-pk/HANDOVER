import type { GlyphName } from '../desk/ui/Glyph';
import type { MemberRole } from '../lib/database.types';
import { hasRoleAtLeast } from '../lib/roles';

export type NavItem = {
  to: string;
  label: string;
  icon: GlyphName;
  min?: MemberRole;
  /** Shorter, for the bar at the bottom of a phone. */
  short?: string;
  /** Pages shown as tabs above the content; the main link stays marked on all of them. */
  tabs?: readonly { to: string; label: string; min?: MemberRole }[];
};

export const NAV: readonly NavItem[] = [
  { to: '/', label: 'Today', icon: 'today' },
  {
    to: '/people',
    label: 'People and companies',
    short: 'People',
    icon: 'people',
    min: 'manager',
  },
  { to: '/requests', label: 'Requests', icon: 'requests' },
  { to: '/loans', label: 'Loans', icon: 'loans', min: 'manager' },
  { to: '/journeys', label: 'Joiners and leavers', icon: 'journeys', min: 'manager' },
  { to: '/repairs', label: 'Repairs and problems', icon: 'repairs', min: 'manager' },
  {
    to: '/items',
    label: 'Items',
    icon: 'items',
    tabs: [
      { to: '/items', label: 'All items' },
      { to: '/handovers', label: 'Handovers' },
      { to: '/labels', label: 'Labels', min: 'manager' },
    ],
  },
  {
    to: '/reports',
    label: 'Reports',
    icon: 'reports',
    min: 'manager',
    tabs: [
      { to: '/reports', label: 'Reports' },
      { to: '/analytics', label: 'Analytics' },
      { to: '/overview', label: 'Activity' },
      { to: '/discrepancies', label: 'Reported problems' },
    ],
  },
];

/** In the menu behind the name, because they are needed now and then. */
export const ACCOUNT_NAV: readonly NavItem[] = [
  { to: '/team', label: 'Team', icon: 'team' },
  { to: '/settings', label: 'Organization settings', icon: 'settings' },
  { to: '/account', label: 'Your account', icon: 'account' },
];

/** Manager-only pages are hidden from members; their routes are guarded as well. */
export function navItemsFor(role: MemberRole): NavItem[] {
  const allowed = (entry: { min?: MemberRole }) => !entry.min || hasRoleAtLeast(role, entry.min);
  return NAV.filter(allowed).map((item) =>
    item.tabs ? { ...item, tabs: item.tabs.filter(allowed) } : item,
  );
}

const within = (path: string, to: string) =>
  to === '/' ? path === '/' : path === to || path.startsWith(`${to}/`);

/** The main link and the tab that belong to an address. */
export function locate(items: readonly NavItem[], path: string) {
  for (const item of items) {
    const tab = item.tabs?.find((t) => within(path, t.to));
    if (tab || within(path, item.to)) return { item, tab };
  }
  return null;
}
