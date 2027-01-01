import { useState } from 'react';
import { useDesk } from '../../../desk/deskContext';
import type { EntryKind } from '../../../desk/types';
import { Button, Dialog, FilterTabs, TextArea, TextField } from '../../../desk/ui';
import type { MessageAbout } from '../../../desk/ui/MessageDialog';

const KINDS: readonly { value: EntryKind; label: string; example: string }[] = [
  { value: 'call', label: 'Call', example: 'Tim called about the drill' },
  { value: 'message', label: 'Message', example: 'Petra asked for the drill' },
  { value: 'agreement', label: 'Agreement', example: 'Loan agreement signed' },
  { value: 'note', label: 'Note', example: 'Picks up at the Spandau store' },
];

/** Writes down what was said or agreed. Entries stay: they are the memory of the team. */
export function EntryDialog({ about, onClose }: { about: MessageAbout; onClose: () => void }) {
  const { api, organizationId, run } = useDesk();
  const [kind, setKind] = useState<EntryKind>('call');
  const [title, setTitle] = useState('');
  const [body, setBody] = useState('');
  const [until, setUntil] = useState('');
  const [tried, setTried] = useState(false);
  const [busy, setBusy] = useState(false);

  async function save() {
    setTried(true);
    if (!title.trim()) return;
    setBusy(true);
    const result = await run(
      () =>
        api.addEntry(organizationId, {
          ...about,
          kind,
          title: title.trim(),
          body: body.trim() || null,
          validUntil: kind === 'agreement' && until ? until : null,
        }),
      { done: 'Saved' },
    );
    setBusy(false);
    if (result.ok) onClose();
  }

  return (
    <Dialog
      open
      onClose={onClose}
      locked={busy}
      title="Write down what was said"
      onSubmit={() => void save()}
      footer={
        <>
          <Button type="submit" busy={busy}>
            Save
          </Button>
          <Button look="quiet" onClick={onClose} disabled={busy}>
            Cancel
          </Button>
        </>
      }
    >
      <FilterTabs label="Kind" size="sm" on="white" tabs={KINDS} value={kind} onChange={setKind} />
      <TextField
        label="In one line"
        value={title}
        onChange={setTitle}
        maxLength={160}
        placeholder={KINDS.find((k) => k.value === kind)?.example}
        error={tried && !title.trim() ? 'Write one line, so others understand it.' : undefined}
      />
      <TextArea
        label="Details"
        optional
        value={body}
        onChange={setBody}
        maxLength={4000}
        rows={4}
      />
      {kind === 'agreement' && (
        <TextField label="Valid until" optional type="date" value={until} onChange={setUntil} />
      )}
    </Dialog>
  );
}
