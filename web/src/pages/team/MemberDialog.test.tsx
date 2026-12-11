import { describe, expect, it, vi } from 'vitest';
import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemberDialog } from './MemberDialog';
import { renderWithOrg } from '../../test/renderWithOrg';
import type { MemberRole, TeamOverviewMember } from '../../lib/database.types';

function member(role: MemberRole, overrides: Partial<TeamOverviewMember> = {}): TeamOverviewMember {
  return {
    member_id: 'target',
    user_id: 'u',
    full_name: 'Dana Field',
    email: 'dana@example.com',
    avatar_path: null,
    role,
    status: 'active',
    department_id: null,
    department_name: null,
    job_title: null,
    employee_code: null,
    joined_at: '2026-01-01T00:00:00Z',
    assets_held: 0,
    ...overrides,
  };
}

function open(actor: MemberRole, target: TeamOverviewMember) {
  renderWithOrg(
    <MemberDialog member={target} departments={[]} onClose={vi.fn()} onDone={vi.fn()} />,
    actor,
  );
}

describe('MemberDialog role gating', () => {
  it('lets the owner grant admin and transfer ownership', () => {
    open('owner', member('manager'));
    const role = screen.getByRole('combobox', { name: 'Role' });
    expect([...(role as HTMLSelectElement).options].map((o) => o.value)).toEqual([
      'manager',
      'admin',
      'member',
    ]);
    expect(screen.getByRole('button', { name: 'Make owner…' })).toBeInTheDocument();
  });

  it('limits admins to manager ↔ member', () => {
    open('admin', member('member'));
    const role = screen.getByRole('combobox', { name: 'Role' });
    expect([...(role as HTMLSelectElement).options].map((o) => o.value)).toEqual([
      'member',
      'manager',
    ]);
    expect(screen.queryByRole('button', { name: 'Make owner…' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Suspend' })).toBeInTheDocument();
  });

  it('explains why an admin cannot change another admin', () => {
    open('admin', member('admin'));
    expect(
      screen.getByText('Only the owner can change another admin’s role or status.'),
    ).toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: 'Role' })).toBeDisabled();
    expect(screen.queryByRole('button', { name: 'Suspend' })).not.toBeInTheDocument();
  });

  it('requires typing the name before transferring ownership', async () => {
    const user = userEvent.setup();
    open('owner', member('admin'));
    await user.click(screen.getByRole('button', { name: 'Make owner…' }));
    const confirm = screen.getByRole('button', { name: 'Transfer ownership' });
    expect(confirm).toBeDisabled();
    await user.type(screen.getByRole('textbox', { name: /Type “Dana Field”/ }), 'Dana Fiel');
    expect(confirm).toBeDisabled();
    await user.type(screen.getByRole('textbox', { name: /Type “Dana Field”/ }), 'd');
    expect(confirm).toBeEnabled();
  });

  it('warns before suspending someone who holds assets', async () => {
    const user = userEvent.setup();
    open('owner', member('member', { assets_held: 2 }));
    await user.click(screen.getByRole('button', { name: 'Suspend' }));
    expect(screen.getByText('Dana Field holds 2 assets')).toBeInTheDocument();
  });

  it('only offers reactivation for removed members', () => {
    open('owner', member('member', { status: 'removed' }));
    expect(screen.getByRole('button', { name: 'Reactivate' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Save changes' })).not.toBeInTheDocument();
  });
});
