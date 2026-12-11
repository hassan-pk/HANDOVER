import { useState } from 'react';
import { useOrg } from '../../org/OrgContext';
import {
  useDepartments,
  useInvitations,
  useMembers,
  useRevokeInvitation,
} from '../../data/organization';
import { can, ROLE_LABEL } from '../../lib/roles';
import { formatDate, formatDateTime } from '../../lib/format';
import { Card, EmptyState, PageHeader } from '../../components/Card';
import { Badge, RoleBadge } from '../../components/Badge';
import { ErrorAlert } from '../../components/Alert';
import { Button } from '../../components/Button';
import { ConfirmDialog } from '../../components/ConfirmDialog';
import { Spinner } from '../../components/Spinner';
import { InviteForm } from './InviteForm';
import type { OrganizationInvitationRow } from '../../lib/database.types';

export default function TeamPage() {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const canManageTeam = can.manageTeam(current.role);
  const members = useMembers(orgId);
  const departments = useDepartments(orgId);
  const invitations = useInvitations(orgId, canManageTeam);
  const [inviting, setInviting] = useState(false);

  return (
    <>
      <PageHeader
        title="Team"
        description="People in your organization and their roles. Change roles and departments in the Handover app."
        actions={
          canManageTeam &&
          !inviting && <Button onClick={() => setInviting(true)}>Invite someone</Button>
        }
      />

      <div className="space-y-6">
        {inviting && (
          <InviteForm departments={departments.data ?? []} onClose={() => setInviting(false)} />
        )}

        <Card
          title="Members"
          description={
            members.data
              ? `${members.data.filter((m) => m.status === 'active').length} active`
              : undefined
          }
          padded={false}
        >
          {members.isPending ? (
            <div className="flex justify-center py-12 text-brand-600">
              <Spinner label="Loading members" />
            </div>
          ) : members.isError ? (
            <div className="p-5">
              <ErrorAlert error={members.error} />
            </div>
          ) : members.data.length === 0 ? (
            <EmptyState title="No members" />
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full min-w-[40rem] text-left text-sm">
                <caption className="sr-only">Members</caption>
                <thead className="border-b border-outline-variant bg-surface-variant/60 text-xs font-semibold tracking-wide text-ink-muted uppercase">
                  <tr>
                    <th scope="col" className="px-5 py-2.5">
                      Name
                    </th>
                    <th scope="col" className="px-5 py-2.5">
                      Role
                    </th>
                    <th scope="col" className="px-5 py-2.5">
                      Department
                    </th>
                    <th scope="col" className="px-5 py-2.5">
                      Status
                    </th>
                    <th scope="col" className="px-5 py-2.5">
                      Joined
                    </th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-outline-variant">
                  {members.data.map((m) => (
                    <tr key={m.id}>
                      <td className="px-5 py-3">
                        <div className="flex items-center gap-3">
                          <span
                            className="flex size-8 shrink-0 items-center justify-center rounded-full bg-navy-100 text-xs font-semibold text-navy-900"
                            aria-hidden="true"
                          >
                            {initials(m.fullName)}
                          </span>
                          <div className="min-w-0">
                            <p className="font-medium text-ink">
                              {m.fullName}
                              {m.id === current.memberId && (
                                <span className="ml-1 text-xs font-normal text-ink-muted">
                                  (you)
                                </span>
                              )}
                            </p>
                            <p className="truncate text-xs text-ink-muted">
                              {m.email}
                              {m.jobTitle && ` · ${m.jobTitle}`}
                            </p>
                          </div>
                        </div>
                      </td>
                      <td className="px-5 py-3">
                        <RoleBadge role={m.role} />
                      </td>
                      <td className="px-5 py-3 text-ink">
                        {m.departmentName ?? <span className="text-ink-muted">—</span>}
                      </td>
                      <td className="px-5 py-3">
                        {m.status === 'active' ? (
                          <Badge tone="success" dot>
                            Active
                          </Badge>
                        ) : (
                          <Badge tone="warning" dot>
                            Suspended
                          </Badge>
                        )}
                      </td>
                      <td className="px-5 py-3 whitespace-nowrap text-ink-muted">
                        {formatDate(m.joinedAt)}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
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
    </>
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
  const [target, setTarget] = useState<OrganizationInvitationRow | null>(null);
  const [now] = useState(() => Date.now());

  return (
    <Card
      title="Pending invitations"
      description="Invitations that haven’t been accepted yet. Only owners and admins see these."
      padded={false}
    >
      {revoke.isError && (
        <div className="p-5 pb-0">
          <ErrorAlert error={revoke.error} />
        </div>
      )}
      {loading ? (
        <div className="flex justify-center py-10 text-brand-600">
          <Spinner label="Loading invitations" />
        </div>
      ) : error ? (
        <div className="p-5">
          <ErrorAlert error={error} />
        </div>
      ) : !invitations || invitations.length === 0 ? (
        <p className="px-5 py-6 text-sm text-ink-muted">No pending invitations.</p>
      ) : (
        <ul className="divide-y divide-outline-variant">
          {invitations.map((inv) => {
            const expired = new Date(inv.expires_at).getTime() <= now;
            return (
              <li key={inv.id} className="flex flex-wrap items-center gap-x-4 gap-y-2 px-5 py-3">
                <div className="min-w-0 flex-1">
                  <p className="truncate text-sm font-medium text-ink">{inv.email}</p>
                  <p className="text-xs text-ink-muted">
                    {ROLE_LABEL[inv.role]}
                    {inv.department_id &&
                      departmentName(inv.department_id) &&
                      ` · ${departmentName(inv.department_id) ?? ''}`}{' '}
                    · sent {formatDate(inv.created_at)}
                  </p>
                </div>
                {expired ? (
                  <Badge tone="warning">Expired</Badge>
                ) : (
                  <span className="text-xs text-ink-muted">
                    Expires {formatDateTime(inv.expires_at)}
                  </span>
                )}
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
        <p>The link sent to {target?.email} will stop working. You can invite them again later.</p>
      </ConfirmDialog>
    </Card>
  );
}

function initials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  const first = parts[0]?.[0] ?? '?';
  const last = parts.length > 1 ? (parts[parts.length - 1]?.[0] ?? '') : '';
  return (first + last).toUpperCase();
}
