import type { ReactNode } from 'react';
import { cx } from './cx';

export type TagTone = 'late' | 'soon' | 'calm' | 'ok' | 'warn' | 'plain';

const TONE: Record<TagTone, string> = {
  late: 'bg-orange-50 text-orange-ink',
  soon: 'bg-blue-50 text-blue-deep',
  calm: 'bg-mist text-ink-soft',
  ok: 'bg-green-100 text-green-ink',
  warn: 'bg-yellow-100 text-[#5c3f00]',
  plain: 'px-0! text-ink-muted',
};

/** A short state such as "3 days late". The words carry the meaning, the colour only helps. */
export function Tag({
  tone = 'calm',
  className,
  children,
}: {
  tone?: TagTone;
  className?: string;
  children: ReactNode;
}) {
  return (
    <span
      className={cx(
        'inline-block shrink-0 rounded-[10px] px-[11px] py-[5px] text-sm font-semibold whitespace-nowrap',
        TONE[tone],
        className,
      )}
    >
      {children}
    </span>
  );
}
