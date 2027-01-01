import { useState } from 'react';
import { Link } from 'react-router';
import { useDesk } from '../../../desk/deskContext';
import { itemOf, loanWhen } from '../../../desk/loans';
import { partyOf } from '../../../desk/people';
import { daysLate, longDay } from '../../../desk/schedule';
import type { Loan } from '../../../desk/types';
import { Button, ButtonLink, Dialog, ItemArt, Tag } from '../../../desk/ui';
import { CONDITION_LABEL } from '../../../lib/format';

/** Everything about one request or loan, and a way to call it off. */
export function RequestSheet({
  loan,
  onClose,
  onExtend,
}: {
  loan: Loan;
  onClose: () => void;
  onExtend: () => void;
}) {
  const { data, api, run, canManage } = useDesk();
  const [asking, setAsking] = useState(false);
  const [busy, setBusy] = useState(false);
  const item = itemOf(data, loan.assetId);
  const who = partyOf(data, loan);
  const name = item?.name ?? 'Item no longer listed';
  const lender = data.staff.find((s) => s.memberId === loan.createdByMemberId)?.name;
  const signatures = data.signatures.filter((s) => s.loanId === loan.id);
  // A member may withdraw a request; what is booked is for the office to cancel.
  const cancellable = (canManage ? ['asked', 'approved', 'ready'] : ['asked']).includes(
    loan.status,
  );

  const facts: [string, string | null | undefined][] = [
    ['From', longDay(loan.startsOn, data.today)],
    ['Back by', longDay(loan.dueOn, data.today)],
    ['What for', loan.purpose],
    [loan.memberId === loan.createdByMemberId ? 'Asked by' : 'Entered by', lender],
    ['Went out', loan.conditionOut && CONDITION_LABEL[loan.conditionOut]],
    ['Came back', loan.conditionBack && CONDITION_LABEL[loan.conditionBack]],
    ...signatures.map((s): [string, string] => [
      s.kind === 'out' ? 'Signed for it' : 'Signed the return',
      s.signedName,
    ]),
    ['Note', loan.note],
  ];

  async function cancel() {
    setBusy(true);
    const result = await run(() => api.moveLoan(loan.id, 'cancelled'), {
      done: loan.status === 'asked' ? 'The request is cancelled' : 'The booking is cancelled',
    });
    setBusy(false);
    if (result.ok) onClose();
  }

  if (asking) {
    return (
      <Dialog
        open
        onClose={() => setAsking(false)}
        locked={busy}
        title={loan.status === 'asked' ? 'Cancel this request?' : 'Cancel this booking?'}
        footer={
          <>
            <Button look="danger" busy={busy} onClick={() => void cancel()}>
              Yes, cancel it
            </Button>
            <Button look="quiet" disabled={busy} onClick={() => setAsking(false)}>
              Keep it
            </Button>
          </>
        }
      >
        <p>
          {name} for {who.name}. The days become free for others. A cancelled{' '}
          {loan.status === 'asked' ? 'request' : 'booking'} can’t be opened again.
        </p>
      </Dialog>
    );
  }

  return (
    <Dialog
      open
      side="right"
      onClose={onClose}
      title={name}
      {...(item?.tag ? { description: item.tag } : {})}
      footer={
        canManage || cancellable ? (
          <>
            {canManage && !['asked', 'back'].includes(loan.status) && (
              <Button look="soft" onClick={onExtend}>
                Extend
              </Button>
            )}
            {canManage && loan.status !== 'asked' && (
              <ButtonLink to={`/loans?loan=${loan.id}`} look="quiet">
                Show in Loans
              </ButtonLink>
            )}
            {cancellable && (
              <Button look="quiet" onClick={() => setAsking(true)}>
                {loan.status === 'asked' ? 'Cancel the request' : 'Cancel the booking'}
              </Button>
            )}
          </>
        ) : undefined
      }
    >
      <div className="flex items-center gap-4">
        {item && <ItemArt category={item.category} name={item.name} className="h-16 w-24" />}
        <Tag
          tone={daysLate(loan, data.today) > 0 ? 'late' : loan.status === 'back' ? 'ok' : 'soon'}
        >
          {loanWhen(loan, data)}
        </Tag>
      </div>
      <p className="text-[17px]">
        For{' '}
        {canManage ? (
          <Link to={who.href} className="font-semibold text-blue hover:underline">
            {who.name}
          </Link>
        ) : (
          <strong className="font-semibold">{who.name}</strong>
        )}
        {who.company ? `, ${who.person}` : ''}
      </p>
      <dl>
        {facts
          .filter(([, value]) => value)
          .map(([label, value]) => (
            <div key={label} className="flex justify-between gap-5 border-t border-line py-3">
              <dt className="shrink-0 text-ink-soft">{label}</dt>
              <dd className="min-w-0 text-right font-semibold break-words">{value}</dd>
            </div>
          ))}
      </dl>
    </Dialog>
  );
}
