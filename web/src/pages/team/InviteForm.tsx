import { useState, type SubmitEvent } from 'react';
import { useOrg } from '../../org/OrgContext';
import { useCreateInvitation } from '../../data/organization';
import { INVITABLE_ROLES, ROLE_LABEL } from '../../lib/roles';
import { inviteLink } from '../../lib/qr';
import { formatDateTime } from '../../lib/format';
import type { DepartmentRow, MemberRole } from '../../lib/database.types';
import { Card } from '../../components/Card';
import { SelectField, TextField } from '../../components/Field';
import { Button } from '../../components/Button';
import { Alert, ErrorAlert } from '../../components/Alert';
import { Icon } from '../../components/Icon';
import { EMAIL_RE } from '../../lib/validation';

const ROLE_HINT: Record<Exclude<MemberRole, 'owner'>, string> = {
  admin: 'Admins invite people and manage settings and departments.',
  manager: 'Managers add and edit assets and locations, and issue items.',
  member: 'Members receive, return and hand over their own items.',
};

export function InviteForm({
  departments,
  onClose,
}: {
  departments: readonly DepartmentRow[];
  onClose: () => void;
}) {
  const { current } = useOrg();
  const create = useCreateInvitation(current.organization.id);
  const [email, setEmail] = useState('');
  const [role, setRole] = useState<Exclude<MemberRole, 'owner'>>('member');
  const [departmentId, setDepartmentId] = useState('');
  const [emailError, setEmailError] = useState<string | undefined>();
  const [result, setResult] = useState<{ link: string; email: string; expiresAt: string } | null>(
    null,
  );
  const [copied, setCopied] = useState(false);

  function submit(event: SubmitEvent) {
    event.preventDefault();
    const trimmed = email.trim();
    const error = !trimmed
      ? 'Enter an email address.'
      : !EMAIL_RE.test(trimmed)
        ? 'Enter a valid email address.'
        : undefined;
    setEmailError(error);
    if (error) return;
    create.mutate(
      { email: trimmed, role, departmentId: departmentId || null },
      {
        onSuccess: (data) => {
          setResult({
            link: inviteLink(data.token),
            email: trimmed.toLowerCase(),
            expiresAt: data.expires_at,
          });
          setCopied(false);
        },
      },
    );
  }

  async function copy() {
    if (!result) return;
    try {
      await navigator.clipboard.writeText(result.link);
      setCopied(true);
    } catch {
      setCopied(false);
    }
  }

  if (result) {
    return (
      <Card title="Invitation created">
        <div className="space-y-4">
          <Alert tone="warning" title="Copy this link now — it’s shown only once">
            Handover stores only a fingerprint of the link, so it can’t be shown again. If you lose
            it, invite {result.email} again (the old link stops working).
          </Alert>
          <div>
            <label htmlFor="invite-link" className="mb-1.5 block text-sm font-medium text-ink">
              Invitation link for {result.email}
            </label>
            <div className="flex gap-2">
              <input
                id="invite-link"
                readOnly
                value={result.link}
                onFocus={(e) => e.target.select()}
                className="h-10 min-w-0 flex-1 rounded-lg border border-outline bg-surface-variant px-3 font-mono text-sm text-ink"
              />
              <Button variant="secondary" onClick={() => void copy()}>
                <Icon name={copied ? 'check' : 'copy'} className="size-4" />
                {copied ? 'Copied' : 'Copy'}
              </Button>
            </div>
            <p className="mt-1.5 text-xs text-ink-muted" aria-live="polite">
              {copied ? 'Link copied to the clipboard. ' : ''}Send it to them privately; it opens
              the Handover app and expires {formatDateTime(result.expiresAt)}.
            </p>
          </div>
          <div className="flex justify-end gap-2">
            <Button
              variant="secondary"
              onClick={() => {
                setResult(null);
                setEmail('');
                create.reset();
              }}
            >
              Invite another
            </Button>
            <Button onClick={onClose}>Done</Button>
          </div>
        </div>
      </Card>
    );
  }

  return (
    <Card
      title="Invite someone"
      description="They’ll join with the role you choose once they accept in the Handover app."
    >
      <form noValidate onSubmit={submit} className="space-y-5">
        {create.isError && <ErrorAlert error={create.error} />}
        <div className="grid gap-5 sm:grid-cols-3">
          <TextField
            label="Email"
            type="email"
            autoComplete="off"
            required
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            error={emailError}
            containerClassName="sm:col-span-3"
          />
          <SelectField
            label="Role"
            value={role}
            onChange={(e) => setRole(e.target.value as typeof role)}
            hint={ROLE_HINT[role]}
            containerClassName="sm:col-span-2"
          >
            {INVITABLE_ROLES.map((r) => (
              <option key={r} value={r}>
                {ROLE_LABEL[r]}
              </option>
            ))}
          </SelectField>
          <SelectField
            label="Department"
            value={departmentId}
            onChange={(e) => setDepartmentId(e.target.value)}
          >
            <option value="">None</option>
            {departments.map((d) => (
              <option key={d.id} value={d.id}>
                {d.name}
              </option>
            ))}
          </SelectField>
        </div>
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={onClose} disabled={create.isPending}>
            Cancel
          </Button>
          <Button type="submit" loading={create.isPending}>
            Create invitation
          </Button>
        </div>
      </form>
    </Card>
  );
}
