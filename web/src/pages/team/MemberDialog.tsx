import { useState, type SubmitEvent } from 'react';
import { useOrg } from '../../org/OrgContext';
import {
  useSetMemberStatus,
  useTransferOwnership,
  useUpdateMember,
  type MemberUpdate,
} from '../../data/team';
import { memberPermissions, ROLE_LABEL } from '../../lib/roles';
import type { DepartmentRow, MemberStatus, TeamOverviewMember } from '../../lib/database.types';
import { Modal } from '../../components/Modal';
import { SelectField, TextField } from '../../components/Field';
import { Alert, ErrorAlert } from '../../components/Alert';
import { Button } from '../../components/Button';

export const JOB_TITLE_MAX = 80;
export const EMPLOYEE_CODE_MAX = 40;

const STATUS_TEXT: Record<MemberStatus, string> = {
  active: 'Active',
  suspended: 'Suspended',
  removed: 'Removed',
};

type Step = 'edit' | 'suspend' | 'remove' | 'reactivate' | 'owner';

export function MemberDialog({
  member,
  departments,
  onClose,
  onDone,
}: {
  member: TeamOverviewMember | null;
  departments: DepartmentRow[];
  onClose: () => void;
  onDone: (message: string) => void;
}) {
  return (
    <Modal
      open={member !== null}
      title={member ? member.full_name : ''}
      description={
        member ? `${ROLE_LABEL[member.role]} · ${STATUS_TEXT[member.status]}` : undefined
      }
      onClose={onClose}
    >
      {member && (
        <MemberDialogBody
          key={member.member_id}
          member={member}
          departments={departments}
          onClose={onClose}
          onDone={onDone}
        />
      )}
    </Modal>
  );
}

function MemberDialogBody({
  member,
  departments,
  onClose,
  onDone,
}: {
  member: TeamOverviewMember;
  departments: DepartmentRow[];
  onClose: () => void;
  onDone: (message: string) => void;
}) {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const perms = memberPermissions({ memberId: current.memberId, role: current.role }, member);
  const update = useUpdateMember(orgId);
  const setStatus = useSetMemberStatus(orgId);
  const transfer = useTransferOwnership(orgId);
  const [step, setStep] = useState<Step>('edit');
  const [role, setRole] = useState<string>(member.role);
  const [departmentId, setDepartmentId] = useState(member.department_id ?? '');
  const [jobTitle, setJobTitle] = useState(member.job_title ?? '');
  const [code, setCode] = useState(member.employee_code ?? '');
  const [typed, setTyped] = useState('');
  const busy = update.isPending || setStatus.isPending || transfer.isPending;
  const error = update.error ?? setStatus.error ?? transfer.error;

  const jobError =
    jobTitle.trim().length > JOB_TITLE_MAX ? `Use at most ${JOB_TITLE_MAX} characters.` : undefined;
  const codeError =
    code.trim().length > EMPLOYEE_CODE_MAX
      ? `Use at most ${EMPLOYEE_CODE_MAX} characters.`
      : undefined;

  function save(event: SubmitEvent) {
    event.preventDefault();
    if (jobError || codeError) return;
    const u: MemberUpdate = { memberId: member.member_id };
    if (role !== member.role && role !== 'owner') u.role = role as MemberUpdate['role'];
    if (perms.editDetails) {
      if (departmentId !== (member.department_id ?? '')) u.departmentId = departmentId || null;
      if (jobTitle.trim() !== (member.job_title ?? '')) u.jobTitle = jobTitle;
      if (code.trim() !== (member.employee_code ?? '')) u.employeeCode = code;
    }
    if (Object.keys(u).length === 1) {
      onClose();
      return;
    }
    update.mutate(u, { onSuccess: () => onDone(`${member.full_name} updated.`) });
  }

  function changeStatus(status: MemberStatus, message: string) {
    setStatus.mutate({ memberId: member.member_id, status }, { onSuccess: () => onDone(message) });
  }

  if (step === 'owner') {
    const target = member.full_name.trim();
    return (
      <div className="space-y-4 text-[15px]">
        <Alert tone="warning" title={`Make ${member.full_name} the owner?`}>
          <ul className="mt-1 list-disc space-y-1 pl-5">
            <li>They get full control of {current.organization.name}, including billing.</li>
            <li>
              You become an admin and can’t undo this yourself — only the new owner can give it
              back.
            </li>
          </ul>
        </Alert>
        {error && <ErrorAlert error={error} />}
        <TextField
          label={`Type “${target}” to confirm`}
          value={typed}
          autoComplete="off"
          onChange={(e) => setTyped(e.target.value)}
        />
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={() => setStep('edit')} disabled={busy}>
            Back
          </Button>
          <Button
            variant="danger"
            disabled={typed.trim() !== target}
            loading={transfer.isPending}
            onClick={() =>
              transfer.mutate(member.member_id, {
                onSuccess: () => onDone(`${member.full_name} is now the owner. You are an admin.`),
              })
            }
          >
            Transfer ownership
          </Button>
        </div>
      </div>
    );
  }

  if (step === 'suspend' || step === 'remove' || step === 'reactivate') {
    const copy = {
      suspend: {
        title: `Suspend ${member.full_name}?`,
        body: 'They lose access to this organization immediately. Their records stay. You can reactivate them later.',
        status: 'suspended' as const,
        label: 'Suspend',
        done: `${member.full_name} is suspended.`,
      },
      remove: {
        title: `Remove ${member.full_name}?`,
        body: 'They leave the organization and lose access. Their handovers and history are kept. You can reactivate them later if your plan has room.',
        status: 'removed' as const,
        label: 'Remove',
        done: `${member.full_name} was removed.`,
      },
      reactivate: {
        title: `Reactivate ${member.full_name}?`,
        body: 'They get access again with their previous role. This counts toward your plan’s member limit.',
        status: 'active' as const,
        label: 'Reactivate',
        done: `${member.full_name} is active again.`,
      },
    }[step];
    return (
      <div className="space-y-4 text-[15px]">
        <p className="font-medium text-ink">{copy.title}</p>
        <p className="text-ink-muted">{copy.body}</p>
        {step !== 'reactivate' && member.assets_held > 0 && (
          <Alert
            tone="warning"
            title={`${member.full_name} holds ${member.assets_held} item${member.assets_held === 1 ? '' : 's'}`}
          >
            Record the return of these items in the Handover app first. If that isn’t possible, take
            them back under Joiners and leavers.
          </Alert>
        )}
        {error && <ErrorAlert error={error} />}
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={() => setStep('edit')} disabled={busy}>
            Back
          </Button>
          <Button
            variant={step === 'reactivate' ? 'primary' : 'danger'}
            loading={setStatus.isPending}
            onClick={() => changeStatus(copy.status, copy.done)}
          >
            {copy.label}
          </Button>
        </div>
      </div>
    );
  }

  const editable = perms.editDetails || perms.roleOptions.length > 0;
  return (
    <div className="space-y-5">
      {perms.reason && <Alert tone="info">{perms.reason}</Alert>}
      {error && <ErrorAlert error={error} />}
      {editable && (
        <form noValidate onSubmit={save} className="space-y-4">
          <fieldset disabled={busy} className="grid gap-4 sm:grid-cols-2">
            <legend className="sr-only">Member details</legend>
            <SelectField
              label="Role"
              value={role}
              onChange={(e) => setRole(e.target.value)}
              disabled={perms.roleOptions.length === 0}
              hint={
                perms.roleOptions.length === 0
                  ? 'You can’t change this role.'
                  : current.role === 'admin'
                    ? 'Admins can switch between manager and member.'
                    : undefined
              }
            >
              <option value={member.role}>{ROLE_LABEL[member.role]}</option>
              {perms.roleOptions.map((r) => (
                <option key={r} value={r}>
                  {ROLE_LABEL[r]}
                </option>
              ))}
            </SelectField>
            <SelectField
              label="Department"
              value={departmentId}
              onChange={(e) => setDepartmentId(e.target.value)}
              disabled={!perms.editDetails}
            >
              <option value="">No department</option>
              {departments.map((d) => (
                <option key={d.id} value={d.id}>
                  {d.name}
                </option>
              ))}
            </SelectField>
            <TextField
              label="Job title"
              value={jobTitle}
              maxLength={JOB_TITLE_MAX}
              onChange={(e) => setJobTitle(e.target.value)}
              error={jobError}
              disabled={!perms.editDetails}
            />
            <TextField
              label="Employee code"
              value={code}
              maxLength={EMPLOYEE_CODE_MAX}
              onChange={(e) => setCode(e.target.value)}
              error={codeError}
              hint="Unique among active members."
              disabled={!perms.editDetails}
              className="font-mono"
            />
          </fieldset>
          <div className="flex justify-end gap-2">
            <Button variant="secondary" onClick={onClose} disabled={busy}>
              Cancel
            </Button>
            <Button type="submit" loading={update.isPending}>
              Save changes
            </Button>
          </div>
        </form>
      )}

      {(perms.changeStatus || perms.makeOwner) && (
        <section
          aria-labelledby="member-access"
          className="space-y-3 border-t border-outline-variant pt-4"
        >
          <h3 id="member-access" className="text-[15px] font-semibold text-ink">
            Access
          </h3>
          <div className="flex flex-wrap gap-2">
            {perms.changeStatus && member.status === 'active' && (
              <>
                <Button variant="secondary" onClick={() => setStep('suspend')}>
                  Suspend
                </Button>
                <Button variant="secondary" onClick={() => setStep('remove')}>
                  Remove from organization
                </Button>
              </>
            )}
            {perms.changeStatus && member.status !== 'active' && (
              <Button variant="secondary" onClick={() => setStep('reactivate')}>
                Reactivate
              </Button>
            )}
            {perms.changeStatus && member.status === 'suspended' && (
              <Button variant="secondary" onClick={() => setStep('remove')}>
                Remove from organization
              </Button>
            )}
            {perms.makeOwner && (
              <Button variant="danger" onClick={() => setStep('owner')}>
                Make owner…
              </Button>
            )}
          </div>
        </section>
      )}
    </div>
  );
}
