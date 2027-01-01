import { useSyncExternalStore } from 'react';

/** From here on the sidebar is there and a page has room for two columns (Tailwind's `lg`). */
const QUERY = '(min-width: 64rem)';

const list = () => (typeof window.matchMedia === 'function' ? window.matchMedia(QUERY) : null);

/** For layouts that differ in more than CSS can express. True where the size is unknown. */
export const useWide = () =>
  useSyncExternalStore(
    (change) => {
      const media = list();
      media?.addEventListener('change', change);
      return () => media?.removeEventListener('change', change);
    },
    () => list()?.matches ?? true,
  );
