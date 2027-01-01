import { useState } from 'react';
import { useDesk } from '../../../desk/deskContext';
import { PickList, itemOf, itemOptions } from '../../../desk/loans';
import { partyOf } from '../../../desk/people';
import { rangeText, similarFreeItems } from '../../../desk/schedule';
import type { Loan } from '../../../desk/types';
import { Button, Dialog } from '../../../desk/ui';

/** Gives a booking another item for the same days, when the one it was for is not there. */
export function SwapDialog({ loan, onClose }: { loan: Loan; onClose: () => void }) {
  const { data, api, run } = useDesk();
  const free = similarFreeItems(data, loan.assetId, loan.startsOn, loan.dueOn);
  const [assetId, setAssetId] = useState<string | null>(null);
  const [tried, setTried] = useState(false);
  const [busy, setBusy] = useState(false);
  const old = itemOf(data, loan.assetId);
  const who = partyOf(data, loan);

  async function save() {
    setTried(true);
    if (!assetId) return;
    setBusy(true);
    const result = await run(
      async () => {
        // An item changes together with a step, so the booking goes back one and forward again.
        if (loan.status === 'ready') await api.moveLoan(loan.id, 'approved', { assetId });
        else {
          await api.moveLoan(loan.id, 'asked', { assetId });
          await api.moveLoan(loan.id, 'approved');
        }
      },
      { done: `${itemOf(data, assetId)?.name ?? 'The item'} is booked for ${who.name} instead` },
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
      title="Offer another item"
      description={`Instead of ${old?.name ?? 'the item'}, for ${who.name}, ${rangeText(loan.startsOn, loan.dueOn)}.`}
      footer={
        <>
          <Button type="submit" busy={busy} disabled={free.length === 0}>
            Change the booking
          </Button>
          <Button look="quiet" disabled={busy} onClick={onClose}>
            Cancel
          </Button>
        </>
      }
    >
      <PickList
        label="Free on those days"
        placeholder="Name or number"
        options={itemOptions(data, free)}
        value={assetId}
        onChange={setAssetId}
        error={tried && !assetId ? 'Choose an item.' : undefined}
        empty="Nothing of this kind is free then. Cancel the booking under Requests, or choose other days."
      />
    </Dialog>
  );
}
