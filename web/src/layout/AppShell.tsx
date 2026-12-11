import { Suspense, useEffect, useRef, useState } from 'react';
import { NavLink, Outlet, useLocation } from 'react-router';
import { useAuth } from '../auth/AuthContext';
import { useOrg } from '../org/OrgContext';
import { can, hasRoleAtLeast } from '../lib/roles';
import type { MemberRole } from '../lib/database.types';
import { Icon, type IconName } from '../components/Icon';
import { Logo } from '../components/Logo';
import { RoleBadge } from '../components/Badge';
import { Spinner } from '../components/Spinner';
import { Alert } from '../components/Alert';
import { UserMenu } from './UserMenu';

const NAV: { to: string; label: string; icon: IconName; end?: boolean; min?: MemberRole }[] = [
  { to: '/', label: 'Overview', icon: 'overview', end: true },
  { to: '/assets', label: 'Assets', icon: 'assets' },
  { to: '/handovers', label: 'Handovers', icon: 'handover' },
  { to: '/discrepancies', label: 'Discrepancies', icon: 'alert', min: 'manager' },
  { to: '/reports', label: 'Reports', icon: 'report', min: 'manager' },
  { to: '/analytics', label: 'Analytics', icon: 'chart', min: 'manager' },
  { to: '/team', label: 'Team', icon: 'team' },
  { to: '/settings', label: 'Settings', icon: 'settings' },
];

function SidebarNav({ onNavigate }: { onNavigate?: () => void }) {
  const { current } = useOrg();
  // Manager-only pages are hidden from members; the routes are guarded as well.
  const items = NAV.filter((item) => !item.min || hasRoleAtLeast(current.role, item.min));
  return (
    <nav aria-label="Main" className="flex flex-col gap-1 px-3">
      {items.map((item) => (
        <NavLink
          key={item.to}
          to={item.to}
          end={item.end ?? false}
          onClick={onNavigate}
          className={({ isActive }) =>
            `flex items-center gap-3 rounded-lg px-3 py-2 text-sm font-medium transition-colors focus-visible:outline-white ${
              isActive
                ? 'bg-white/12 text-white'
                : 'text-navy-100 hover:bg-white/8 hover:text-white'
            }`
          }
        >
          {({ isActive }) => (
            <>
              <Icon name={item.icon} className={`size-5 ${isActive ? 'text-brand-300' : ''}`} />
              <span>{item.label}</span>
              {isActive && <span className="sr-only">(current page)</span>}
            </>
          )}
        </NavLink>
      ))}
    </nav>
  );
}

function OrgSwitcher() {
  const { memberships, current, selectOrganization } = useOrg();
  if (memberships.length < 2) {
    return (
      <div className="flex min-w-0 items-center gap-2">
        <span className="truncate text-sm font-semibold text-ink" title={current.organization.name}>
          {current.organization.name}
        </span>
        <RoleBadge role={current.role} />
      </div>
    );
  }
  return (
    <div className="flex min-w-0 items-center gap-2">
      <label className="relative min-w-0">
        <span className="sr-only">Organization</span>
        <select
          value={current.organization.id}
          onChange={(e) => selectOrganization(e.target.value)}
          className="h-9 max-w-[16rem] min-w-0 truncate rounded-lg border border-outline bg-surface pr-8 pl-3 text-sm font-semibold text-ink focus:border-brand-600 focus:ring-2 focus:ring-brand-600/40 focus:outline-none"
        >
          {memberships.map((m) => (
            <option key={m.organization.id} value={m.organization.id}>
              {m.organization.name}
            </option>
          ))}
        </select>
      </label>
      <RoleBadge role={current.role} />
    </div>
  );
}

export function AppShell() {
  const { user } = useAuth();
  const { current } = useOrg();
  const [drawerOpen, setDrawerOpen] = useState(false);
  const location = useLocation();
  const mainRef = useRef<HTMLElement>(null);

  // Move focus to the new page on navigation, for keyboard and screen-reader users.
  // (The drawer closes itself through the links' onClick.)
  useEffect(() => {
    mainRef.current?.focus({ preventScroll: true });
  }, [location.pathname]);

  useEffect(() => {
    if (!drawerOpen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setDrawerOpen(false);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [drawerOpen]);

  const sidebar = (
    <div className="flex h-full flex-col bg-navy-900 py-5">
      <div className="mb-8 px-6">
        <Logo inverted />
      </div>
      <SidebarNav onNavigate={() => setDrawerOpen(false)} />
      <p className="mt-auto px-6 text-xs text-navy-100/70">
        Nothing changes hands without a record.
      </p>
    </div>
  );

  return (
    <div className="min-h-screen print:min-h-0">
      <a
        href="#main"
        className="sr-only z-50 rounded-lg bg-surface px-4 py-2 text-sm font-medium text-ink shadow focus:not-sr-only focus:fixed focus:top-3 focus:left-3"
      >
        Skip to content
      </a>

      {/* Desktop sidebar */}
      <aside className="fixed inset-y-0 left-0 hidden w-60 lg:block print:hidden">{sidebar}</aside>

      {/* Tablet / mobile drawer */}
      {drawerOpen && (
        <div
          className="fixed inset-0 z-40 lg:hidden print:hidden"
          role="dialog"
          aria-modal="true"
          aria-label="Navigation"
        >
          <button
            type="button"
            className="absolute inset-0 bg-navy-900/40"
            aria-label="Close navigation"
            onClick={() => setDrawerOpen(false)}
          />
          <div className="relative h-full w-64 shadow-xl">{sidebar}</div>
        </div>
      )}

      <div className="lg:pl-60 print:pl-0">
        <header className="sticky top-0 z-30 flex h-16 items-center gap-3 border-b border-outline-variant bg-surface/95 px-4 backdrop-blur sm:px-6 print:hidden">
          <button
            type="button"
            className="-ml-1 rounded-lg p-2 text-ink hover:bg-surface-variant lg:hidden"
            aria-label="Open navigation"
            aria-expanded={drawerOpen}
            onClick={() => setDrawerOpen(true)}
          >
            <Icon name="menu" />
          </button>
          <OrgSwitcher />
          <div className="ml-auto">{user && <UserMenu email={user.email ?? ''} />}</div>
        </header>

        <main
          id="main"
          ref={mainRef}
          tabIndex={-1}
          className="mx-auto w-full max-w-7xl px-4 py-6 focus:outline-none sm:px-6 lg:px-8 lg:py-8 print:m-0 print:max-w-none print:p-0"
        >
          {can.isReadOnly(current.role) && (
            <div className="mb-6 print:hidden">
              <Alert tone="info" title="You have read-only access">
                The web dashboard is built for owners, admins and managers. As a member you can
                browse assets, your team and your own handovers and receipts; use the Handover app
                to accept, return and hand over items.
              </Alert>
            </div>
          )}
          <Suspense
            fallback={
              <div className="flex justify-center py-24 text-brand-600">
                <Spinner size="lg" label="Loading page" />
              </div>
            }
          >
            <Outlet />
          </Suspense>
        </main>
      </div>
    </div>
  );
}
