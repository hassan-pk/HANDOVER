import { useState, type SubmitEvent } from 'react';
import { useOrg } from '../../org/OrgContext';
import { useCreateInvitation } from '../../data/organization';
import { invitableRoles, ROLE_LABEL } from '../../lib/roles';
import { inviteLink } from '../../lib/qr';
import { copiedLinkHint } from '../../lib/invitationEmail';
import { formatDateTime } from '../../lib/format';
import type { DepartmentRow, InvitationEmailStatus, MemberRole } from '../../lib/database.types';
import { CopyLink } from './CopyLink';
import { Card } from '../../components/Card';
import { SelectField, TextField } from '../../components/Field';
import { Button } from '../../components/Button';
import { Alert, ErrorAlert } from '../../components/Alert';
import { EMAIL_RE } from '../../lib/validation';

const ROLE_HINT: Record<Exclude<MemberRole, 'owner'>, string> = {
  admin: 'Admins invite people and manage settings and departments.',
  manager: 'Managers add and edit items and locations, and issue items.',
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
  const roles = invitableRoles(current.role);
  const create = useCreateInvitation(current.organization.id);
  const [email, setEmail] = useState('');
  const [role, setRole] = useState<Exclude<MemberRole, 'owner'>>('member');
  const [departmentId, setDepartmentId] = useState('');
  const [emailError, setEmailError] = useState<string | undefined>();
  const [result, setResult] = useState<{
    link: string;
    email: string;
    expiresAt: string;
    emailStatus: InvitationEmailStatus | undefined;
  } | null>(null);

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
            emailStatus: data.email_status,
          });
        },
      },
    );
  }

  if (result) {
    return (
      <Card title="Invitation created">
        <div className="space-y-4">
          {result.emailStatus === 'queued' || result.emailStatus === 'sent' ? (
            <Alert tone="success" title={`We’re emailing the invitation to ${result.email}`}>
              They’ll get a link that opens the Handover app (or shows them how to install it) and
              lets them set a password. Under Pending invitations you can see whether the email was
              sent.
            </Alert>
          ) : (
            <Alert tone="warning" title="The invitation couldn’t be emailed">
              {result.emailStatus === 'not_configured'
                ? 'Invitation emails aren’t set up for Handover yet.'
                : 'Sending the email failed.'}{' '}
              Copy the link below and send it to {result.email} yourself.
            </Alert>
          )}
          <CopyLink
            label={`Or share the invitation link with ${result.email}`}
            link={result.link}
            hint={`Shown only once: Handover keeps only a fingerprint of it. It expires ${formatDateTime(result.expiresAt)}. ${copiedLinkHint(result.email)}`}
          />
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
      description="We’ll email them a link to join with the role you choose. They accept in the Handover app."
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
            hint={
              current.role === 'owner'
                ? ROLE_HINT[role]
                : `${ROLE_HINT[role]} Only the owner can invite an admin.`
            }
            containerClassName="sm:col-span-2"
          >
            {roles.map((r) => (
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
