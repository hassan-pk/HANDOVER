import { describe, expect, it } from 'vitest';
import { memberPermissions, type TeamTarget } from './roles';

const target = (role: TeamTarget['role'], status: TeamTarget['status'] = 'active'): TeamTarget => ({
  member_id: 't',
  role,
  status,
});
const owner = { memberId: 'o', role: 'owner' as const };
const admin = { memberId: 'a', role: 'admin' as const };

describe('team role matrix', () => {
  it('gives managers and members nothing', () => {
    for (const role of ['manager', 'member'] as const) {
      const p = memberPermissions({ memberId: 'x', role }, target('member'));
      expect(p).toMatchObject({ editDetails: false, roleOptions: [], changeStatus: false });
      expect(p.reason).toBeDefined();
    }
  });

  it('lets the owner do everything to others, including granting admin and transferring', () => {
    expect(memberPermissions(owner, target('manager'))).toEqual({
      editDetails: true,
      roleOptions: ['admin', 'member'],
      changeStatus: true,
      makeOwner: true,
    });
    expect(memberPermissions(owner, target('admin')).changeStatus).toBe(true);
    expect(memberPermissions(owner, target('member', 'suspended')).makeOwner).toBe(false);
  });

  it('limits admins to manager ↔ member and not other admins or the owner', () => {
    expect(memberPermissions(admin, target('member')).roleOptions).toEqual(['manager']);
    expect(memberPermissions(admin, target('member')).makeOwner).toBe(false);
    const onAdmin = memberPermissions(admin, target('admin'));
    expect(onAdmin).toMatchObject({ roleOptions: [], changeStatus: false, editDetails: true });
    const onOwner = memberPermissions(admin, target('owner'));
    expect(onOwner).toMatchObject({ roleOptions: [], changeStatus: false });
  });

  it('never lets you change your own role or status', () => {
    const self = memberPermissions(owner, { member_id: 'o', role: 'owner', status: 'active' });
    expect(self).toMatchObject({ roleOptions: [], changeStatus: false, editDetails: true });
  });

  it('only offers reactivation for removed members', () => {
    expect(memberPermissions(admin, target('member', 'removed'))).toMatchObject({
      editDetails: false,
      roleOptions: [],
      changeStatus: true,
    });
    expect(memberPermissions(admin, target('admin', 'removed')).changeStatus).toBe(false);
  });
});
