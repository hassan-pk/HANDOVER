import type { ElementType, ReactNode } from 'react';
import { cx } from './cx';

export type PanelTone = 'white' | 'blue' | 'night' | 'orange' | 'peach' | 'yellow' | 'green';

const TONE: Record<PanelTone, string> = {
  white: 'bg-white text-ink',
  blue: 'bg-blue text-white',
  night: 'bg-night text-white',
  orange: 'bg-orange text-on-orange on-orange',
  peach: 'bg-orange-100 text-ink',
  yellow: 'bg-yellow-100 text-ink',
  green: 'bg-green-100 text-ink',
};

/** A rounded surface. Padding and gaps follow the approved screens; `bare` leaves them out. */
export function Panel({
  tone = 'white',
  title,
  action,
  bare = false,
  as: As = 'section',
  className,
  children,
  ...rest
}: {
  tone?: PanelTone;
  title?: ReactNode;
  /** Shown at the end of the title line. */
  action?: ReactNode;
  bare?: boolean;
  as?: ElementType;
  className?: string;
  children?: ReactNode;
  'aria-label'?: string;
  'aria-labelledby'?: string;
  'aria-live'?: 'polite';
  id?: string;
}) {
  return (
    <As
      className={cx(
        'min-w-0 rounded-panel',
        TONE[tone],
        !bare && 'flex flex-col gap-[18px] px-5 py-6 sm:px-7 sm:py-[26px]',
        className,
      )}
      {...rest}
    >
      {(title || action) && (
        <div className="flex items-baseline justify-between gap-3">
          {title && <h2 className="text-[21px] leading-tight font-bold">{title}</h2>}
          {action}
        </div>
      )}
      {children}
    </As>
  );
}
