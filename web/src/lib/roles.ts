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
  /** Reports, analytics, the discrepancy queue, resolve_discrepancy, import_assets. */
  viewReports: (role: MemberRole | null | undefined) => hasRoleAtLeast(role, 'manager'),
  /** Logo upload and brand colour (organizations update policy + org-branding storage). */
  editBranding: (role: MemberRole | null | undefined) => hasRoleAtLeast(role, 'admin'),
  /** The dashboard is built for managers and above; members get a read-only view. */
  isReadOnly: (role: MemberRole | null | undefined) => !hasRoleAtLeast(role, 'manager'),
};

export const ROLE_LABEL: Record<MemberRole, string> = {
  owner: 'Owner',
  admin: 'Admin',
  manager: 'Manager',
  member: 'Member',
};

/** Roles this person may invite someone as: only an owner can invite an admin. */
export function invitableRoles(actor: MemberRole): readonly Exclude<MemberRole, 'owner'>[] {
  if (actor === 'owner') return ['admin', 'manager', 'member'];
  return actor === 'admin' ? ['manager', 'member'] : [];
}

export type TeamActor = { memberId: string; role: MemberRole };
export type TeamTarget = {
  member_id: string;
  role: MemberRole;
  status: 'active' | 'suspended' | 'removed';
};

export type MemberPermissions = {
  /** Department, job title and employee code. */
  editDetails: boolean;
  /** Roles the actor may set on the target (excluding the target's current role). */
  roleOptions: Exclude<MemberRole, 'owner'>[];
  /** Suspend, remove or reactivate. */
  changeStatus: boolean;
  /** Make the target the owner. */
  makeOwner: boolean;
  /** Why something is not allowed, for the UI. */
  reason?: string;
};

/**
 * The team role matrix (docs/api/team.md §Role matrix). The RPCs enforce the same rules; the UI
 * uses this to hide or disable actions with an explanation.
 */
export function memberPermissions(actor: TeamActor, target: TeamTarget): MemberPermissions {
  const none: MemberPermissions = {
    editDetails: false,
    roleOptions: [],
    changeStatus: false,
    makeOwner: false,
  };
  if (!hasRoleAtLeast(actor.role, 'admin')) {
    return { ...none, reason: 'Only owners and admins can change members.' };
  }
  if (actor.memberId === target.member_id) {
    return {
      ...none,
      editDetails: true,
      reason: 'You can’t change your own role or status. Ask another owner or admin.',
    };
  }
  if (target.status === 'removed') {
    return {
      ...none,
      changeStatus: target.role !== 'owner' && (actor.role === 'owner' || target.role !== 'admin'),
      reason: 'Removed members can only be reactivated.',
    };
  }
  if (target.role === 'owner') {
    return {
      ...none,
      editDetails: true,
      reason: 'The owner’s role changes only when they transfer ownership.',
    };
  }
  if (actor.role === 'owner') {
    const roles: Exclude<MemberRole, 'owner'>[] = ['admin', 'manager', 'member'];
    return {
      editDetails: true,
      roleOptions: roles.filter((r) => r !== target.role),
      changeStatus: true,
      makeOwner: target.status === 'active',
    };
  }
  // Admin acting on someone else.
  if (target.role === 'admin') {
    return {
      ...none,
      editDetails: true,
      reason: 'Only the owner can change another admin’s role or status.',
    };
  }
  return {
    editDetails: true,
    roleOptions: (['manager', 'member'] as const).filter((r) => r !== target.role),
    changeStatus: true,
    makeOwner: false,
  };
}
