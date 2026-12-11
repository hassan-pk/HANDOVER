import type { MemberRole } from './database.types';

const RANK: Record<MemberRole, number> = { owner: 3, admin: 2, manager: 1, member: 0 };

export function hasRoleAtLeast(role: MemberRole | null | undefined, min: MemberRole): boolean {
  if (!role) return false;
  return RANK[role] >= RANK[min];
}

/** Capabilities mirror docs/HANDOVER_PROPOSAL.md §1.6 and the RLS policies in the migrations. */
export const can = {
  /** create_asset, assets update, archive/restore, rotate_qr_token, print labels. */
  manageAssets: (role: MemberRole | null | undefined) => hasRoleAtLeast(role, 'manager'),
  /** locations insert/update policies: owner, admin, manager. */
  manageLocations: (role: MemberRole | null | undefined) => hasRoleAtLeast(role, 'manager'),
  /** departments insert/update policies: owner, admin. */
  manageDepartments: (role: MemberRole | null | undefined) => hasRoleAtLeast(role, 'admin'),
  /** create_invitation / revoke_invitation, organization_invitations select. */
  manageTeam: (role: MemberRole | null | undefined) => hasRoleAtLeast(role, 'admin'),
  /** organizations update policy: owner, admin. */
  editOrganization: (role: MemberRole | null | undefined) => hasRoleAtLeast(role, 'admin'),
  /** The dashboard is built for managers and above; members get a read-only view. */
  isReadOnly: (role: MemberRole | null | undefined) => !hasRoleAtLeast(role, 'manager'),
};

export const ROLE_LABEL: Record<MemberRole, string> = {
  owner: 'Owner',
  admin: 'Admin',
  manager: 'Manager',
  member: 'Member',
};

/** Roles an invitation may grant (the RPC rejects 'owner'). */
export const INVITABLE_ROLES: readonly Exclude<MemberRole, 'owner'>[] = [
  'admin',
  'manager',
  'member',
];
