import { useMemo } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getSupabase } from '../lib/supabase';
import { unwrap } from '../lib/errors';
import { orgKeys } from './organization';
import type {
  DepartmentRow,
  LocationRow,
  MemberRole,
  MemberStatus,
  TeamOverview,
} from '../lib/database.types';

export const teamKeys = {
  overview: (orgId: string) => ['org', orgId, 'teamOverview'] as const,
  namedAll: (orgId: string, kind: 'departments' | 'locations') =>
    ['org', orgId, kind, 'all'] as const,
};

/** team_overview: every member (all statuses), with assets held and plan usage. */
export function useTeamOverview(orgId: string) {
  return useQuery({
    queryKey: teamKeys.overview(orgId),
    staleTime: 60 * 1000,
    queryFn: async (): Promise<TeamOverview> =>
      unwrap(await getSupabase().rpc('team_overview', { p_organization_id: orgId })),
  });
}

/** member id → display name, including suspended, removed and deleted members. */
export function useMemberNames(orgId: string): Map<string, string> {
  const team = useTeamOverview(orgId);
  return useMemo(
    () => new Map((team.data?.members ?? []).map((m) => [m.member_id, m.full_name])),
    [team.data],
  );
}

function useInvalidateTeam(orgId: string) {
  const queryClient = useQueryClient();
  return () => {
    void queryClient.invalidateQueries({ queryKey: teamKeys.overview(orgId) });
    void queryClient.invalidateQueries({ queryKey: orgKeys.members(orgId) });
    void queryClient.invalidateQueries({ queryKey: ['memberships'] });
  };
}

export type MemberUpdate = {
  memberId: string;
  role?: Exclude<MemberRole, 'owner'>;
  /** A department id, or null to clear it; undefined leaves it unchanged. */
  departmentId?: string | null;
  /** '' clears; undefined leaves unchanged. */
  jobTitle?: string;
  employeeCode?: string;
};

export function useUpdateMember(orgId: string) {
  const invalidate = useInvalidateTeam(orgId);
  return useMutation({
    mutationFn: async (u: MemberUpdate) =>
      unwrap(
        await getSupabase().rpc('update_member', {
          p_member_id: u.memberId,
          p_role: u.role ?? null,
          p_department_id: u.departmentId ?? null,
          p_clear_department: u.departmentId === null,
          // The RPC treats a blank string as "clear" and null as "unchanged".
          p_job_title: u.jobTitle === undefined ? null : u.jobTitle.trim(),
          p_employee_code: u.employeeCode === undefined ? null : u.employeeCode.trim(),
        }),
      ),
    onSuccess: invalidate,
  });
}

export function useSetMemberStatus(orgId: string) {
  const invalidate = useInvalidateTeam(orgId);
  return useMutation({
    mutationFn: async (input: { memberId: string; status: MemberStatus }) =>
      unwrap(
        await getSupabase().rpc('set_member_status', {
          p_member_id: input.memberId,
          p_status: input.status,
        }),
      ),
    onSuccess: invalidate,
  });
}

export function useTransferOwnership(orgId: string) {
  const invalidate = useInvalidateTeam(orgId);
  return useMutation({
    mutationFn: async (newOwnerMemberId: string) =>
      unwrap(
        await getSupabase().rpc('transfer_ownership', {
          p_organization_id: orgId,
          p_new_owner_member_id: newOwnerMemberId,
        }),
      ),
    onSuccess: invalidate,
  });
}

type NamedKind = 'departments' | 'locations';

/** Departments or locations including archived ones (for archive / restore). */
export function useNamedAll(orgId: string, kind: NamedKind, enabled = true) {
  return useQuery({
    queryKey: teamKeys.namedAll(orgId, kind),
    enabled,
    queryFn: async (): Promise<(DepartmentRow | LocationRow)[]> => {
      const supabase = getSupabase();
      return kind === 'departments'
        ? unwrap(
            await supabase
              .from('departments')
              .select('*')
              .eq('organization_id', orgId)
              .order('name'),
          )
        : unwrap(
            await supabase.from('locations').select('*').eq('organization_id', orgId).order('name'),
          );
    },
  });
}

export function useArchiveNamed(orgId: string, kind: NamedKind) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async ({ id, archived }: { id: string; archived: boolean }) => {
      const supabase = getSupabase();
      if (kind === 'departments') {
        return unwrap(
          archived
            ? await supabase.rpc('archive_department', { p_department_id: id })
            : await supabase.rpc('restore_department', { p_department_id: id }),
        );
      }
      return unwrap(
        archived
          ? await supabase.rpc('archive_location', { p_location_id: id })
          : await supabase.rpc('restore_location', { p_location_id: id }),
      );
    },
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['org', orgId, kind] });
      if (kind === 'departments') {
        void queryClient.invalidateQueries({ queryKey: teamKeys.overview(orgId) });
        void queryClient.invalidateQueries({ queryKey: orgKeys.members(orgId) });
        void queryClient.invalidateQueries({ queryKey: orgKeys.invitations(orgId) });
      }
    },
  });
}
