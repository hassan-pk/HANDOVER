import { useState } from 'react';
import { useDesk } from '../deskContext';
import { firstName, partyOf } from '../people';
import type { Condition, Loan } from '../types';
import { Button, ConditionPicker, Dialog, TextArea } from '../ui';
import { GuestLinkDialog } from './GuestLinkDialog';
import { HandoverDialog } from './HandoverDialog';
import { itemOf, returnText } from './loanText';

/**
 * Ends a loan. A colleague returns it in the app. For someone outside, the manager records what
 * came back, or lets the borrower sign as well.
 */
export function ReturnDialog({ loan, onClose }: { loan: Loan | null; onClose: () => void }) {
  const { data } = useDesk();
  if (!loan) return null;
  if (loan.memberId) {
    const fresh = data.loans.find((l) => l.id === loan.id);
    return (
      <HandoverDialog
        item={itemOf(data, loan.assetId) ?? null}
        person={partyOf(data, loan).person}
        direction="back"
        done={fresh?.status === 'back'}
        onClose={onClose}
      />
    );
  }
  return <OutsideReturn key={loan.id} loan={loan} onClose={onClose} />;
}

function OutsideReturn({ loan, onClose }: { loan: Loan; onClose: () => void }) {
  const { data, api, run } = useDesk();
  const item = itemOf(data, loan.assetId);
  const who = partyOf(data, loan);
  const first = firstName(who.person);
  const [condition, setCondition] = useState<Condition | null>(null);
  const [note, setNote] = useState('');
  const [tried, setTried] = useState(false);
  const [busy, setBusy] = useState(false);
  const [signing, setSigning] = useState(false);

  if (signing) return <GuestLinkDialog loan={loan} kind="back" onClose={onClose} />;

  async function save() {
    setTried(true);
    if (!condition) return;
    setBusy(true);
    const result = await run(
      () =>
        api.moveLoan(loan.id, 'back', {
          condition,
          ...(note.trim() ? { note: note.trim() } : {}),
        }),
      { done: returnText(item?.name ?? 'The item', condition) },
    );
    setBusy(false);
    if (result.ok) onClose();
  }

  return (
    <Dialog
      open
      onClose={onClose}
      onSubmit={() => void save()}
      locked={busy}
      title={`${item?.name ?? 'Item'} comes back`}
      description={`From ${who.person}${who.company ? `, ${who.company.name}` : ''}. ${
        loan.conditionOut ? `It went out ${loan.conditionOut}.` : ''
      }`}
      footer={
        <>
          <Button type="submit" busy={busy}>
            Record the return
          </Button>
          <Button look="quiet" onClick={onClose} disabled={busy}>
            Cancel
          </Button>
        </>
      }
    >
      <div className="relative">
        <ConditionPicker label="Condition now" value={condition} onChange={setCondition} />
        {tried && !condition && (
          <p role="alert" className="mt-1.5 text-[15px] font-semibold text-error-700">
            Choose the condition it came back in.
          </p>
        )}
      </div>
      <TextArea
        label="Note"
        optional
        rows={2}
        maxLength={500}
        placeholder="Anything missing or damaged?"
        value={note}
        onChange={setNote}
      />
      <div className="flex flex-wrap items-center justify-between gap-3 rounded-[18px] bg-canvas px-4 py-3">
        <span className="min-w-0 flex-1 basis-48 text-[15px] text-ink-soft">
          Recorded this way, only you confirm it. {first} can sign as well.
        </span>
        <Button look="soft" size="sm" onClick={() => setSigning(true)} disabled={busy}>
          Let {first} sign
        </Button>
      </div>
    </Dialog>
  );
}
