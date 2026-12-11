import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ASSET_PHOTOS_BUCKET, getSupabase, SIGNED_URL_TTL_SECONDS } from '../lib/supabase';
import { AppError, unwrap, unwrapMaybe } from '../lib/errors';
import { assetPhotoPath, compressPhoto } from '../lib/uploads';
import { applyAssetListQuery, ASSET_STATUSES, type AssetListFilters } from '../lib/assetQuery';
import type {
  AssetHistoryRow,
  AssetRow,
  AssetStatus,
  AssetUpdate,
  CreateAssetPayload,
} from '../lib/database.types';

export const assetKeys = {
  all: (orgId: string) => ['assets', orgId] as const,
  list: (orgId: string, filters: AssetListFilters) => ['assets', orgId, 'list', filters] as const,
  detail: (orgId: string, id: string) => ['assets', orgId, 'detail', id] as const,
  byIds: (orgId: string, ids: readonly string[]) => ['assets', orgId, 'byIds', ids] as const,
  photos: (orgId: string, id: string) => ['assets', orgId, 'photos', id] as const,
  history: (orgId: string, id: string) => ['assets', orgId, 'history', id] as const,
  categories: (orgId: string) => ['assets', orgId, 'categories'] as const,
  counts: (orgId: string) => ['assets', orgId, 'counts'] as const,
  recentHistory: (orgId: string) => ['assets', orgId, 'recentHistory'] as const,
};

export type AssetPage = { rows: AssetRow[]; total: number };

export function useAssetList(orgId: string, filters: AssetListFilters) {
  return useQuery({
    queryKey: assetKeys.list(orgId, filters),
    placeholderData: keepPreviousData,
    queryFn: async (): Promise<AssetPage> => {
      const base = getSupabase().from('assets').select('*', { count: 'exact' });
      const result = await applyAssetListQuery(base, orgId, filters);
      if (result.error) {
        // Asking for a page past the end (e.g. after filtering) is not an error worth showing.
        if (result.error.code === 'PGRST103') return { rows: [], total: 0 };
        throw new AppError(result.error);
      }
      return { rows: result.data, total: result.count ?? result.data.length };
    },
  });
}

export function useAsset(orgId: string, id: string) {
  return useQuery({
    queryKey: assetKeys.detail(orgId, id),
    enabled: Boolean(id),
    queryFn: async () =>
      unwrapMaybe(
        await getSupabase()
          .from('assets')
          .select('*')
          .eq('organization_id', orgId)
          .eq('id', id)
          .maybeSingle(),
      ),
  });
}

const ID_CHUNK = 100;

/** Loads specific assets (label printing). Chunked to keep URLs short. */
export function useAssetsByIds(orgId: string, ids: readonly string[]) {
  return useQuery({
    queryKey: assetKeys.byIds(orgId, ids),
    enabled: ids.length > 0,
    queryFn: async () => {
      const rows: AssetRow[] = [];
      for (let i = 0; i < ids.length; i += ID_CHUNK) {
        const chunk = ids.slice(i, i + ID_CHUNK);
        rows.push(
          ...unwrap(
            await getSupabase()
              .from('assets')
              .select('*')
              .eq('organization_id', orgId)
              .in('id', chunk),
          ),
        );
      }
      const order = new Map(ids.map((id, index) => [id, index]));
      return rows.sort((a, b) => (order.get(a.id) ?? 0) - (order.get(b.id) ?? 0));
    },
  });
}

export type PhotoWithUrl = {
  id: string;
  storagePath: string;
  isPrimary: boolean;
  url: string | null;
  createdAt: string;
};

export function useAssetPhotos(orgId: string, assetId: string) {
  return useQuery({
    queryKey: assetKeys.photos(orgId, assetId),
    // Signed URLs live for an hour; refresh well before they expire.
    staleTime: 45 * 60 * 1000,
    refetchInterval: 45 * 60 * 1000,
    queryFn: async (): Promise<PhotoWithUrl[]> => {
      const supabase = getSupabase();
      const photos = unwrap(
        await supabase
          .from('asset_photos')
          .select('*')
          .eq('asset_id', assetId)
          .order('is_primary', { ascending: false })
          .order('created_at', { ascending: true }),
      );
      if (photos.length === 0) return [];
      const { data, error } = await supabase.storage.from(ASSET_PHOTOS_BUCKET).createSignedUrls(
        photos.map((p) => p.storage_path),
        SIGNED_URL_TTL_SECONDS,
      );
      if (error) throw new AppError(error);
      const urls = new Map(data.map((d) => [d.path, d.error ? null : d.signedUrl]));
      return photos.map((p) => ({
        id: p.id,
        storagePath: p.storage_path,
        isPrimary: p.is_primary,
        url: urls.get(p.storage_path) ?? null,
        createdAt: p.created_at,
      }));
    },
  });
}

export function useAssetHistory(orgId: string, assetId: string) {
  return useQuery({
    queryKey: assetKeys.history(orgId, assetId),
    queryFn: async (): Promise<AssetHistoryRow[]> =>
      unwrap(
        await getSupabase()
          .from('asset_history')
          .select('*')
          .eq('asset_id', assetId)
          .order('occurred_at', { ascending: false })
          .limit(200),
      ),
  });
}

export function useCategories(orgId: string) {
  return useQuery({
    queryKey: assetKeys.categories(orgId),
    staleTime: 5 * 60 * 1000,
    queryFn: async () =>
      unwrap(await getSupabase().rpc('asset_categories', { p_organization_id: orgId })),
  });
}

export type StatusCounts = Record<AssetStatus, number> & { total: number; archived: number };

export function useStatusCounts(orgId: string) {
  return useQuery({
    queryKey: assetKeys.counts(orgId),
    queryFn: async (): Promise<StatusCounts> => {
      const supabase = getSupabase();
      const count = async (status: AssetStatus | null, archived = false) => {
        let q = supabase
          .from('assets')
          .select('id', { count: 'exact', head: true })
          .eq('organization_id', orgId);
        q = archived ? q.not('archived_at', 'is', null) : q.is('archived_at', null);
        if (status) q = q.eq('status', status);
        const { count: n, error } = await q;
        if (error) throw new AppError(error);
        return n ?? 0;
      };
      const [byStatus, archived] = await Promise.all([
        Promise.all(ASSET_STATUSES.map((s) => count(s))),
        count(null, true),
      ]);
      const result = { total: 0, archived } as StatusCounts;
      ASSET_STATUSES.forEach((s, i) => {
        result[s] = byStatus[i] ?? 0;
        result.total += byStatus[i] ?? 0;
      });
      return result;
    },
  });
}

export type RecentHistoryRow = AssetHistoryRow & {
  asset: { name: string; asset_tag: string } | null;
};

export function useRecentHistory(orgId: string) {
  return useQuery({
    queryKey: assetKeys.recentHistory(orgId),
    queryFn: async (): Promise<RecentHistoryRow[]> =>
      unwrap(
        await getSupabase()
          .from('asset_history')
          .select('*, asset:assets(name, asset_tag)')
          .eq('organization_id', orgId)
          .order('occurred_at', { ascending: false })
          .limit(20),
      ),
  });
}

export function useCreateAsset(orgId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (payload: CreateAssetPayload) =>
      unwrap(await getSupabase().rpc('create_asset', { p: payload })),
    onSuccess: (asset) => {
      queryClient.setQueryData(assetKeys.detail(orgId, asset.id), asset);
      void queryClient.invalidateQueries({ queryKey: assetKeys.all(orgId) });
    },
  });
}

async function patchAsset(orgId: string, id: string, update: AssetUpdate): Promise<AssetRow> {
  const row = unwrapMaybe(
    await getSupabase()
      .from('assets')
      .update(update)
      .eq('organization_id', orgId)
      .eq('id', id)
      .select('*')
      .maybeSingle(),
  );
  // RLS turns a forbidden update into "0 rows"; say so instead of pretending it worked.
  if (!row) throw new AppError({ code: 'P0001', message: 'NOT_AUTHORIZED' });
  return row;
}

export function useUpdateAsset(orgId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id, update }: { id: string; update: AssetUpdate }) =>
      patchAsset(orgId, id, update),
    onSuccess: (asset) => {
      queryClient.setQueryData(assetKeys.detail(orgId, asset.id), asset);
      void queryClient.invalidateQueries({ queryKey: assetKeys.all(orgId) });
    },
  });
}

export function useSetArchived(orgId: string) {
  const update = useUpdateAsset(orgId);
  return {
    ...update,
    mutate: (
      vars: { id: string; archived: boolean },
      options?: Parameters<typeof update.mutate>[1],
    ) =>
      update.mutate(
        // The server replaces the timestamp with its own clock; any value archives.
        {
          id: vars.id,
          update: { archived_at: vars.archived ? new Date().toISOString() : null },
        },
        options,
      ),
  };
}

export function useRotateQrToken(orgId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (assetId: string) =>
      unwrap(await getSupabase().rpc('rotate_qr_token', { p_asset_id: assetId })),
    onSuccess: (_result, assetId) => {
      void queryClient.invalidateQueries({ queryKey: assetKeys.detail(orgId, assetId) });
      void queryClient.invalidateQueries({ queryKey: assetKeys.history(orgId, assetId) });
      void queryClient.invalidateQueries({ queryKey: ['assets', orgId, 'byIds'] });
    },
  });
}

function useInvalidatePhotos(orgId: string) {
  const queryClient = useQueryClient();
  return (assetId: string) => {
    void queryClient.invalidateQueries({ queryKey: assetKeys.photos(orgId, assetId) });
    void queryClient.invalidateQueries({ queryKey: assetKeys.history(orgId, assetId) });
    void queryClient.invalidateQueries({ queryKey: assetKeys.detail(orgId, assetId) });
  };
}

/** Upload to asset-photos, then record the row; removes the file again if the row is refused. */
export function useUploadAssetPhoto(orgId: string) {
  const invalidate = useInvalidatePhotos(orgId);
  return useMutation({
    mutationFn: async (input: { assetId: string; file: File; makePrimary: boolean }) => {
      const supabase = getSupabase();
      const blob = await compressPhoto(input.file);
      const path = assetPhotoPath(orgId, input.assetId, crypto.randomUUID());
      const upload = await supabase.storage
        .from(ASSET_PHOTOS_BUCKET)
        .upload(path, blob, { contentType: 'image/jpeg', upsert: false });
      if (upload.error) throw new AppError(upload.error);
      const { error } = await supabase.from('asset_photos').insert({
        organization_id: orgId,
        asset_id: input.assetId,
        storage_path: path,
        is_primary: input.makePrimary,
      });
      if (error) {
        await supabase.storage.from(ASSET_PHOTOS_BUCKET).remove([path]);
        throw new AppError(error);
      }
    },
    onSettled: (_r, _e, input) => invalidate(input.assetId),
  });
}

export function useRemoveAssetPhoto(orgId: string) {
  const invalidate = useInvalidatePhotos(orgId);
  return useMutation({
    mutationFn: async (input: { assetId: string; photo: PhotoWithUrl }) => {
      const supabase = getSupabase();
      const rows = unwrap(
        await supabase.from('asset_photos').delete().eq('id', input.photo.id).select('id'),
      );
      if (rows.length === 0) throw new AppError({ code: 'P0001', message: 'NOT_AUTHORIZED' });
      // The row is the record; a leftover file is invisible and harmless.
      await supabase.storage.from(ASSET_PHOTOS_BUCKET).remove([input.photo.storagePath]);
    },
    onSettled: (_r, _e, input) => invalidate(input.assetId),
  });
}

export function useSetPrimaryPhoto(orgId: string) {
  const invalidate = useInvalidatePhotos(orgId);
  return useMutation({
    mutationFn: async (input: { assetId: string; photoId: string }) => {
      const rows = unwrap(
        await getSupabase()
          .from('asset_photos')
          .update({ is_primary: true })
          .eq('id', input.photoId)
          .select('id'),
      );
      if (rows.length === 0) throw new AppError({ code: 'P0001', message: 'NOT_AUTHORIZED' });
    },
    onSettled: (_r, _e, input) => invalidate(input.assetId),
  });
}
