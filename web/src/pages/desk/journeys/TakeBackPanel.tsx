import { useId, useState } from 'react';
import { useDesk } from '../../../desk/deskContext';
import { firstName } from '../../../desk/people';
import { TAKE_BACK_REASONS, takeBackText } from '../../../desk/scheduleJourney';
import type { Condition, Item, TakeBackReason } from '../../../desk/types';
import { Button, ConditionPicker, Dialog, Panel, TextArea } from '../../../desk/ui';

/**
 * Ends custody without the holder (docs/desk.md, rule 3). It is written for good, so the exact
 * words are shown first and confirmed in a second step.
 */
export function TakeBackPanel({
  item,
  holderName,
  onClose,
}: {
  item: Item;
  holderName: string;
  onClose: () => void;
}) {
  const { data, api, run } = useDesk();
  const group = useId();
  const [reason, setReason] = useState<TakeBackReason>('left');
  const [note, setNote] = useState('');
  const [condition, setCondition] = useState<Condition | null>(null);
  const [tried, setTried] = useState(false);
  const [sure, setSure] = useState(false);
  const [busy, setBusy] = useState(false);
  const first = firstName(holderName);
  const lost = reason === 'lost';
  const record = takeBackText({
    managerName: data.me.name,
    holderName,
    item,
    reason,
    note,
    condition: lost ? null : condition,
    on: data.today,
  });

  async function take() {
    setBusy(true);
    const result = await run(
      () =>
        api.takeBack(item.id, { reason, note: note.trim(), condition: lost ? null : condition }),
      { done: lost ? `${item.name} is marked as lost` : `${item.name} is back with you` },
    );
    setBusy(false);
    setSure(false);
    if (result.ok) onClose();
  }

  return (
    <Panel tone="peach" aria-labelledby="take-back" className="flex-1 gap-4!">
      <h2
        id="take-back"
        tabIndex={-1}
        className="text-[22px] leading-tight font-bold break-words outline-none"
      >
        Take back {item.name}
        {item.tag ? `, ${item.tag},` : ''} without {first}
      </h2>
      <fieldset className="relative flex min-w-0 flex-col gap-1.5">
        <legend className="sr-only">Reason</legend>
        {TAKE_BACK_REASONS.map((r) => (
          <label
            key={r.value}
            className="flex min-h-12 cursor-pointer items-center gap-3 rounded-[14px] bg-[#FFC9B5] px-3.5 py-2 font-semibold has-checked:bg-white has-focus-visible:outline-3 has-focus-visible:outline-offset-2 has-focus-visible:outline-ink"
          >
            <input
              type="radio"
              name={group}
              checked={reason === r.value}
              onChange={() => setReason(r.value)}
              className="peer sr-only"
            />
            <span
              aria-hidden="true"
              className="size-5 shrink-0 rounded-full border-2 border-ink-muted bg-white peer-checked:border-[6px] peer-checked:border-blue"
            />
            {r.label}
          </label>
        ))}
      </fieldset>
      {!lost && (
        <div className="relative">
          <ConditionPicker
            label="Condition, if you have it in front of you"
            value={condition}
            onChange={setCondition}
          />
        </div>
      )}
      <TextArea
        label="What happened"
        rows={2}
        maxLength={500}
        placeholder="A short note for the record"
        value={note}
        onChange={setNote}
        error={
          tried && !note.trim() ? 'Write a few words, so others understand it later.' : undefined
        }
      />
      <p className="rounded-[14px] bg-white p-3.5 text-[15px] break-words">
        <strong>The record will say</strong>
        <br />
        {record}
      </p>
      <div className="flex flex-wrap gap-2">
        <Button
          look="dark"
          className="flex-[1_1_150px]"
          onClick={() => {
            setTried(true);
            if (note.trim()) setSure(true);
          }}
        >
          {lost ? 'Mark as lost' : 'Take it back'}
        </Button>
        <Button look="outline" onClick={onClose}>
          Cancel
        </Button>
      </div>
      <Dialog
        open={sure}
        onClose={() => setSure(false)}
        locked={busy}
        title={lost ? `Mark ${item.name} as lost?` : `Take back ${item.name} without ${first}?`}
        description="This is written into the record for good. It can’t be edited or deleted."
        footer={
          <>
            <Button look="danger" busy={busy} onClick={() => void take()}>
              {lost ? 'Yes, it is lost' : 'Yes, take it back'}
            </Button>
            <Button look="quiet" disabled={busy} onClick={() => setSure(false)}>
              Go back
            </Button>
          </>
        }
      >
        <p className="rounded-[18px] bg-canvas p-4 break-words">{record}</p>
        <p className="text-ink-soft">
          {first} is told in the app, as long as they still have access.
        </p>
      </Dialog>
    </Panel>
  );
}
