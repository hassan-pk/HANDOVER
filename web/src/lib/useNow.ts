import { useEffect, useState } from 'react';

/** Longest delay setTimeout accepts; a later moment is simply waited for again. */
const MAX_DELAY = 2_147_483_647;

/**
 * The current time, renewed at the next of `moments` (ms) that lies ahead, so a button that opens
 * at a certain time does so without a reload and without a timer that runs every second.
 */
export function useNow(moments: readonly number[]): number {
  const [now, setNow] = useState(() => Date.now());
  const next = Math.min(...moments.filter((m) => m > now));
  useEffect(() => {
    if (!Number.isFinite(next)) return;
    const delay = Math.min(Math.max(next - Date.now(), 0), MAX_DELAY);
    const timer = setTimeout(
      () => setNow(Math.max(Date.now(), delay < MAX_DELAY ? next : 0)),
      delay,
    );
    return () => clearTimeout(timer);
  }, [next, now]);
  return now;
}
