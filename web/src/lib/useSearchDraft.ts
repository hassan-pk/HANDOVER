import { useEffect, useEffectEvent, useState } from 'react';

const DELAY_MS = 300;

/**
 * A search box whose applied value lives in the URL. Typing is applied after a short pause. When
 * the URL changes by other means (the sidebar link, Back, "Clear filters"), the box follows it
 * instead of writing its old text back.
 */
export function useSearchDraft(
  applied: string,
  apply: (search: string) => void,
): [string, (draft: string) => void] {
  const [draft, setDraft] = useState(applied);
  const [seen, setSeen] = useState(applied);
  const [sent, setSent] = useState(applied);

  if (applied !== seen) {
    setSeen(applied);
    // Our own value coming back must not overwrite what was typed in the meantime.
    if (applied !== sent) {
      setSent(applied);
      setDraft(applied);
    }
  }

  const commit = useEffectEvent((next: string) => {
    setSent(next);
    apply(next);
  });
  const next = draft.trim();
  useEffect(() => {
    if (next === applied) return;
    const timer = setTimeout(() => commit(next), DELAY_MS);
    return () => clearTimeout(timer);
  }, [next, applied]);

  return [draft, setDraft];
}
