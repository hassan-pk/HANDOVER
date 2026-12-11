import { useEffect, useId, useRef, useState } from 'react';
import { useAuth } from '../auth/AuthContext';
import { Link } from 'react-router';
import { Icon } from '../components/Icon';

export function UserMenu({ email }: { email: string }) {
  const { signOut } = useAuth();
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const menuId = useId();
  const rootRef = useRef<HTMLDivElement>(null);
  const buttonRef = useRef<HTMLButtonElement>(null);
  const firstItemRef = useRef<HTMLAnchorElement>(null);

  useEffect(() => {
    if (!open) return;
    firstItemRef.current?.focus();
    const onPointer = (e: PointerEvent) => {
      if (!rootRef.current?.contains(e.target as Node)) setOpen(false);
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setOpen(false);
        buttonRef.current?.focus();
      }
    };
    document.addEventListener('pointerdown', onPointer);
    document.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('pointerdown', onPointer);
      document.removeEventListener('keydown', onKey);
    };
  }, [open]);

  const initial = (email.trim()[0] ?? '?').toUpperCase();

  return (
    <div ref={rootRef} className="relative">
      <button
        ref={buttonRef}
        type="button"
        aria-haspopup="menu"
        aria-expanded={open}
        aria-controls={open ? menuId : undefined}
        aria-label={`Account menu for ${email}`}
        onClick={() => setOpen((v) => !v)}
        className="flex items-center gap-2 rounded-full py-1 pr-2 pl-1 hover:bg-surface-variant"
      >
        <span
          className="flex size-8 items-center justify-center rounded-full bg-navy-900 text-sm font-semibold text-white"
          aria-hidden="true"
        >
          {initial}
        </span>
        <span className="hidden max-w-[14rem] truncate text-sm text-ink md:inline">{email}</span>
        <Icon name="chevronDown" className="size-4 text-ink-muted" />
      </button>
      {open && (
        <div
          id={menuId}
          role="menu"
          aria-label="Account"
          className="absolute right-0 mt-2 w-64 overflow-hidden rounded-card border border-outline-variant bg-surface py-1 shadow-lg"
        >
          <div className="border-b border-outline-variant px-4 py-3">
            <p className="text-xs text-ink-muted">Signed in as</p>
            <p className="truncate text-sm font-medium text-ink">{email}</p>
          </div>
          <Link
            ref={firstItemRef}
            to="/account"
            role="menuitem"
            onClick={() => setOpen(false)}
            className="flex w-full items-center gap-2 px-4 py-2.5 text-left text-sm text-ink hover:bg-surface-variant focus:bg-surface-variant focus:outline-none"
          >
            <Icon name="user" className="size-4" />
            Account
          </Link>
          <button
            type="button"
            role="menuitem"
            disabled={busy}
            onClick={() => {
              setBusy(true);
              void signOut().finally(() => setBusy(false));
            }}
            className="flex w-full items-center gap-2 px-4 py-2.5 text-left text-sm text-ink hover:bg-surface-variant focus:bg-surface-variant focus:outline-none"
          >
            <Icon name="logout" className="size-4" />
            {busy ? 'Signing out…' : 'Sign out'}
          </button>
        </div>
      )}
    </div>
  );
}
