import type { ReactNode } from 'react';
import { ItemArt } from './ItemArt';

/** Says what belongs here and how to start. One sentence, one action. */
export function EmptyState({
  title,
  children,
  action,
  art,
}: {
  title: ReactNode;
  children?: ReactNode;
  action?: ReactNode;
  /** A category such as "Laptop" draws that item above the title. */
  art?: string;
}) {
  return (
    <div className="flex flex-col items-center px-5 py-14 text-center">
      {art && <ItemArt category={art} className="mb-5 h-20" />}
      <strong className="text-[21px] leading-tight">{title}</strong>
      {children && <p className="mt-1.5 max-w-[46ch] text-pretty text-ink-soft">{children}</p>}
      {action && <div className="mt-5 flex flex-wrap justify-center gap-2.5">{action}</div>}
    </div>
  );
}
