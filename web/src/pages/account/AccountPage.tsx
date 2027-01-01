import { useAuth } from '../../auth/AuthContext';
import { useOrg } from '../../org/OrgContext';
import { ROLE_LABEL } from '../../lib/roles';
import { Card, PageHeader } from '../../components/Card';
import { DeleteAccount } from './DeleteAccount';

export default function AccountPage() {
  const { user } = useAuth();
  const { memberships } = useOrg();
  return (
    <>
      <PageHeader
        title="Your account"
        description="Your sign-in and the organizations you belong to."
      />
      <div className="max-w-3xl space-y-6">
        <Card title="Profile">
          <dl className="grid gap-4 sm:grid-cols-2">
            <div>
              <dt className="text-sm font-medium text-ink-muted">Email</dt>
              <dd className="mt-1 text-[15px] text-ink">{user?.email ?? '—'}</dd>
            </div>
            <div>
              <dt className="text-sm font-medium text-ink-muted">Organizations</dt>
              <dd className="mt-1 text-[15px] text-ink">
                <ul>
                  {memberships.map((m) => (
                    <li key={m.organization.id}>
                      {m.organization.name} · {ROLE_LABEL[m.role]}
                    </li>
                  ))}
                </ul>
              </dd>
            </div>
          </dl>
          <p className="mt-4 text-[15px] text-ink-muted">
            Change your name, phone and photo in the Handover app. Reset your password from the
            sign-in page.
          </p>
        </Card>
        <DeleteAccount />
      </div>
    </>
  );
}
