import type { ReactNode } from 'react';
import { Navigate, useLocation } from 'react-router';
import { useAuth } from '../auth/AuthContext';
import { useOrg } from '../org/OrgContext';
import type { MemberRole } from '../lib/database.types';
import { hasRoleAtLeast, ROLE_LABEL } from '../lib/roles';
import { FullPageSpinner } from '../components/FullPage';
import { EmptyState } from '../components/Card';

/** Signed-in users only; remembers where they were going. */
export function RequireAuth({ children }: { children: ReactNode }) {
  const { status, recovering } = useAuth();
  const location = useLocation();
  if (status === 'loading') return <FullPageSpinner label="Checking your session" />;
  if (status === 'signedOut') {
    return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  }
  if (recovering) return <Navigate to="/reset-password/update" replace />;
  return <>{children}</>;
}

/** Hides a page from roles below `min`. The database enforces the same rule regardless. */
export function RequireRole({ min, children }: { min: MemberRole; children: ReactNode }) {
  const { current } = useOrg();
  if (!hasRoleAtLeast(current.role, min)) {
    return (
      <EmptyState title="This page is for managers and above">
        Your role in {current.organization.name} is {ROLE_LABEL[current.role]}. Ask an owner or
        admin if you need more access.
      </EmptyState>
    );
  }
  return <>{children}</>;
}
