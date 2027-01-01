import { useCallback, useMemo, type ReactNode } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { friendly } from '../lib/errors';
import { hasRoleAtLeast } from '../lib/roles';
import { deskApi } from './deskClient';
import { DeskContext, type DeskStatus, type RunOptions, type RunResult } from './deskContext';
import { useToast } from './ui/toastContext';
import type { DeskApi } from './api';

/**
 * Loads everything the Desk shows for one organization and keeps it while the pages change. It
 * renders its children in every state: the pages from before the Desk do not need this data.
 */
export function DeskProvider({
  organizationId,
  api: given,
  children,
}: {
  organizationId: string;
  /** Only for tests; otherwise the build decides (see deskClient). */
  api?: DeskApi;
  children: ReactNode;
}) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const key = useMemo(() => ['desk', organizationId] as const, [organizationId]);
  const query = useQuery({
    queryKey: key,
    queryFn: async () => {
      const api = given ?? (await deskApi());
      return { api, data: await api.load(organizationId) };
    },
  });
  const { refetch } = query;

  const reload = useCallback(async () => {
    await refetch();
  }, [refetch]);

  const attempt = useCallback(
    async <T,>(change: () => Promise<T>, quiet: boolean): Promise<RunResult<T>> => {
      try {
        const value = await change();
        // Wait for the fresh data, so the message and the page change together.
        await refetch();
        // Changes touch items and handovers, which the other pages cache on their own.
        void queryClient.invalidateQueries({ predicate: (q) => q.queryKey[0] !== 'desk' });
        return { ok: true, value };
      } catch (cause) {
        const error = friendly(cause);
        // The usual reason is that someone else was faster, so show how it stands now.
        if (error.code !== 'NETWORK') void refetch();
        if (!quiet) toast({ tone: 'error', text: error.title, detail: error.description });
        return { ok: false, error };
      }
    },
    [queryClient, refetch, toast],
  );

  const run = useCallback(
    async <T,>(change: () => Promise<T>, { done, undo, quiet = false }: RunOptions<T> = {}) => {
      const result = await attempt(change, quiet);
      if (!result.ok || !done) return result;
      const takeBack = async (back: () => Promise<unknown>) => {
        const undone = await attempt(back, false);
        if (undone.ok) toast({ text: 'Undone' });
      };
      toast({
        text: typeof done === 'function' ? done(result.value) : done,
        action: undo && { label: 'Undo', run: () => void takeBack(undo) },
      });
      return result;
    },
    [attempt, toast],
  );

  const status = useMemo<DeskStatus>(
    () => ({
      desk: query.data
        ? {
            ...query.data,
            organizationId,
            canManage: hasRoleAtLeast(query.data.data.me.role, 'manager'),
            reload,
            run,
          }
        : null,
      error: query.error,
      stale: query.isRefetchError,
      reload,
    }),
    [query.data, query.error, query.isRefetchError, organizationId, reload, run],
  );

  return <DeskContext value={status}>{children}</DeskContext>;
}
