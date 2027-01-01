import { useState } from 'react';
import { useDesk } from '../../../desk/deskContext';
import { PickList, itemOf, itemOptions } from '../../../desk/loans';
import type { Condition } from '../../../desk/types';
import { Button, ConditionPicker, Dialog, TextArea, TextField } from '../../../desk/ui';

/** Writes a problem down. Deciding comes after, on the case itself. */
export function ProblemDialog({
  assetId: first,
  onClose,
  onOpened,
}: {
  assetId: string | null;
  onClose: () => void;
  onOpened: (caseId: string) => void;
}) {
  const { data, api, organizationId, run } = useDesk();
  const [assetId, setAssetId] = useState(
    first && data.items.some((i) => i.id === first) ? first : null,
  );
  const [title, setTitle] = useState('');
  const [story, setStory] = useState('');
  const [condition, setCondition] = useState<Condition | null>(null);
  const [tried, setTried] = useState(false);
  const [busy, setBusy] = useState(false);
  const asset = assetId ? itemOf(data, assetId) : undefined;
  const already = data.cases.find((c) => c.assetId === assetId && c.status !== 'closed');

  async function save() {
    setTried(true);
    if (!assetId || !title.trim()) return;
    setBusy(true);
    const result = await run(
      () =>
        api.openCase(organizationId, {
          assetId,
          title: title.trim(),
          ...(story.trim() ? { story: story.trim() } : {}),
          ...(condition ? { conditionAfter: condition } : {}),
        }),
      { done: 'The problem is in the record' },
    );
    setBusy(false);
    if (result.ok) onOpened(result.value);
  }

  return (
    <Dialog
      open
      side="right"
      onClose={onClose}
      onSubmit={() => void save()}
      locked={busy}
      title="Report a problem"
      footer={
        <>
          <Button type="submit" busy={busy}>
            Save the problem
          </Button>
          <Button look="quiet" disabled={busy} onClick={onClose}>
            Cancel
          </Button>
        </>
      }
    >
      <PickList
        label="Item"
        placeholder="Name, number or kind"
        options={itemOptions(data, data.items)}
        value={assetId}
        onChange={setAssetId}
        error={tried && !assetId ? 'Choose the item.' : undefined}
        empty="There are no items yet. Add them under Items first."
      />
      {already && (
        <p className="rounded-[18px] bg-yellow-100 px-4 py-3">
          There is an open case for this item already: “{already.title}”.{' '}
          <button
            type="button"
            onClick={() => onOpened(already.id)}
            className="min-h-8 font-semibold text-blue-deep underline underline-offset-4"
          >
            Open it
          </button>
        </p>
      )}
      <TextField
        label="What is wrong"
        placeholder="The screen has a crack"
        maxLength={160}
        value={title}
        onChange={setTitle}
        error={tried && !title.trim() ? 'Write a few words.' : undefined}
      />
      <TextArea
        label="What happened"
        optional
        rows={4}
        maxLength={2000}
        placeholder="Who noticed it, where and when"
        value={story}
        onChange={setStory}
      />
      <div className="relative">
        <ConditionPicker label="Condition now" value={condition} onChange={setCondition} />
        <p className="mt-2 text-[15px] text-ink-muted">
          {asset?.status === 'available' && (condition === 'damaged' || condition === 'unusable')
            ? 'It is taken out of stock until the case is closed.'
            : 'Leave it out if you have not seen the item.'}
        </p>
      </div>
    </Dialog>
  );
}
