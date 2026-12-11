import { useState } from 'react';
import { Link } from 'react-router';
import { useAuth } from '../../auth/AuthContext';
import { useOrg } from '../../org/OrgContext';
import { AccountDeletionRefused, deleteAccount, useDeletionPreflight } from '../../data/branding';
import { ROLE_LABEL } from '../../lib/roles';
import { Card, PageHeader } from '../../components/Card';
import { Alert, ErrorAlert } from '../../components/Alert';
import { Button } from '../../components/Button';
import { TextField } from '../../components/Field';
import { LoadingBlock } from '../../components/Loading';
import type { DeletionBlocker } from '../../lib/database.types';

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
              <dt className="text-xs font-medium text-ink-muted">Email</dt>
              <dd className="mt-1 text-sm text-ink">{user?.email ?? '—'}</dd>
            </div>
            <div>
              <dt className="text-xs font-medium text-ink-muted">Organizations</dt>
              <dd className="mt-1 text-sm text-ink">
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
          <p className="mt-4 text-sm text-ink-muted">
            Change your name, phone and photo in the Handover app. Reset your password from the
            sign-in page.
          </p>
        </Card>
        <DeleteAccount />
      </div>
    </>
  );
}

function BlockerList({ blockers }: { blockers: DeletionBlocker[] }) {
  return (
    <ul className="space-y-3">
      {blockers.map((b) => (
        <li key={`${b.code}:${b.organization_id}`}>
          <Alert
            tone="error"
            title={
              b.code === 'MEMBER_HOLDS_ASSETS'
                ? `You still have items in ${b.organization_name}`
                : b.code === 'OWNER_MUST_TRANSFER'
                  ? `You own ${b.organization_name}`
                  : b.organization_name
            }
            action={
              b.code === 'OWNER_MUST_TRANSFER' ? (
                <Link to="/team" className="text-sm font-medium text-brand-700 hover:underline">
                  Go to Team
                </Link>
              ) : b.code === 'MEMBER_HOLDS_ASSETS' ? (
                <Link
                  to="/handovers"
                  className="text-sm font-medium text-brand-700 hover:underline"
                >
                  Your handovers
                </Link>
              ) : undefined
            }
          >
            {b.detail}
            {b.code === 'MEMBER_HOLDS_ASSETS' &&
              ' Returns are recorded in the Handover app, like any handover.'}
          </Alert>
        </li>
      ))}
    </ul>
  );
}

function DeleteAccount() {
  const { signOut } = useAuth();
  const preflight = useDeletionPreflight();
  const [confirmText, setConfirmText] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [refused, setRefused] = useState<AccountDeletionRefused | null>(null);

  async function submit() {
    setBusy(true);
    setError(null);
    setRefused(null);
    try {
      await deleteAccount();
      await signOut();
    } catch (e) {
      if (e instanceof AccountDeletionRefused) {
        setRefused(e);
        void preflight.refetch();
      } else setError(e);
    } finally {
      setBusy(false);
    }
  }

  const p = preflight.data;
  return (
    <Card title="Delete account" description="Permanently delete your Handover account.">
      {preflight.isError ? (
        <ErrorAlert error={preflight.error} />
      ) : !p ? (
        <LoadingBlock label="Checking your account" padding="py-6" />
      ) : (
        <div className="space-y-4 text-sm">
          <div className="space-y-2 text-ink">
            <p>
              You will no longer be able to sign in. Your name is replaced with “Deleted user” and
              your email address, phone number and photo are removed. Your memberships end.
            </p>
            <p>
              Completed handovers you took part in — confirmations, photos, signatures and receipts
              — stay with each organization as its business records. Receipts already issued keep
              the name printed on them.
            </p>
          </div>

          {(p.pending_handovers.to_cancel > 0 || p.pending_handovers.to_reject > 0) && (
            <Alert tone="warning" title="Pending handovers">
              {pendingSentence(p.pending_handovers)}
            </Alert>
          )}
          {p.organizations_to_archive.map((o) => (
            <Alert
              key={o.organization_id}
              tone="warning"
              title={`${o.organization_name} will be archived`}
            >
              It has no other active members.
            </Alert>
          ))}

          {refused && (
            <Alert tone="error" title="Your account wasn’t deleted">
              {refused.message}
            </Alert>
          )}
          {p.blockers.length > 0 && (
            <>
              <p className="font-medium text-ink">Before you can delete your account:</p>
              <BlockerList blockers={p.blockers} />
            </>
          )}
          {error != null && <ErrorAlert error={error} />}

          {p.can_delete && (
            <form
              className="space-y-3 border-t border-outline-variant pt-4"
              onSubmit={(e) => {
                e.preventDefault();
                if (confirmText === 'DELETE') void submit();
              }}
            >
              <TextField
                label="Type DELETE to confirm"
                value={confirmText}
                autoComplete="off"
                spellCheck={false}
                onChange={(e) => setConfirmText(e.target.value)}
                containerClassName="max-w-xs"
                className="font-mono"
              />
              <Button
                type="submit"
                variant="danger"
                disabled={confirmText !== 'DELETE'}
                loading={busy}
              >
                Delete my account
              </Button>
            </form>
          )}
        </div>
      )}
    </Card>
  );
}

function pendingSentence({ to_cancel, to_reject }: { to_cancel: number; to_reject: number }) {
  const parts: string[] = [];
  if (to_cancel > 0)
    parts.push(`${to_cancel} handover${to_cancel === 1 ? '' : 's'} you started will be cancelled`);
  if (to_reject > 0) parts.push(`${to_reject} waiting for you will be rejected`);
  const sentence = parts.join(' and ');
  return `${sentence.charAt(0).toUpperCase()}${sentence.slice(1)}.`;
}
