import { Suspense, useEffect, useRef, useState } from 'react';
import { Link, Outlet, useLocation } from 'react-router';
import { useAuth } from '../auth/AuthContext';
import { useOrg } from '../org/OrgContext';
import { Logo, LogoMark } from '../components/Logo';
import { Spinner } from '../components/Spinner';
import { DEMO } from '../desk/deskClient';
import { useDeskStatus } from '../desk/deskContext';
import { cx, Dialog, Glyph } from '../desk/ui';
import { ACCOUNT_NAV, locate, navItemsFor, type NavItem } from './nav';
import { StartDialog } from './StartDialog';
import { UserMenu } from './UserMenu';

/** The name to show for the signed-in person: theirs once it is loaded, else from the address. */
function useMyName(): string {
  const { user } = useAuth();
  const { desk } = useDeskStatus();
  return desk?.data.me.name ?? user?.email?.split('@')[0] ?? 'You';
}

function MainLink({
  item,
  current,
  onNavigate,
}: {
  item: NavItem;
  current: boolean;
  onNavigate?: () => void;
}) {
  return (
    <Link
      to={item.to}
      onClick={onNavigate}
      aria-current={current ? 'page' : undefined}
      className="flex min-h-[46px] items-center gap-3 rounded-[14px] px-3.5 font-medium text-night-text transition-colors hover:bg-night-soft hover:text-white aria-[current]:bg-blue aria-[current]:font-semibold aria-[current]:text-white"
    >
      <Glyph name={item.icon} />
      {item.label}
    </Link>
  );
}

function SampleLabel({ className }: { className?: string }) {
  return (
    <span
      className={cx(
        'rounded-[10px] bg-yellow-100 px-2.5 py-1 text-sm font-semibold text-ink',
        className,
      )}
    >
      Sample<span className="max-sm:sr-only"> data</span>
    </span>
  );
}

export function AppShell() {
  const { current } = useOrg();
  const { signOut } = useAuth();
  const { desk } = useDeskStatus();
  const name = useMyName();
  const { pathname } = useLocation();
  const [menuOpen, setMenuOpen] = useState(false);
  const [starting, setStarting] = useState(false);
  const mainRef = useRef<HTMLElement>(null);
  const firstPath = useRef(pathname);

  const items = navItemsFor(current.role);
  const here = locate(items, pathname);
  const manager = items.some((i) => i.to === '/people');

  // A new page starts at its top, with the focus there for keyboard and screen-reader users.
  // The first page keeps the browser's own order, so the "Skip to content" link comes first.
  useEffect(() => {
    if (firstPath.current === pathname) return;
    firstPath.current = '';
    window.scrollTo(0, 0);
    mainRef.current?.focus({ preventScroll: true });
  }, [pathname]);

  const closeMenu = () => setMenuOpen(false);
  const bar: NavItem[] = items.filter((i) =>
    (manager ? ['/', '/people', '/requests', '/loans'] : ['/', '/requests', '/items']).includes(
      i.to,
    ),
  );
  // On a phone the bar at the top melts into the blue part of Today.
  const onBlue = pathname === '/' && desk !== null;

  return (
    <div className="min-h-dvh lg:flex print:block print:min-h-0">
      <a
        href="#main"
        className="sr-only z-50 rounded-control bg-white px-5 py-3 font-semibold text-ink shadow-lg focus:not-sr-only focus:fixed focus:top-3 focus:left-3"
      >
        Skip to content
      </a>

      <aside className="sticky top-0 hidden h-dvh w-[272px] shrink-0 flex-col gap-6 overflow-y-auto bg-night px-4 py-6 text-white lg:flex print:hidden">
        <div className="flex flex-col items-start gap-3 px-2.5">
          <Logo inverted name="Handover Desk" />
          {DEMO && <SampleLabel />}
        </div>
        <nav aria-label="Main" className="flex flex-col gap-1">
          {items.map((item) => (
            <MainLink key={item.to} item={item} current={item === here?.item} />
          ))}
        </nav>
        <div className="mt-auto">
          <UserMenu name={name} />
        </div>
      </aside>

      <div className="flex min-w-0 flex-1 flex-col pb-[calc(5.75rem+env(safe-area-inset-bottom))] lg:pb-0 print:pb-0">
        <header
          className={cx(
            'flex items-center gap-3 px-(--page-pad) pt-[max(0.75rem,env(safe-area-inset-top))] pb-2 lg:hidden print:hidden',
            onBlue && 'bg-blue text-white',
          )}
        >
          <LogoMark className="h-[26px] w-[30px]" inverted={onBlue} />
          <span className="min-w-0 flex-1 truncate font-semibold">{current.organization.name}</span>
          {DEMO && <SampleLabel />}
          <button
            type="button"
            aria-haspopup="dialog"
            onClick={() => setMenuOpen(true)}
            className={cx(
              'flex min-h-11 items-center gap-2 rounded-[14px] px-3 font-semibold',
              onBlue ? 'bg-blue-deep text-white' : 'bg-white text-ink',
            )}
          >
            <Glyph name="menu" />
            Menu
          </button>
        </header>

        <main
          id="main"
          ref={mainRef}
          tabIndex={-1}
          className="mx-auto flex w-full max-w-[1720px] min-w-0 flex-1 flex-col gap-4 p-(--page-pad) focus:outline-none max-lg:pt-3 lg:gap-6 print:m-0 print:block print:max-w-none print:p-0"
        >
          {here?.item.tabs && here.item.tabs.length > 1 && (
            <nav
              aria-label={here.item.label}
              className="-mx-(--page-pad) flex [scrollbar-width:none] gap-1.5 overflow-x-auto px-(--page-pad) py-1 print:hidden"
            >
              {here.item.tabs.map((tab) => (
                <Link
                  key={tab.to}
                  to={tab.to}
                  // On a phone the row scrolls, and the open page may be at its far end.
                  ref={tab === here.tab ? showWhole : undefined}
                  aria-current={tab === here.tab ? 'page' : undefined}
                  className="inline-flex min-h-11 shrink-0 items-center rounded-[13px] bg-white px-4 text-[15px] font-semibold whitespace-nowrap text-ink hover:bg-blue-50 aria-[current]:bg-night aria-[current]:text-white"
                >
                  {tab.label}
                </Link>
              ))}
            </nav>
          )}
          <div className="min-w-0">
            <Suspense
              fallback={
                <div className="flex justify-center py-24 text-blue">
                  <Spinner size="lg" label="Loading page" />
                </div>
              }
            >
              <Outlet />
            </Suspense>
          </div>
        </main>
      </div>

      <nav
        aria-label="Main"
        className={cx(
          'fixed inset-x-0 bottom-0 z-30 grid items-center border-t border-line bg-white px-2 pt-2 pb-[max(0.75rem,env(safe-area-inset-bottom))] text-center text-[13px] font-semibold lg:hidden print:hidden',
          manager ? 'grid-cols-5' : 'grid-cols-3',
        )}
      >
        {bar.map((item, i) => (
          <Link
            key={item.to}
            to={item.to}
            aria-current={item === here?.item ? 'page' : undefined}
            // The round button sits between the second and the third link.
            style={manager ? { gridColumn: i < 2 ? i + 1 : i + 2, gridRow: 1 } : undefined}
            className="flex min-h-[54px] flex-col items-center justify-center gap-0.5 rounded-2xl text-ink-soft aria-[current]:text-blue"
          >
            <Glyph name={item.icon} className="size-6" />
            {item.short ?? item.label}
          </Link>
        ))}
        {manager && (
          <button
            type="button"
            aria-label="New"
            onClick={() => setStarting(true)}
            style={{ gridColumn: 3, gridRow: 1 }}
            className="grid h-[54px] w-[60px] place-items-center justify-self-center rounded-[19px] bg-orange text-on-orange hover:bg-orange-hover"
          >
            <Glyph name="plus" className="size-6" weight={2.6} />
          </button>
        )}
      </nav>

      <StartDialog open={starting} onClose={() => setStarting(false)} />

      <Dialog
        open={menuOpen}
        onClose={closeMenu}
        title={name}
        description={current.organization.name}
      >
        <nav aria-label="All pages" className="flex flex-col gap-1">
          {[...items, ...ACCOUNT_NAV].map((item) => (
            <Link
              key={item.to}
              to={item.to}
              onClick={closeMenu}
              aria-current={item === here?.item || pathname === item.to ? 'page' : undefined}
              className="flex min-h-12 items-center gap-3 rounded-[14px] px-3 font-medium text-ink hover:bg-canvas aria-[current]:bg-blue-50 aria-[current]:font-semibold aria-[current]:text-blue-deep"
            >
              <Glyph name={item.icon} />
              {item.label}
            </Link>
          ))}
          <OrganizationChoice onDone={closeMenu} />
          <hr className="my-1 border-line" />
          <button
            type="button"
            onClick={() => void signOut()}
            className="flex min-h-12 items-center gap-3 rounded-[14px] px-3 text-left font-medium text-ink hover:bg-canvas"
          >
            <Glyph name="logout" />
            Sign out
          </button>
        </nav>
      </Dialog>
    </div>
  );
}

const showWhole = (link: HTMLElement | null) =>
  link?.scrollIntoView({ block: 'nearest', inline: 'nearest' });

/** Only for people who belong to more than one organization. */
function OrganizationChoice({ onDone }: { onDone: () => void }) {
  const { memberships, current, selectOrganization } = useOrg();
  if (memberships.length < 2) return null;
  return (
    <label className="mt-2 flex flex-col gap-1.5 px-3 font-semibold">
      Organization
      <select
        value={current.organization.id}
        onChange={(e) => {
          selectOrganization(e.target.value);
          onDone();
        }}
        className="h-12 w-full rounded-[14px] border border-line-strong bg-white px-3 font-normal"
      >
        {memberships.map((m) => (
          <option key={m.organization.id} value={m.organization.id}>
            {m.organization.name}
          </option>
        ))}
      </select>
    </label>
  );
}
