import { useState } from 'react';
import { useAuth } from '../auth/AuthContext';
import { Button } from '../components/Button';
import { AuthLayout } from './AuthLayout';
import { DeleteAccount } from './account/DeleteAccount';

export function NoOrganization() {
  const { user, signOut } = useAuth();
  const [leaving, setLeaving] = useState(false);
  return (
    <AuthLayout
      title="You’re not in an organization yet"
      subtitle={<>Signed in as {user?.email}</>}
    >
      <div className="space-y-6 text-sm text-ink-muted">
        <p>
          Create your organization in the Handover Android app, or ask an owner or admin to invite
          you. Once you’ve joined, reload this page.
        </p>
        <div className="flex flex-wrap gap-2">
          <Button onClick={() => window.location.reload()}>Reload</Button>
          <Button variant="secondary" onClick={() => void signOut()}>
            Sign out
          </Button>
        </div>
        {leaving ? (
          <DeleteAccount />
        ) : (
          <p className="border-t border-outline-variant pt-4">
            Don’t need Handover any more?{' '}
            <button
              type="button"
              className="min-h-11 font-medium text-brand-700 underline underline-offset-2"
              onClick={() => setLeaving(true)}
            >
              Delete your account
            </button>
          </p>
        )}
      </div>
    </AuthLayout>
  );
}
