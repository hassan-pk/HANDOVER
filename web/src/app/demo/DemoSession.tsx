import { useMemo, type ReactNode } from 'react';
import type { User } from '@supabase/supabase-js';
import { AuthContext, type AuthState } from '../../auth/AuthContext';
import { demoScenario } from '../../desk/demoApi';
import { demoData, DEMO_ORG_ID } from '../../desk/demoData';
import type { OrganizationRow } from '../../lib/database.types';
import { OrgContext, type OrgState } from '../../org/OrgContext';

/** Signed in as the sample person, without asking anyone. Signing out starts the sample again. */
export function DemoSession({ children }: { children: ReactNode }) {
  const me = useMemo(() => demoData(demoScenario()).me, []);
  const auth = useMemo<AuthState>(() => {
    const nothing = () => Promise.resolve();
    return {
      status: 'signedIn',
      session: null,
      user: { id: me.memberId, email: me.email ?? '' } as User,
      recovering: false,
      signIn: nothing,
      signOut: () => {
        window.location.assign('/?demo=sample');
        return Promise.resolve();
      },
      requestPasswordReset: nothing,
      updatePassword: nothing,
    };
  }, [me]);
  return <AuthContext value={auth}>{children}</AuthContext>;
}

/** Stands in for OrgProvider: one organization, already chosen. */
export function DemoOrganization({ children }: { children: ReactNode }) {
  const org = useMemo<OrgState>(() => {
    const data = demoData(demoScenario());
    const current = {
      memberId: data.me.memberId,
      role: data.me.role,
      organization: {
        id: DEMO_ORG_ID,
        name: data.organizationName,
        timezone: data.timeZone,
      } as OrganizationRow,
    };
    return { memberships: [current], current, selectOrganization: () => undefined };
  }, []);
  return <OrgContext value={org}>{children}</OrgContext>;
}
