import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getSupabase, SIGNED_URL_TTL_SECONDS } from '../lib/supabase';
import { AppError, unwrap, unwrapMaybe } from '../lib/errors';
import { applyHandoverListQuery, type HandoverListFilters } from '../lib/handoverQuery';
import { receiptOverdue, receiptState } from '../lib/handovers';
import type {
  AssetHistoryRow,
  HandoverAccessoryRow,
  HandoverAcknowledgementRow,
  HandoverDiscrepancyRow,
  HandoverPhotoRow,
  HandoverRow,
} from '../lib/database.types';

export const HANDOVER_PHOTOS_BUCKET = 'handover-photos';
export const SIGNATURES_BUCKET = 'signatures';
export const RECEIPTS_BUCKET = 'receipts';

export const handoverKeys = {
  all: (orgId: string) => ['handovers', orgId] as const,
  list: (orgId: string, filters: HandoverListFilters) =>
    ['handovers', orgId, 'list', filters] as const,
  detail: (orgId: string, id: string) => ['handovers', orgId, 'detail', id] as const,
  media: (orgId: string, id: string) => ['handovers', orgId, 'media', id] as const,
  summary: (orgId: string) => ['handovers', orgId, 'summary'] as const,
  openDiscrepancies: (orgId: string) => ['handovers', orgId, 'openDiscrepancies'] as const,
};

export type HandoverListRow = HandoverRow & {
  asset: { name: string; asset_tag: string } | null;
};

export function useHandoverList(orgId: string, filters: HandoverListFilters, timeZone: string) {
  return useQuery({
    queryKey: handoverKeys.list(orgId, filters),
    placeholderData: keepPreviousData,
    queryFn: async (): Promise<{ rows: HandoverListRow[]; total: number }> => {
      const base = getSupabase()
        .from('handovers')
        .select('*, asset:assets(name, asset_tag)', { count: 'exact' });
      const result = await applyHandoverListQuery(base, orgId, filters, timeZone);
      if (result.error) {
        if (result.error.code === 'PGRST103') return { rows: [], total: 0 };
        throw new AppError(result.error);
      }
      const rows: HandoverListRow[] = result.data;
      return { rows, total: result.count ?? rows.length };
    },
  });
}

export type HandoverDetail = {
  handover: HandoverRow;
  asset: { id: string; name: string; asset_tag: string; category: string } | null;
  accessories: HandoverAccessoryRow[];
  acknowledgements: HandoverAcknowledgementRow[];
  photos: HandoverPhotoRow[];
  discrepancies: HandoverDiscrepancyRow[];
  history: AssetHistoryRow[];
};

export function useHandover(orgId: string, id: string) {
  return useQuery({
    queryKey: handoverKeys.detail(orgId, id),
    enabled: Boolean(id),
    // While a finished handover waits for its receipt, check again every 5 seconds.
    // Stop after 10 minutes: a receipt that late needs an operator, not more polling.
    refetchInterval: (query) => {
      const h = query.state.data?.handover;
      return h && receiptState(h).kind === 'generating' && !receiptOverdue(h) ? 5000 : false;
    },
    queryFn: async (): Promise<HandoverDetail | null> => {
      const supabase = getSupabase();
      const handover = unwrapMaybe(
        await supabase
          .from('handovers')
          .select('*')
          .eq('organization_id', orgId)
          .eq('id', id)
          .maybeSingle(),
      );
      if (!handover) return null;
      const [asset, accessories, acknowledgements, photos, discrepancies, history] =
        await Promise.all([
          supabase
            .from('assets')
            .select('id, name, asset_tag, category')
            .eq('id', handover.asset_id)
            .maybeSingle(),
          supabase.from('handover_accessories').select('*').eq('handover_id', id).order('position'),
          supabase.from('handover_acknowledgements').select('*').eq('handover_id', id),
          supabase.from('handover_photos').select('*').eq('handover_id', id).order('created_at'),
          supabase
            .from('handover_discrepancies')
            .select('*')
            .eq('handover_id', id)
            .order('created_at'),
          supabase
            .from('asset_history')
            .select('*')
            .eq('handover_id', id)
            .order('occurred_at', { ascending: true }),
        ]);
      return {
        handover,
        asset: unwrapMaybe(asset),
        accessories: unwrap(accessories),
        acknowledgements: unwrap(acknowledgements),
        photos: unwrap(photos),
        discrepancies: unwrap(discrepancies),
        history: unwrap(history),
      };
    },
  });
}

/** Signed URLs for a handover's evidence photos and signatures, keyed by object path. */
export function useHandoverMedia(
  orgId: string,
  handoverId: string,
  photoPaths: readonly string[],
  signaturePaths: readonly string[],
) {
  return useQuery({
    queryKey: [...handoverKeys.media(orgId, handoverId), photoPaths, signaturePaths],
    enabled: photoPaths.length + signaturePaths.length > 0,
    staleTime: 45 * 60 * 1000,
    refetchInterval: 45 * 60 * 1000,
    queryFn: async (): Promise<Map<string, string | null>> => {
      const storage = getSupabase().storage;
      const urls = new Map<string, string | null>();
      const sign = async (bucket: string, paths: readonly string[]) => {
        if (paths.length === 0) return;
        const { data, error } = await storage
          .from(bucket)
          .createSignedUrls([...paths], SIGNED_URL_TTL_SECONDS);
        if (error) throw new AppError(error);
        for (const d of data) urls.set(`${bucket}:${d.path ?? ''}`, d.error ? null : d.signedUrl);
      };
      await Promise.all([
        sign(HANDOVER_PHOTOS_BUCKET, photoPaths),
        sign(SIGNATURES_BUCKET, signaturePaths),
      ]);
      return urls;
    },
  });
}

/** A five-minute signed URL for a receipt PDF (receipts.md §download). */
export async function receiptSignedUrl(path: string, download?: string): Promise<string> {
  const { data, error } = await getSupabase()
    .storage.from(RECEIPTS_BUCKET)
    .createSignedUrl(path, 5 * 60, download ? { download } : undefined);
  if (error) throw new AppError(error);
  return data.signedUrl;
}

/** Downloads a receipt's bytes (to hash and save). */
export async function downloadReceipt(path: string): Promise<Blob> {
  const { data, error } = await getSupabase().storage.from(RECEIPTS_BUCKET).download(path);
  if (error) throw new AppError(error);
  return data;
}

export async function evidenceSignedUrl(path: string): Promise<string> {
  const { data, error } = await getSupabase()
    .storage.from(HANDOVER_PHOTOS_BUCKET)
    .createSignedUrl(path, 5 * 60);
  if (error) throw new AppError(error);
  return data.signedUrl;
}

export function useCancelHandover(orgId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (input: { id: string; reason: string }) =>
      unwrap(
        await getSupabase().rpc('cancel_handover', {
          p_handover_id: input.id,
          p_reason: input.reason.trim() || null,
        }),
      ),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: handoverKeys.all(orgId) });
      void queryClient.invalidateQueries({ queryKey: ['assets', orgId] });
    },
  });
}

export function useResolveDiscrepancy(orgId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (input: { id: string; note: string }) =>
      unwrap(
        await getSupabase().rpc('resolve_discrepancy', {
          p_discrepancy_id: input.id,
          p_note: input.note.trim(),
        }),
      ),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: handoverKeys.all(orgId) });
      void queryClient.invalidateQueries({ queryKey: ['reports', orgId] });
    },
  });
}

export function useOpenDiscrepancies(orgId: string, enabled = true) {
  return useQuery({
    queryKey: handoverKeys.openDiscrepancies(orgId),
    enabled,
    queryFn: async () =>
      unwrap(await getSupabase().rpc('open_discrepancies', { p_organization_id: orgId })),
  });
}

export function useDashboardSummary(orgId: string) {
  return useQuery({
    queryKey: handoverKeys.summary(orgId),
    queryFn: async () =>
      unwrap(await getSupabase().rpc('dashboard_summary', { p_organization_id: orgId })),
  });
}
