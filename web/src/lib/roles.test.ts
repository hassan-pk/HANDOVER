import { describe, expect, it } from 'vitest';
import type { MemberRole } from './database.types';
import { can, hasRoleAtLeast, invitableRoles } from './roles';

const ROLES: MemberRole[] = ['owner', 'admin', 'manager', 'member'];

function allowed(check: (role: MemberRole) => boolean) {
  return ROLES.filter(check);
}

describe('role gating mirrors the RLS policies', () => {
  it('ranks roles', () => {
    expect(hasRoleAtLeast('owner', 'admin')).toBe(true);
    expect(hasRoleAtLeast('manager', 'admin')).toBe(false);
    expect(hasRoleAtLeast(null, 'member')).toBe(false);
    expect(hasRoleAtLeast(undefined, 'member')).toBe(false);
  });

  it('assets and locations: owner, admin, manager', () => {
    expect(allowed(can.manageAssets)).toEqual(['owner', 'admin', 'manager']);
    expect(allowed(can.manageLocations)).toEqual(['owner', 'admin', 'manager']);
  });

  it('departments, invitations and organization settings: owner, admin', () => {
    expect(allowed(can.manageDepartments)).toEqual(['owner', 'admin']);
    expect(allowed(can.manageTeam)).toEqual(['owner', 'admin']);
    expect(allowed(can.editOrganization)).toEqual(['owner', 'admin']);
  });

  it('members get a read-only dashboard', () => {
    expect(allowed(can.isReadOnly)).toEqual(['member']);
  });

  it('invitations never grant owner, and only the owner invites admins', () => {
    for (const role of ROLES) expect(invitableRoles(role)).not.toContain('owner');
    expect(ROLES.filter((role) => invitableRoles(role).includes('admin'))).toEqual(['owner']);
  });
});
