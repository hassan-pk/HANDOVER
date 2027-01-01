import { createContext, useContext } from 'react';
import type { FriendlyError } from '../lib/errors';
import type { DeskApi } from './api';
import type { DeskData } from './types';

export type RunResult<T> = { ok: true; value: T } | { ok: false; error: FriendlyError };

export interface RunOptions<T> {
  /** Shown when it worked, in plain words: "Approved for Daniel". */
  done?: string | ((value: T) => string);
  /** A second change that takes the first one back. Adds an Undo button to the message. */
  undo?: () => Promise<unknown>;
  /** The caller shows the error itself, e.g. next to a field. */
  quiet?: boolean;
}

export interface Desk {
  data: DeskData;
  api: DeskApi;
  organizationId: string;
  /** Managers and above. Members only ask for items and see their own. */
  canManage: boolean;
  reload: () => Promise<void>;
  /**
   * Makes a change, loads the fresh data and then says so. It never throws:
   * `const r = await run(() => api.moveLoan(id, 'approved'), { done: 'Approved' }); if (r.ok) …`
   */
  run: <T>(change: () => Promise<T>, options?: RunOptions<T>) => Promise<RunResult<T>>;
}

/** What the shell knows even while the data is loading or could not be loaded. */
export interface DeskStatus {
  desk: Desk | null;
  error: unknown;
  /** The data is old because the last refresh failed. */
  stale: boolean;
  reload: () => Promise<void>;
}

export const DeskContext = createContext<DeskStatus | null>(null);

export function useDeskStatus(): DeskStatus {
  const value = useContext(DeskContext);
  if (!value) throw new Error('The Desk pages must be inside <DeskProvider>.');
  return value;
}

/** Data and changes for a page of the Desk. Its route sits under <DeskGate>, so the data is there. */
export function useDesk(): Desk {
  const { desk } = useDeskStatus();
  if (!desk) throw new Error('useDesk needs <DeskGate> around the page.');
  return desk;
}
