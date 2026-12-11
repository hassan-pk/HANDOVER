import { useAuth } from '../auth/AuthContext';
import { Button } from '../components/Button';
import { AuthLayout } from './AuthLayout';

export function NoOrganization() {
  const { user, signOut } = useAuth();
  return (
    <AuthLayout
      title="You’re not in an organization yet"
      subtitle={<>Signed in as {user?.email}</>}
    >
      <div className="space-y-4 text-sm text-ink-muted">
        <p>
          Create your organization in the Handover Android app, or ask an owner or admin to invite
          you. Once you’ve joined, reload this page.
        </p>
        <div className="flex gap-2">
          <Button onClick={() => window.location.reload()}>Reload</Button>
          <Button variant="secondary" onClick={() => void signOut()}>
            Sign out
          </Button>
        </div>
      </div>
    </AuthLayout>
  );
}
