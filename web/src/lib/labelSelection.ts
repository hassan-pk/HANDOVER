const KEY = 'handover.web.labelSelection';
const MAX = 500;

/** Remembers which assets to print (per tab) so the labels page survives a reload. */
export function saveLabelSelection(organizationId: string, ids: readonly string[]): void {
  try {
    sessionStorage.setItem(KEY, JSON.stringify({ organizationId, ids: ids.slice(0, MAX) }));
  } catch {
    // Ignore: the labels page also accepts ?ids= in the URL.
  }
}

export function loadLabelSelection(organizationId: string): string[] {
  try {
    const raw = sessionStorage.getItem(KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw) as { organizationId?: unknown; ids?: unknown };
    if (parsed.organizationId !== organizationId || !Array.isArray(parsed.ids)) return [];
    return parsed.ids.filter((id): id is string => typeof id === 'string').slice(0, MAX);
  } catch {
    return [];
  }
}

export const LABEL_SELECTION_MAX = MAX;
