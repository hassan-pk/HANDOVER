import type { ReactNode } from 'react';
import { friendly } from '../lib/errors';

type Tone = 'info' | 'success' | 'warning' | 'error';

const STYLES: Record<Tone, string> = {
  info: 'bg-brand-50 border-brand-300/60 text-navy-900',
  success: 'bg-success-50 border-success-700/25 text-success-700',
  warning: 'bg-warning-50 border-warning-700/25 text-warning-700',
  error: 'bg-error-50 border-error-700/25 text-error-700',
};

const ICONS: Record<Tone, ReactNode> = {
  info: <path d="M12 8h.01M11 12h1v4h1" />,
  success: <path d="M8 12.5l2.5 2.5L16 9.5" />,
  warning: <path d="M12 8v4m0 4h.01" />,
  error: <path d="M12 8v4m0 4h.01" />,
};

export function Alert({
  tone = 'info',
  title,
  children,
  action,
}: {
  tone?: Tone;
  title?: ReactNode;
  children?: ReactNode;
  action?: ReactNode;
}) {
  return (
    <div
      role={tone === 'error' ? 'alert' : 'status'}
      className={`flex gap-3 rounded-lg border px-4 py-3 text-sm ${STYLES[tone]}`}
    >
      <svg
        className="mt-px size-5 shrink-0"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        strokeWidth="2"
        strokeLinecap="round"
        strokeLinejoin="round"
        aria-hidden="true"
      >
        <circle cx="12" cy="12" r="9" />
        {ICONS[tone]}
      </svg>
      <div className="min-w-0 flex-1">
        {title && <p className="font-semibold">{title}</p>}
        {children && <div className={title ? 'mt-0.5' : ''}>{children}</div>}
      </div>
      {action && <div className="shrink-0">{action}</div>}
    </div>
  );
}

export function ErrorAlert({ error, action }: { error: unknown; action?: ReactNode }) {
  const f = friendly(error);
  return (
    <Alert tone="error" title={f.title} action={action}>
      {f.description}
    </Alert>
  );
}
