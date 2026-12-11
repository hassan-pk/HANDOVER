import type { ReactNode } from 'react';
import { Logo } from '../components/Logo';

/** Two-column layout for signed-out screens: brand panel (desktop) and a form card. */
export function AuthLayout({
  title,
  subtitle,
  children,
  footer,
}: {
  title: string;
  subtitle?: ReactNode;
  children: ReactNode;
  footer?: ReactNode;
}) {
  return (
    <div className="grid min-h-screen lg:grid-cols-[minmax(0,5fr)_minmax(0,7fr)]">
      <aside className="relative hidden overflow-hidden bg-navy-900 px-12 py-12 text-white lg:flex lg:flex-col">
        <Logo inverted />
        <div className="my-auto max-w-md">
          <p className="text-3xl leading-tight font-semibold tracking-tight">
            Nothing changes hands without a record.
          </p>
          <p className="mt-4 text-base text-navy-100">
            Browse your assets, print QR labels and keep an eye on your team — from your desk.
          </p>
          <ul className="mt-8 space-y-3 text-sm text-navy-100">
            {[
              'Every asset with its full history',
              'Printable QR labels in seconds',
              'Same data and permissions as the app',
            ].map((item) => (
              <li key={item} className="flex items-center gap-3">
                <span className="flex size-5 items-center justify-center rounded-full bg-brand-600/30 text-brand-300">
                  <svg
                    className="size-3.5"
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="3"
                    aria-hidden="true"
                  >
                    <path d="M5 12.5l4.5 4.5L19 7.5" strokeLinecap="round" strokeLinejoin="round" />
                  </svg>
                </span>
                {item}
              </li>
            ))}
          </ul>
        </div>
        <p className="text-xs text-navy-100/70">© Handover</p>
        <div
          aria-hidden="true"
          className="pointer-events-none absolute -right-24 -bottom-24 size-96 rounded-full bg-brand-600/15"
        />
        <div
          aria-hidden="true"
          className="pointer-events-none absolute -right-8 bottom-40 size-40 rounded-full bg-brand-600/10"
        />
      </aside>
      <main className="flex flex-col items-center justify-center px-6 py-12 sm:px-10">
        <div className="w-full max-w-sm">
          <div className="mb-10 lg:hidden">
            <Logo />
          </div>
          <h1 className="text-2xl font-semibold tracking-tight text-ink">{title}</h1>
          {subtitle && <div className="mt-2 text-sm text-ink-muted">{subtitle}</div>}
          <div className="mt-8">{children}</div>
          {footer && <div className="mt-8 text-sm text-ink-muted">{footer}</div>}
        </div>
      </main>
    </div>
  );
}
