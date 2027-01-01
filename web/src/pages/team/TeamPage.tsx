import { useState } from 'react';
import { useOrg } from '../../org/OrgContext';
import {
  useDepartments,
  useInvitations,
  useResendInvitation,
  useRevokeInvitation,
} from '../../data/organization';
import {
  canResendAt,
  copiedLinkHint,
  emailStatusView,
  resentView,
} from '../../lib/invitationEmail';
import { useNow } from '../../lib/useNow';
import { inviteLink } from '../../lib/qr';
import { CopyLink } from './CopyLink';
import { useTeamOverview } from '../../data/team';
import { can, invitableRoles, ROLE_LABEL } from '../../lib/roles';
import { formatDate, formatDateTime } from '../../lib/format';
import { Card, EmptyState, PageHeader } from '../../components/Card';
import { Badge, RoleBadge } from '../../components/Badge';
import { Alert, ErrorAlert } from '../../components/Alert';
import { CheckboxField } from '../../components/Field';
import { Table, TD, TH } from '../../components/Table';
import { MemberDialog } from './MemberDialog';
import { Button } from '../../components/Button';
import { ConfirmDialog } from '../../components/ConfirmDialog';
import { Spinner } from '../../components/Spinner';
import { InviteForm } from './InviteForm';
import { Avatar } from '../../desk/ui';
import { PlanHelp } from '../account/PlanHelp';
import type {
  InvitationEmailStatus,
  MemberStatus,
  OrganizationInvitationRow,
  TeamOverview,
  TeamOverviewMember,
} from '../../lib/database.types';

export default function TeamPage() {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const canManageTeam = can.manageTeam(current.role);
  const team = useTeamOverview(orgId);
  const departments = useDepartments(orgId);
  const invitations = useInvitations(orgId, canManageTeam);
  const [inviting, setInviting] = useState(false);
  const [showRemoved, setShowRemoved] = useState(false);
  const [selected, setSelected] = useState<TeamOverviewMember | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const members = (team.data?.members ?? []).filter((m) => showRemoved || m.status !== 'removed');
  const removedCount = (team.data?.members ?? []).filter((m) => m.status === 'removed').length;

  return (
    <>
      <PageHeader
        title="Team"
        description={
          canManageTeam
            ? 'People in your organization, their roles and what they hold.'
            : 'People in your organization. Owners and admins manage roles and access.'
        }
        actions={
          canManageTeam &&
          !inviting && (
            <Button variant="main" onClick={() => setInviting(true)}>
              Invite someone
            </Button>
          )
        }
      />

      <div className="space-y-6">
        {notice && (
          <Alert
            tone="success"
            action={
              <Button
                size="sm"
                variant="ghost"
                onClick={() => setNotice(null)}
                aria-label="Dismiss"
              >
                ✕
              </Button>
            }
          >
            {notice}
          </Alert>
        )}
        {inviting && (
          <InviteForm departments={departments.data ?? []} onClose={() => setInviting(false)} />
        )}

        {team.data && <PlanUsage overview={team.data} />}

        <Card
          title="Members"
          description={team.data ? `${team.data.plan.members_active} active` : undefined}
          actions={
            removedCount > 0 && (
              <CheckboxField
                label={`Show removed (${removedCount})`}
                checked={showRemoved}
                onChange={(e) => setShowRemoved(e.target.checked)}
              />
            )
          }
          padded={false}
        >
          {team.isPending ? (
            <div className="flex justify-center py-12 text-brand-600">
              <Spinner label="Loading members" />
            </div>
          ) : team.isError ? (
            <div className="p-5 sm:px-7">
              <ErrorAlert error={team.error} />
            </div>
          ) : members.length === 0 ? (
            <EmptyState title="No members" />
          ) : (
            <Table
              caption="Members"
              minWidth="48rem"
              head={
                <>
                  <th scope="col" className={TH}>
                    Name
                  </th>
                  <th scope="col" className={TH}>
                    Role
                  </th>
                  <th scope="col" className={TH}>
                    Department
                  </th>
                  <th scope="col" className={`${TH} text-right`}>
                    Holds
                  </th>
                  <th scope="col" className={TH}>
                    Status
                  </th>
                  <th scope="col" className={TH}>
                    Joined
                  </th>
                  {canManageTeam && (
                    // `relative` keeps the hidden word inside the table’s own scroll area.
                    <th scope="col" className={`${TH} relative`}>
                      <span className="sr-only">Actions</span>
                    </th>
                  )}
                </>
              }
            >
              {members.map((m) => (
                <tr key={m.member_id} className={m.status === 'removed' ? 'text-ink-muted' : ''}>
                  <td className={TD}>
                    <div className="flex items-center gap-3">
                      <Avatar name={m.full_name} me={m.member_id === current.memberId} size={44} />
                      <div className="min-w-0">
                        <p className="font-medium text-ink">
                          {m.full_name}
                          {m.member_id === current.memberId && (
                            <span className="ml-1 text-sm font-normal text-ink-muted">(you)</span>
                          )}
                        </p>
                        <p className="truncate text-sm text-ink-muted">
                          {[m.email, m.job_title, m.employee_code].filter(Boolean).join(' · ')}
                        </p>
                      </div>
                    </div>
                  </td>
                  <td className={TD}>
                    <RoleBadge role={m.role} />
                  </td>
                  <td className={`${TD} text-ink`}>
                    {m.department_name ?? <span className="text-ink-muted">—</span>}
                  </td>
                  <td className={`${TD} text-right tabular-nums`}>{m.assets_held}</td>
                  <td className={TD}>
                    <MemberStatusBadge status={m.status} />
                  </td>
                  <td className={`${TD} whitespace-nowrap text-ink-muted`}>
                    {formatDate(m.joined_at)}
                  </td>
                  {canManageTeam && (
                    <td className={`${TD} text-right`}>
                      <Button
                        size="sm"
                        variant="ghost"
                        onClick={() => {
                          setNotice(null);
                          setSelected(m);
                        }}
                        aria-label={`Manage ${m.full_name}`}
                      >
                        Manage
                      </Button>
                    </td>
                  )}
                </tr>
              ))}
            </Table>
          )}
        </Card>

        {canManageTeam && (
          <PendingInvitations
            invitations={invitations.data}
            loading={invitations.isPending}
            error={invitations.isError ? invitations.error : null}
            departmentName={(id) => departments.data?.find((d) => d.id === id)?.name}
          />
        )}
      </div>
      <MemberDialog
        member={selected}
        departments={departments.data ?? []}
        onClose={() => setSelected(null)}
        onDone={(message) => {
          setSelected(null);
          setNotice(message);
        }}
      />
    </>
  );
}

function MemberStatusBadge({ status }: { status: MemberStatus }) {
  if (status === 'active') return <Badge tone="success">Active</Badge>;
  if (status === 'suspended') return <Badge tone="warning">Suspended</Badge>;
  return <Badge tone="neutral">Removed</Badge>;
}

function PlanUsage({ overview }: { overview: TeamOverview }) {
  const { plan, counts_by_role: roles } = overview;
  const limit = plan.members_limit;
  const used = plan.members_active + plan.invitations_pending;
  const share = limit ? Math.min(100, Math.round((plan.members_active / limit) * 100)) : 0;
  return (
    <Card title="Seats">
      <div className="grid gap-6 md:grid-cols-[minmax(0,1fr)_auto]">
        <div>
          <p className="text-[15px] text-ink">
            <span className="text-[28px] leading-tight font-bold tabular-nums">
              {plan.members_active}
            </span>{' '}
            {limit === null ? 'active members (unlimited plan)' : `of ${limit} active members`}
            {plan.invitations_pending > 0 && (
              <span className="text-ink-muted">
                {' '}
                · {plan.invitations_pending} invitation{plan.invitations_pending === 1 ? '' : 's'}{' '}
                pending
              </span>
            )}
          </p>
          {limit !== null && (
            <div
              className="mt-3 h-2 overflow-hidden rounded-full bg-surface-variant"
              role="meter"
              aria-label="Members used"
              aria-valuemin={0}
              aria-valuemax={limit}
              aria-valuenow={plan.members_active}
            >
              <div
                className={`h-full rounded-full ${used >= limit ? 'bg-warning-700' : 'bg-brand-700'}`}
                style={{ width: `${share}%` }}
              />
            </div>
          )}
          {limit !== null && used >= limit && (
            <p className="mt-2 text-sm text-warning-700">
              Your plan is full, so nobody else can join. <PlanHelp />
            </p>
          )}
        </div>
        <dl className="flex flex-wrap gap-4 text-[15px]">
          {(['owner', 'admin', 'manager', 'member'] as const).map((r) => (
            <div key={r}>
              <dt className="text-sm text-ink-muted">{ROLE_LABEL[r]}s</dt>
              <dd className="text-lg font-semibold text-ink tabular-nums">{roles[r] ?? 0}</dd>
            </div>
          ))}
        </dl>
      </div>
    </Card>
  );
}

function PendingInvitations({
  invitations,
  loading,
  error,
  departmentName,
}: {
  invitations: OrganizationInvitationRow[] | undefined;
  loading: boolean;
  error: unknown;
  departmentName: (id: string) => string | undefined;
}) {
  const { current } = useOrg();
  const revoke = useRevokeInvitation(current.organization.id);
  const resend = useResendInvitation(current.organization.id);
  const [target, setTarget] = useState<OrganizationInvitationRow | null>(null);
  const [resent, setResent] = useState<{
    email: string;
    link: string;
    status: InvitationEmailStatus | undefined;
  } | null>(null);
  // Renewed when a Resend button opens or an invitation expires.
  const now = useNow(
    (invitations ?? []).flatMap((i) => [
      canResendAt(i.email_queued_at),
      new Date(i.expires_at).getTime(),
    ]),
  );
  const resentText = resent && resentView(resent.email, resent.status);

  return (
    <Card
      title="Pending invitations"
      description="Invitations that haven’t been accepted yet. Only owners and admins see these."
      padded={false}
    >
      {(revoke.isError || resend.isError) && (
        <div className="px-5 pt-3 sm:px-7">
          <ErrorAlert error={revoke.isError ? revoke.error : resend.error} />
        </div>
      )}
      {resent && resentText && (
        <div className="space-y-3 px-5 pt-3 sm:px-7">
          <Alert tone={resentText.tone} title={resentText.title}>
            {resentText.text}
          </Alert>
          <CopyLink
            label={`New invitation link for ${resent.email}`}
            link={resent.link}
            hint={copiedLinkHint(resent.email)}
          />
        </div>
      )}
      {loading ? (
        <div className="flex justify-center py-10 text-brand-600">
          <Spinner label="Loading invitations" />
        </div>
      ) : error ? (
        <div className="p-5 sm:px-7">
          <ErrorAlert error={error} />
        </div>
      ) : !invitations || invitations.length === 0 ? (
        <p className="px-5 py-6 sm:px-7 text-[15px] text-ink-muted">No pending invitations.</p>
      ) : (
        <ul className="divide-y divide-outline-variant">
          {invitations.map((inv) => {
            const expired = new Date(inv.expires_at).getTime() <= now;
            const email = emailStatusView(inv.email_status, inv.email_error);
            const tooSoon = canResendAt(inv.email_queued_at) > now;
            // The same rule as for inviting: admins are the owner’s to invite.
            const mayResend = invitableRoles(current.role).some((role) => role === inv.role);
            return (
              <li
                key={inv.id}
                className="flex flex-wrap items-center gap-x-4 gap-y-2 px-5 py-3 sm:px-7"
              >
                <div className="min-w-0 flex-[1_1_14rem]">
                  <p className="truncate text-[15px] font-medium text-ink">{inv.email}</p>
                  <p className="text-sm text-ink-muted">
                    {ROLE_LABEL[inv.role]}
                    {inv.department_id &&
                      departmentName(inv.department_id) &&
                      ` · ${departmentName(inv.department_id) ?? ''}`}{' '}
                    · invited {formatDate(inv.created_at)}
                  </p>
                </div>
                <span title={email.hint}>
                  <Badge tone={email.tone}>{email.label}</Badge>
                </span>
                {expired ? (
                  <Badge tone="warning">Expired</Badge>
                ) : (
                  <span className="text-sm text-ink-muted">
                    Expires {formatDateTime(inv.expires_at)}
                  </span>
                )}
                <Button
                  size="sm"
                  variant="ghost"
                  disabled={tooSoon || !mayResend}
                  title={
                    !mayResend
                      ? 'Only the owner can resend an admin’s invitation'
                      : tooSoon
                        ? 'You can resend it a minute after the last time'
                        : undefined
                  }
                  loading={resend.isPending && resend.variables === inv.id}
                  onClick={() =>
                    resend.mutate(inv.id, {
                      onSuccess: (data) => {
                        setResent({
                          email: inv.email,
                          link: inviteLink(data.token),
                          status: data.email_status,
                        });
                      },
                    })
                  }
                >
                  Resend
                </Button>
                <Button size="sm" variant="ghost" onClick={() => setTarget(inv)}>
                  Revoke
                </Button>
              </li>
            );
          })}
        </ul>
      )}
      <ConfirmDialog
        open={target !== null}
        title="Revoke invitation?"
        confirmLabel="Revoke"
        tone="danger"
        busy={revoke.isPending}
        onClose={() => setTarget(null)}
        onConfirm={() => {
          if (target) revoke.mutate(target.id, { onSettled: () => setTarget(null) });
        }}
      >
        <p>The link for {target?.email} will stop working. You can invite them again later.</p>
      </ConfirmDialog>
    </Card>
  );
}
