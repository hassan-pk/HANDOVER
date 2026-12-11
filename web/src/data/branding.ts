import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { FunctionsHttpError } from '@supabase/supabase-js';
import { getSupabase } from '../lib/supabase';
import { AppError, unwrap, unwrapMaybe } from '../lib/errors';
import { logoPath } from '../lib/uploads';
import type { AccountDeletionPreflight, DeletionBlocker } from '../lib/database.types';

export const BRANDING_BUCKET = 'org-branding';

export const brandingKeys = {
  branding: (orgId: string) => ['org', orgId, 'branding'] as const,
  billing: (orgId: string) => ['org', orgId, 'billing'] as const,
  logoUrl: (orgId: string, path: string | null) => ['org', orgId, 'logoUrl', path] as const,
};

export function useBranding(orgId: string) {
  return useQuery({
    queryKey: brandingKeys.branding(orgId),
    queryFn: async () =>
      unwrap(await getSupabase().rpc('organization_branding', { p_organization_id: orgId })),
  });
}

export function useBillingStatus(orgId: string) {
  return useQuery({
    queryKey: brandingKeys.billing(orgId),
    staleTime: 5 * 60 * 1000,
    queryFn: async () =>
      unwrap(await getSupabase().rpc('billing_status', { p_organization_id: orgId })),
  });
}

/** Short-lived signed URL for the stored logo; the key includes a version so replacements show. */
export function useLogoUrl(orgId: string, path: string | null, version: number) {
  return useQuery({
    queryKey: [...brandingKeys.logoUrl(orgId, path), version],
    enabled: Boolean(path),
    staleTime: 45 * 60 * 1000,
    queryFn: async () => {
      const { data, error } = await getSupabase()
        .storage.from(BRANDING_BUCKET)
        .createSignedUrl(path ?? '', 60 * 60);
      if (error) throw new AppError(error);
      return data.signedUrl;
    },
  });
}

async function patchOrganization(
  orgId: string,
  update: { logo_path?: string | null; brand_color?: string | null },
) {
  const row = unwrapMaybe(
    await getSupabase()
      .from('organizations')
      .update(update)
      .eq('id', orgId)
      .select('id')
      .maybeSingle(),
  );
  if (!row) throw new AppError({ code: 'P0001', message: 'NOT_AUTHORIZED' });
}

function useInvalidateBranding(orgId: string) {
  const queryClient = useQueryClient();
  return () => {
    void queryClient.invalidateQueries({ queryKey: brandingKeys.branding(orgId) });
    void queryClient.invalidateQueries({ queryKey: ['memberships'] });
  };
}

/** Upload (upsert) the logo at its fixed path, record it, and drop a logo with another extension. */
export function useUploadLogo(orgId: string) {
  const invalidate = useInvalidateBranding(orgId);
  return useMutation({
    mutationFn: async ({ file, previousPath }: { file: File; previousPath: string | null }) => {
      const supabase = getSupabase();
      const path = logoPath(orgId, file.type);
      const { error } = await supabase.storage
        .from(BRANDING_BUCKET)
        .upload(path, file, { upsert: true, contentType: file.type, cacheControl: '60' });
      if (error) throw new AppError(error);
      await patchOrganization(orgId, { logo_path: path });
      if (previousPath && previousPath !== path) {
        // Best effort: an orphaned old file is harmless and can be removed later.
        await supabase.storage.from(BRANDING_BUCKET).remove([previousPath]);
      }
      return path;
    },
    onSuccess: invalidate,
  });
}

export function useRemoveLogo(orgId: string) {
  const invalidate = useInvalidateBranding(orgId);
  return useMutation({
    mutationFn: async (path: string) => {
      await patchOrganization(orgId, { logo_path: null });
      const { error } = await getSupabase().storage.from(BRANDING_BUCKET).remove([path]);
      if (error) throw new AppError(error);
    },
    onSuccess: invalidate,
  });
}

export function useSetBrandColor(orgId: string) {
  const invalidate = useInvalidateBranding(orgId);
  return useMutation({
    mutationFn: (color: string | null) => patchOrganization(orgId, { brand_color: color }),
    onSuccess: invalidate,
  });
}

// ── Account deletion ────────────────────────────────────────────────────────

export function useDeletionPreflight() {
  return useQuery({
    queryKey: ['account', 'deletionPreflight'],
    staleTime: 0,
    queryFn: async (): Promise<AccountDeletionPreflight> =>
      unwrap(await getSupabase().rpc('account_deletion_preflight')),
  });
}

export class AccountDeletionRefused extends Error {
  constructor(
    readonly code: string,
    message: string,
    readonly blockers: DeletionBlocker[],
  ) {
    super(message);
    this.name = 'AccountDeletionRefused';
  }
}

/** Calls the delete-account Edge Function with the user's session (account-deletion.md). */
export async function deleteAccount(): Promise<void> {
  const result = await getSupabase().functions.invoke<{ deleted: boolean }>('delete-account', {
    body: { confirm: 'DELETE' },
  });
  const error: unknown = result.error;
  if (!error) return;
  if (error instanceof FunctionsHttpError) {
    const response = error.context as Response;
    let body: { error?: { code?: string; message?: string }; blockers?: DeletionBlocker[] } = {};
    try {
      body = (await response.json()) as typeof body;
    } catch {
      // Not JSON; fall through to the generic message.
    }
    const code = body.error?.code ?? `HTTP_${response.status}`;
    const message = body.error?.message ?? 'The account could not be deleted.';
    if (response.status === 409)
      throw new AccountDeletionRefused(code, message, body.blockers ?? []);
    if (code === 'DELETION_INCOMPLETE') {
      throw new AppError({
        message: 'Your data was removed, but the last step failed. Try again to finish.',
      });
    }
    throw new AppError({ message });
  }
  throw new AppError(error);
}
