import { useSyncExternalStore } from 'react';

const QUERY = '(max-width: 639px)';
// jsdom has no matchMedia.
const media = () => (typeof window.matchMedia === 'function' ? window.matchMedia(QUERY) : null);

/** True on a phone, where the timeline becomes a list and details open in a sheet. */
export function useNarrow(): boolean {
  return useSyncExternalStore(
    (changed) => {
      const list = media();
      list?.addEventListener('change', changed);
      return () => list?.removeEventListener('change', changed);
    },
    () => media()?.matches ?? false,
  );
}
