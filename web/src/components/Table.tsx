import type { ReactNode } from 'react';

export const TH = 'px-4 py-2.5 whitespace-nowrap';
export const TD = 'px-4 py-3';

/** Scrollable table shell with the dashboard's header styling. */
export function Table({
  caption,
  head,
  children,
  minWidth = '44rem',
  dimmed = false,
}: {
  caption: string;
  head: ReactNode;
  children: ReactNode;
  minWidth?: string;
  dimmed?: boolean;
}) {
  return (
    <div className="overflow-x-auto">
      <table className="w-full text-left text-sm" style={{ minWidth }}>
        <caption className="sr-only">{caption}</caption>
        <thead className="border-b border-outline-variant bg-surface-variant/60 text-xs font-semibold tracking-wide text-ink-muted uppercase">
          <tr>{head}</tr>
        </thead>
        <tbody className={`divide-y divide-outline-variant ${dimmed ? 'opacity-60' : ''}`}>
          {children}
        </tbody>
      </table>
    </div>
  );
}
