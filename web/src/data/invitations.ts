import { useQuery } from '@tanstack/react-query';
import { getSupabase } from '../lib/supabase';
import { AppError } from '../lib/errors';
import type { InvitationPublicPreview } from '../lib/database.types';
import { isValidInviteToken } from '../lib/invite';

/** invitation_public_preview: works without signing in (anon). */
export function useInvitationPreview(token: string | undefined) {
  const valid = isValidInviteToken(token);
  return useQuery({
    queryKey: ['invitation-preview', token],
    enabled: valid,
    staleTime: 60 * 1000,
    queryFn: async (): Promise<InvitationPublicPreview> => {
      const { data, error } = await getSupabase().rpc('invitation_public_preview', {
        p_token: token as string,
      });
      if (error) throw new AppError(error);
      return data;
    },
  });
}
