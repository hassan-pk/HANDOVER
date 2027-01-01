import { useState, type ReactNode } from 'react';
import { useDesk } from '../../../desk/deskContext';
import type { Task } from '../../../desk/derive';
import { firstName, partyOf } from '../../../desk/people';
import { conflictsFor } from '../../../desk/schedule';
import { loanMessage } from '../../../desk/scheduleMessages';
import type { Loan } from '../../../desk/types';
import { Button, ButtonLink, ExtendDialog, MessageDialog, type ButtonLook } from '../../../desk/ui';
import { aboutOf, leaverMessage } from './messages';

type Size = 'md' | 'lg';

/** The one or two things to do with a task, and the dialogs they open. */
export function useTaskActions() {
  const { data, api, run } = useDesk();
  const [writing, setWriting] = useState<Task | null>(null);
  const [extending, setExtending] = useState<Loan | null>(null);
  const [busy, setBusy] = useState<string | null>(null);

  async function approve(loan: Loan) {
    setBusy(loan.id);
    await run(() => api.moveLoan(loan.id, 'approved'), {
      done: `Approved for ${firstName(partyOf(data, loan).person)}`,
      undo: () => api.moveLoan(loan.id, 'asked'),
    });
    setBusy(null);
  }

  function main(task: Task, look: ButtonLook, size: Size = 'md', className = ''): ReactNode {
    const link = (to: string, label: string) => (
      <ButtonLink to={to} look={look} size={size} className={className}>
        {label}
      </ButtonLink>
    );
    switch (task.kind) {
      case 'late':
        return (
          <Button look={look} size={size} className={className} onClick={() => setWriting(task)}>
            Send a reminder
          </Button>
        );
      case 'leaver':
        return link(`/journeys?journey=${task.journey.id}`, 'Plan the return');
      case 'joiner':
        return link(`/journeys?journey=${task.journey.id}`, 'Finish the kit');
      case 'case':
        return link(`/repairs?case=${task.case.id}`, 'Resolve it');
      case 'ask': {
        const { loan } = task;
        const taken = conflictsFor(
          data.loans,
          loan.assetId,
          loan.startsOn,
          loan.dueOn,
          data.today,
          loan.id,
        );
        return taken.length > 0 ? (
          link(`/requests?request=${loan.id}`, 'Offer another item')
        ) : (
          <Button
            look={look}
            size={size}
            className={className}
            busy={busy === loan.id}
            onClick={() => void approve(loan)}
          >
            Approve
          </Button>
        );
      }
    }
  }

  function other(task: Task): ReactNode {
    const link = (to: string, label: string) => (
      <ButtonLink to={to} look="deep">
        {label}
      </ButtonLink>
    );
    switch (task.kind) {
      case 'late':
        return (
          <Button look="deep" onClick={() => setExtending(task.loan)}>
            Extend the loan
          </Button>
        );
      case 'leaver':
        return (
          <Button look="deep" onClick={() => setWriting(task)}>
            Message {firstName(task.who)}
          </Button>
        );
      case 'joiner':
        return task.journey.memberId
          ? link(`/people/staff/${task.journey.memberId}`, `See ${firstName(task.who)}`)
          : null;
      case 'case':
        return link(`/items/${task.case.assetId}`, 'Open the item');
      case 'ask':
        return link(`/requests?request=${task.loan.id}`, 'Check the days');
    }
  }

  const loan = writing?.kind === 'late' ? writing.loan : null;
  const journey = writing?.kind === 'leaver' ? writing.journey : null;
  const dialogs = (
    <>
      <MessageDialog
        open={writing !== null}
        onClose={() => setWriting(null)}
        name={loan ? partyOf(data, loan).person : (journey?.personName ?? '')}
        message={
          loan
            ? loanMessage(data, loan)
            : journey
              ? leaverMessage(data, journey)
              : { to: null, subject: '', body: '' }
        }
        about={
          loan ? aboutOf(data, loan) : journey?.memberId ? { memberId: journey.memberId } : null
        }
        reminder={loan !== null}
      />
      <ExtendDialog loan={extending} onClose={() => setExtending(null)} />
    </>
  );

  return { main, other, dialogs };
}
