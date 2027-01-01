import { useCallback, useMemo, useState, type ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { getSupabase } from '../lib/supabase';
import { unwrap } from '../lib/errors';
import type { MemberRole, OrganizationRow } from '../lib/database.types';
import { useAuth } from '../auth/AuthContext';
import { chooseOrganization, LAST_ORG_KEY, OrgContext, type Membership } from './OrgContext';
import { FullPageError, FullPageSpinner } from '../components/FullPage';
import { NoOrganization } from '../pages/NoOrganization';

function readRemembered(): string | null {
  try {
    return localStorage.getItem(LAST_ORG_KEY);
  } catch {
    return null;
  }
}

function useMemberships(userId: string | undefined) {
  return useQuery({
    queryKey: ['memberships', userId],
    enabled: Boolean(userId),
    queryFn: async (): Promise<Membership[]> => {
      const rows: { id: string; role: MemberRole; organization: OrganizationRow | null }[] = unwrap(
        await getSupabase()
          .from('organization_members')
          .select('id, role, organization:organizations(*)')
          .eq('user_id', userId ?? '')
          .eq('status', 'active'),
      );
      return rows
        .flatMap((row) =>
          row.organization && !row.organization.archived_at
            ? [{ memberId: row.id, role: row.role, organization: row.organization }]
            : [],
        )
        .sort((a, b) => a.organization.name.localeCompare(b.organization.name));
    },
  });
}

export function OrgProvider({ children }: { children: ReactNode }) {
  const { user } = useAuth();
  const memberships = useMemberships(user?.id);
  const [selectedId, setSelectedId] = useState<string | null>(readRemembered);

  const selectOrganization = useCallback((organizationId: string) => {
    setSelectedId(organizationId);
    try {
      localStorage.setItem(LAST_ORG_KEY, organizationId);
    } catch {
      // Storage may be unavailable (private mode); the choice still applies for this tab.
    }
  }, []);

  const list = memberships.data;
  const current = useMemo(
    () => (list ? chooseOrganization(list, selectedId) : null),
    [list, selectedId],
  );

  const value = useMemo(
    () => (current && list ? { memberships: list, current, selectOrganization } : null),
    [current, list, selectOrganization],
  );

  if (memberships.isPending) return <FullPageSpinner label="Loading your organizations" />;
  // Only without an answer from before: a refresh that fails in the background must not replace the
  // page, and with it a form that someone is filling in.
  if (memberships.isError && !list) {
    return <FullPageError error={memberships.error} onRetry={() => void memberships.refetch()} />;
  }
  if (!value) return <NoOrganization />;

  return <OrgContext.Provider value={value}>{children}</OrgContext.Provider>;
}
