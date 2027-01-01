import { useEffect, useId, useRef, useState } from 'react';
import { Link } from 'react-router';
import { useAuth } from '../auth/AuthContext';
import { useOrg } from '../org/OrgContext';
import { Avatar, Glyph } from '../desk/ui';
import { ACCOUNT_NAV } from './nav';

const ROW =
  'flex min-h-11 w-full items-center gap-3 rounded-xl px-3 text-left text-[15px] font-medium text-ink hover:bg-canvas';

/** The person and the organization at the foot of the sidebar; opens upwards. */
export function UserMenu({ name }: { name: string }) {
  const { signOut } = useAuth();
  const { memberships, current, selectOrganization } = useOrg();
  const [open, setOpen] = useState(false);
  const menuId = useId();
  const rootRef = useRef<HTMLDivElement>(null);
  const buttonRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!open) return;
    rootRef.current?.querySelector<HTMLElement>(`[id="${menuId}"] a`)?.focus();
    const onPointer = (e: PointerEvent) => {
      if (!rootRef.current?.contains(e.target as Node)) setOpen(false);
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key !== 'Escape') return;
      setOpen(false);
      buttonRef.current?.focus();
    };
    document.addEventListener('pointerdown', onPointer);
    document.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('pointerdown', onPointer);
      document.removeEventListener('keydown', onKey);
    };
  }, [open, menuId]);

  return (
    <div
      ref={rootRef}
      className="relative"
      // Leaving it with Tab closes it, as a menu that covers the page should.
      onBlur={(e) => {
        if (e.relatedTarget && !rootRef.current?.contains(e.relatedTarget)) setOpen(false);
      }}
    >
      {open && (
        <div
          id={menuId}
          className="absolute inset-x-0 bottom-full mb-2 animate-rise rounded-[20px] bg-white p-2 shadow-[0_18px_40px_-10px_rgba(0,0,0,.6)]"
        >
          {ACCOUNT_NAV.map((item) => (
            <Link key={item.to} to={item.to} onClick={() => setOpen(false)} className={ROW}>
              <Glyph name={item.icon} />
              {item.label}
            </Link>
          ))}
          {memberships.length > 1 && (
            <div role="group" aria-label="Organization" className="my-1 border-y border-line py-1">
              {memberships.map(({ organization }) => (
                <button
                  key={organization.id}
                  type="button"
                  aria-pressed={organization.id === current.organization.id}
                  onClick={() => {
                    selectOrganization(organization.id);
                    setOpen(false);
                  }}
                  className={ROW}
                >
                  <span className="min-w-0 flex-1 break-words">{organization.name}</span>
                  {organization.id === current.organization.id && (
                    <Glyph name="check" className="size-5 text-blue" weight={2.4} />
                  )}
                </button>
              ))}
            </div>
          )}
          <button type="button" onClick={() => void signOut()} className={ROW}>
            <Glyph name="logout" />
            Sign out
          </button>
        </div>
      )}
      <button
        ref={buttonRef}
        type="button"
        aria-expanded={open}
        aria-controls={open ? menuId : undefined}
        onClick={() => setOpen((v) => !v)}
        className="flex w-full items-center gap-3 rounded-[16px] p-2.5 text-left leading-[1.3] hover:bg-night-soft"
      >
        <Avatar name={name} me size={42} />
        <span className="min-w-0 flex-1">
          <strong className="line-clamp-2 font-semibold break-words">{name}</strong>
          <span className="line-clamp-2 text-sm break-words text-night-muted">
            {current.organization.name}
          </span>
        </span>
      </button>
    </div>
  );
}
