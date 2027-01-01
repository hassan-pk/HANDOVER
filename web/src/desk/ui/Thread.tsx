import type { ReactNode } from 'react';
import { Avatar } from './Avatar';
import { cx } from './cx';

export interface ThreadEnd {
  name: string;
  me?: boolean;
}

/**
 * The line between two people with the item on it: the picture of a handover. It only shows
 * initials, so the text next to it must say who and what; screen readers skip the picture.
 */
export function Thread({
  from,
  to,
  item,
  size = 'md',
  tone = 'blue',
  at = 0.5,
}: {
  from: ThreadEnd;
  to: ThreadEnd;
  /** A few words or a small picture. New words slide along the line. */
  item: ReactNode;
  size?: 'sm' | 'md';
  /** The surface behind it: the ring around the people has its colour. */
  tone?: 'blue' | 'white' | 'canvas' | 'night';
  /** Where the item is: 0 with `from`, 1 with `to`. */
  at?: number;
}) {
  const big = size === 'md';
  const face = big ? 66 : 56;
  const ring = {
    blue: 'ring-blue',
    white: 'ring-white',
    canvas: 'ring-canvas',
    night: 'ring-night',
  }[tone];
  const dark = tone === 'blue' || tone === 'night';
  const end = cx('absolute', big ? 'ring-[6px]' : 'ring-[5px]', ring);
  return (
    <div aria-hidden="true" className={cx('relative', big ? 'h-[104px]' : 'h-[84px]')}>
      <svg
        viewBox="0 0 400 104"
        preserveAspectRatio="none"
        className={cx('absolute inset-0 size-full', dark ? 'text-white' : 'text-blue')}
      >
        <path
          d="M36 60C110 10 200 96 364 52"
          fill="none"
          stroke="currentColor"
          strokeWidth="4"
          vectorEffect="non-scaling-stroke"
        />
      </svg>
      <Avatar
        name={from.name}
        me={from.me ?? false}
        size={face}
        className={cx(end, 'top-[22%] left-0')}
      />
      <span
        className="absolute top-[12%] -translate-x-1/2"
        style={{ left: `calc(${at} * (100% - ${face * 2 + 24}px) + ${face + 12}px)` }}
      >
        <span
          key={typeof item === 'string' ? item : undefined}
          className={cx(
            'flex w-max animate-pass items-center justify-center text-center leading-[1.1] font-bold text-ink',
            'shadow-[0_10px_22px_-8px_rgba(6,12,40,.5)]',
            big
              ? 'min-h-[74px] max-w-[170px] min-w-[92px] rounded-[20px] px-3'
              : 'min-h-[58px] max-w-[150px] rounded-[18px] px-4',
            dark ? 'bg-blue-100' : 'bg-white',
          )}
        >
          <span className="line-clamp-2 break-words">{item}</span>
        </span>
      </span>
      <Avatar
        name={to.name}
        me={to.me ?? false}
        size={face}
        {...(dark ? { face: '#FFFFFF' } : {})}
        className={cx(end, 'top-[19%] right-0', dark && 'text-blue-deep!')}
      />
    </div>
  );
}
