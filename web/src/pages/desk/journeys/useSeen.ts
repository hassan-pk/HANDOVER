import { useEffect, useState } from 'react';

const key = (journeyId: string) => `handover.desk.seen.${journeyId}`;

function read(journeyId: string): string[] {
  try {
    const value: unknown = JSON.parse(sessionStorage.getItem(key(journeyId)) ?? '[]');
    return Array.isArray(value) ? value.filter((v) => typeof v === 'string') : [];
  } catch {
    return [];
  }
}

/**
 * The items this browser tab has seen with a leaver. A return signed in the app just ends the
 * holding, so this is how the row moves across to "Back with you" instead of vanishing.
 */
export function useSeen(journeyId: string, heldIds: readonly string[]): readonly string[] {
  const [seen, setSeen] = useState(() => read(journeyId));
  const missing = heldIds.filter((id) => !seen.includes(id));
  const all = missing.length > 0 ? [...seen, ...missing] : seen;
  if (missing.length > 0) setSeen(all);
  useEffect(() => {
    try {
      sessionStorage.setItem(key(journeyId), JSON.stringify(seen));
    } catch {
      // Private mode: it still works until the page is left.
    }
  }, [journeyId, seen]);
  return all;
}
