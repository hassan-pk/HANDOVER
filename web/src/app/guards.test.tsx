import { describe, expect, it } from 'vitest';
import { render, screen } from '@testing-library/react';
import { RequireRole } from './guards';
import { OrgContext, type OrgState } from '../org/OrgContext';
import type { MemberRole, OrganizationRow } from '../lib/database.types';

function renderAs(role: MemberRole) {
  const membership = {
    memberId: 'm',
    role,
    organization: { id: 'o', name: 'Acme' } as OrganizationRow,
  };
  const value: OrgState = {
    memberships: [membership],
    current: membership,
    selectOrganization: () => undefined,
  };
  render(
    <OrgContext.Provider value={value}>
      <RequireRole min="manager">
        <p>Secret page</p>
      </RequireRole>
    </OrgContext.Provider>,
  );
}

describe('RequireRole', () => {
  it.each(['owner', 'admin', 'manager'] as const)('shows manager pages to %s', (role) => {
    renderAs(role);
    expect(screen.getByText('Secret page')).toBeInTheDocument();
  });

  it('explains instead of rendering for members', () => {
    renderAs('member');
    expect(screen.queryByText('Secret page')).not.toBeInTheDocument();
    expect(screen.getByText('This page is for managers and above')).toBeInTheDocument();
    expect(screen.getByText(/Your role in Acme is Member/)).toBeInTheDocument();
  });
});
