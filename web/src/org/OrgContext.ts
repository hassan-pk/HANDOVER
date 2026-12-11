import { createContext, useContext } from 'react';
import type { MemberRole, OrganizationRow } from '../lib/database.types';

export type Membership = {
  memberId: string;
  role: MemberRole;
  organization: OrganizationRow;
};

export type OrgState = {
  memberships: Membership[];
  current: Membership;
  selectOrganization: (organizationId: string) => void;
};

export const OrgContext = createContext<OrgState | null>(null);

/** The selected organization and the caller's role in it. Only usable inside the app shell. */
export function useOrg(): OrgState {
  const value = useContext(OrgContext);
  if (!value) throw new Error('useOrg must be used inside <OrgProvider>.');
  return value;
}

export const LAST_ORG_KEY = 'handover.web.lastOrganizationId';

/** Picks the remembered organization if the user still belongs to it, else the first by name. */
export function chooseOrganization(
  memberships: readonly Membership[],
  remembered: string | null,
): Membership | null {
  if (memberships.length === 0) return null;
  return memberships.find((m) => m.organization.id === remembered) ?? memberships[0] ?? null;
}
