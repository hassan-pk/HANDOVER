import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getSupabase } from '../lib/supabase';
import { AppError, unwrap, unwrapMaybe } from '../lib/errors';
import type {
  DepartmentRow,
  LocationRow,
  MemberRole,
  OrganizationInvitationRow,
  OrganizationUpdate,
} from '../lib/database.types';

export const orgKeys = {
  locations: (orgId: string) => ['org', orgId, 'locations'] as const,
  departments: (orgId: string) => ['org', orgId, 'departments'] as const,
  members: (orgId: string) => ['org', orgId, 'members'] as const,
  invitations: (orgId: string) => ['org', orgId, 'invitations'] as const,
  subscription: (orgId: string) => ['org', orgId, 'subscription'] as const,
};

export function useLocations(orgId: string) {
  return useQuery({
    queryKey: orgKeys.locations(orgId),
    staleTime: 5 * 60 * 1000,
    queryFn: async (): Promise<LocationRow[]> =>
      unwrap(
        await getSupabase()
          .from('locations')
          .select('*')
          .eq('organization_id', orgId)
          .is('archived_at', null)
          .order('name'),
      ),
  });
}

export function useDepartments(orgId: string) {
  return useQuery({
    queryKey: orgKeys.departments(orgId),
    staleTime: 5 * 60 * 1000,
    queryFn: async (): Promise<DepartmentRow[]> =>
      unwrap(
        await getSupabase()
          .from('departments')
          .select('*')
          .eq('organization_id', orgId)
          .is('archived_at', null)
          .order('name'),
      ),
  });
}

export type TeamMember = {
  id: string;
  role: MemberRole;
  status: 'active' | 'suspended' | 'removed';
  jobTitle: string | null;
  joinedAt: string;
  departmentId: string | null;
  fullName: string;
  email: string;
  departmentName: string | null;
};

type MemberJoinRow = {
  id: string;
  role: MemberRole;
  status: 'active' | 'suspended' | 'removed';
  job_title: string | null;
  joined_at: string;
  department_id: string | null;
  profile: { full_name: string; email: string } | null;
  department: { name: string } | null;
};

export function useMembers(orgId: string) {
  return useQuery({
    queryKey: orgKeys.members(orgId),
    staleTime: 60 * 1000,
    queryFn: async (): Promise<TeamMember[]> => {
      // Embedded rows can be null at runtime (nullable FK, or a row hidden by RLS).
      const rows: MemberJoinRow[] = unwrap(
        await getSupabase()
          .from('organization_members')
          .select(
            'id, role, status, job_title, joined_at, department_id, profile:profiles(full_name, email), department:departments(name)',
          )
          .eq('organization_id', orgId)
          .neq('status', 'removed'),
      );
      return rows
        .map((r) => ({
          id: r.id,
          role: r.role,
          status: r.status,
          jobTitle: r.job_title,
          joinedAt: r.joined_at,
          departmentId: r.department_id,
          fullName: r.profile?.full_name ?? 'Unknown',
          email: r.profile?.email ?? '',
          departmentName: r.department?.name ?? null,
        }))
        .sort((a, b) => a.fullName.localeCompare(b.fullName));
    },
  });
}

/** Columns app users may read; `token_hash` is not granted and must never be requested. */
const INVITATION_COLUMNS =
  'id, organization_id, email, role, department_id, status, invited_by, expires_at, accepted_member_id, created_at, updated_at, email_status, email_error, email_queued_at, email_sent_at, email_send_count';

export function useInvitations(orgId: string, enabled: boolean) {
  return useQuery({
    queryKey: orgKeys.invitations(orgId),
    enabled,
    // While an email is being sent, follow it until it is delivered or fails.
    refetchInterval: (query) =>
      query.state.data?.some((i) => i.email_status === 'queued') ? 4000 : false,
    queryFn: async (): Promise<OrganizationInvitationRow[]> =>
      unwrap(
        await getSupabase()
          .from('organization_invitations')
          .select(INVITATION_COLUMNS)
          .eq('organization_id', orgId)
          .eq('status', 'pending')
          .order('created_at', { ascending: false }),
      ),
  });
}

export function useCreateInvitation(orgId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (input: {
      email: string;
      role: Exclude<MemberRole, 'owner'>;
      departmentId: string | null;
    }) =>
      unwrap(
        await getSupabase().rpc('create_invitation', {
          p_organization_id: orgId,
          p_email: input.email.trim(),
          p_role: input.role,
          p_department_id: input.departmentId,
        }),
      ),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: orgKeys.invitations(orgId) });
      // Pending invitations count toward the seat usage shown by team_overview.
      void queryClient.invalidateQueries({ queryKey: ['org', orgId, 'teamOverview'] });
    },
  });
}

/**
 * Sends a pending invitation again (at most once a minute). The server issues a new link, so the
 * previous one stops working; the new token is returned for the share-link fallback.
 */
export function useResendInvitation(orgId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (invitationId: string) =>
      unwrap(await getSupabase().rpc('resend_invitation', { p_invitation_id: invitationId })),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: orgKeys.invitations(orgId) });
    },
  });
}

export function useRevokeInvitation(orgId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (invitationId: string) => {
      const { error } = await getSupabase().rpc('revoke_invitation', {
        p_invitation_id: invitationId,
      });
      if (error) throw new AppError(error);
    },
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: orgKeys.invitations(orgId) });
      // Pending invitations count toward the seat usage shown by team_overview.
      void queryClient.invalidateQueries({ queryKey: ['org', orgId, 'teamOverview'] });
    },
  });
}

export function useSubscription(orgId: string) {
  return useQuery({
    queryKey: orgKeys.subscription(orgId),
    staleTime: 5 * 60 * 1000,
    queryFn: async () =>
      unwrapMaybe(
        await getSupabase()
          .from('subscriptions')
          .select(
            'id, organization_id, tier, status, provider, product_id, current_period_end, created_at, updated_at',
          )
          .eq('organization_id', orgId)
          .maybeSingle(),
      ),
  });
}

export function useUpdateOrganization(orgId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (update: OrganizationUpdate) => {
      const row = unwrapMaybe(
        await getSupabase()
          .from('organizations')
          .update(update)
          .eq('id', orgId)
          .select('*')
          .maybeSingle(),
      );
      if (!row) throw new AppError({ code: 'P0001', message: 'NOT_AUTHORIZED' });
      return row;
    },
    onSuccess: () => void queryClient.invalidateQueries({ queryKey: ['memberships'] }),
  });
}

type NamedKind = 'departments' | 'locations';

export function useCreateNamed(orgId: string, kind: NamedKind) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (input: { name: string; address?: string | null }) => {
      const supabase = getSupabase();
      if (kind === 'departments') {
        const { error } = await supabase
          .from('departments')
          .insert({ organization_id: orgId, name: input.name.trim() });
        if (error) throw new AppError(error);
      } else {
        const { error } = await supabase.from('locations').insert({
          organization_id: orgId,
          name: input.name.trim(),
          address: input.address?.trim() || null,
        });
        if (error) throw new AppError(error);
      }
    },
    onSuccess: () => void queryClient.invalidateQueries({ queryKey: ['org', orgId, kind] }),
  });
}

export function useRenameNamed(orgId: string, kind: NamedKind) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (input: { id: string; name: string; address?: string | null }) => {
      const supabase = getSupabase();
      const result =
        kind === 'departments'
          ? await supabase
              .from('departments')
              .update({ name: input.name.trim() })
              .eq('id', input.id)
              .eq('organization_id', orgId)
              .select('id')
          : await supabase
              .from('locations')
              .update({
                name: input.name.trim(),
                address: input.address?.trim() || null,
              })
              .eq('id', input.id)
              .eq('organization_id', orgId)
              .select('id');
      const rows = unwrap(result);
      if (rows.length === 0) throw new AppError({ code: 'P0001', message: 'NOT_AUTHORIZED' });
    },
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['org', orgId, kind] });
      if (kind === 'departments')
        void queryClient.invalidateQueries({ queryKey: orgKeys.members(orgId) });
    },
  });
}
