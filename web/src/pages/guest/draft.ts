import type { Condition, GuestView } from '../../desk/types';
import { SCALE } from '../../desk/ui/condition';
import type { Stroke } from './signature';

/** What the guest has filled in so far. */
export interface Draft {
  name: string;
  condition: Condition;
  note: string;
  how: 'draw' | 'type';
  /** The name typed as a signature. */
  typed: string;
  strokes: Stroke[];
}

export function emptyDraft(view: GuestView): Draft {
  return {
    name: view.borrowerName,
    condition: view.condition,
    note: '',
    how: 'draw',
    typed: '',
    strokes: [],
  };
}

/*
 * Phones drop a page in the background, for example while the person looks for a signal. The draft
 * is kept in this tab only and removed once it is signed.
 */
const key = (token: string) => `handover.guest.${token.slice(0, 32)}`;

export function readDraft(token: string, view: GuestView): Draft {
  const empty = emptyDraft(view);
  try {
    const saved = JSON.parse(sessionStorage.getItem(key(token)) ?? 'null') as Partial<Draft> | null;
    if (!saved) return empty;
    return {
      name: typeof saved.name === 'string' ? saved.name : empty.name,
      condition:
        saved.condition && SCALE.includes(saved.condition) ? saved.condition : empty.condition,
      note: typeof saved.note === 'string' ? saved.note : '',
      how: saved.how === 'type' ? 'type' : 'draw',
      typed: typeof saved.typed === 'string' ? saved.typed : '',
      strokes: Array.isArray(saved.strokes) ? saved.strokes : [],
    };
  } catch {
    return empty;
  }
}

export function keepDraft(token: string, draft: Draft | null): void {
  try {
    if (draft) sessionStorage.setItem(key(token), JSON.stringify(draft));
    else sessionStorage.removeItem(key(token));
  } catch {
    // Private mode or a full store: the form still works, only a reload would empty it.
  }
}
