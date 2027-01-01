import { useState } from 'react';
import { addDays } from '../../lib/dates';
import { useDesk } from '../deskContext';
import { partyOf } from '../people';
import { conflictsFor, daysLate, longDay, shortDay } from '../schedule';
import type { Loan } from '../types';
import { Button } from './Button';
import { Dialog } from './Dialog';
import { TextField } from './Field';

/** Gives a loan a later last day, and says at once when someone else has the item by then. */
export function ExtendDialog({ loan, onClose }: { loan: Loan | null; onClose: () => void }) {
  return (
    <Dialog open={loan !== null} onClose={onClose} title="Extend the loan">
      {loan && <ExtendForm key={loan.id} loan={loan} onClose={onClose} />}
    </Dialog>
  );
}

function ExtendForm({ loan, onClose }: { loan: Loan; onClose: () => void }) {
  const { data, api, run } = useDesk();
  const late = daysLate(loan, data.today) > 0;
  const first = late ? data.today : addDays(loan.dueOn, 1);
  const [day, setDay] = useState(addDays(late ? data.today : loan.dueOn, late ? 2 : 7));
  const [busy, setBusy] = useState(false);
  const [refused, setRefused] = useState<string>();
  const item = data.items.find((i) => i.id === loan.assetId);
  const who = partyOf(data, loan);
  const clash = conflictsFor(
    data.loans,
    loan.assetId,
    loan.startsOn,
    day,
    data.today,
    loan.id,
  ).find((other) => other.status !== 'out');
  const error =
    day < first
      ? `Choose ${shortDay(first)} or later.`
      : clash
        ? `${partyOf(data, clash).name} has it booked from ${longDay(clash.startsOn)}.`
        : refused;

  async function save() {
    if (error) return;
    setBusy(true);
    const result = await run(() => api.extendLoan(loan.id, day), {
      done: `${who.name} can keep it until ${shortDay(day)}`,
      quiet: true,
    });
    setBusy(false);
    if (result.ok) onClose();
    else setRefused(result.error.description ?? result.error.title);
  }

  return (
    <form
      noValidate
      className="flex flex-col gap-5"
      onSubmit={(e) => {
        e.preventDefault();
        void save();
      }}
    >
      <p>
        {who.name} has the {item?.name ?? 'item'}. It was lent until {longDay(loan.dueOn)}.
      </p>
      <TextField
        label="New last day"
        type="date"
        min={first}
        value={day}
        onChange={(value) => {
          setDay(value);
          setRefused(undefined);
        }}
        error={error}
      />
      <div className="flex flex-wrap gap-2.5 *:max-sm:flex-1">
        <Button type="submit" busy={busy} disabled={Boolean(error)}>
          Extend
        </Button>
        <Button look="quiet" onClick={onClose}>
          Cancel
        </Button>
      </div>
    </form>
  );
}
