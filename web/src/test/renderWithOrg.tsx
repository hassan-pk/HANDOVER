import type { ReactElement } from 'react';
import { render } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router';
import { OrgContext, type OrgState } from '../org/OrgContext';
import type { MemberRole, OrganizationRow } from '../lib/database.types';

/** Renders inside a router, a fresh query client and an organization context. */
export function renderWithOrg(ui: ReactElement, role: MemberRole = 'owner', memberId = 'me') {
  const membership = {
    memberId,
    role,
    organization: { id: 'org-1', name: 'Acme', timezone: 'UTC' } as OrganizationRow,
  };
  const value: OrgState = {
    memberships: [membership],
    current: membership,
    selectOrganization: () => undefined,
  };
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <OrgContext.Provider value={value}>{ui}</OrgContext.Provider>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}
