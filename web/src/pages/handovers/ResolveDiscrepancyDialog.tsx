import { useState } from 'react';
import { useOrg } from '../../org/OrgContext';
import { useResolveDiscrepancy } from '../../data/handovers';
import { ConfirmDialog } from '../../components/ConfirmDialog';
import { TextAreaField } from '../../components/Field';
import { ErrorAlert } from '../../components/Alert';
import { RESOLUTION_MAX, validateResolutionNote } from '../../lib/handovers';

export function ResolveDiscrepancyDialog({
  discrepancyId,
  summary,
  onClose,
  onResolved,
}: {
  discrepancyId: string | null;
  summary: string;
  onClose: () => void;
  onResolved?: () => void;
}) {
  const { current } = useOrg();
  const resolve = useResolveDiscrepancy(current.organization.id);
  const [note, setNote] = useState('');
  const [error, setError] = useState<string | undefined>();

  function close() {
    setNote('');
    setError(undefined);
    resolve.reset();
    onClose();
  }

  return (
    <ConfirmDialog
      open={discrepancyId !== null}
      title="Resolve discrepancy"
      confirmLabel="Mark resolved"
      busy={resolve.isPending}
      onClose={close}
      onConfirm={() => {
        const found = validateResolutionNote(note);
        setError(found);
        if (found || !discrepancyId) return;
        resolve.mutate(
          { id: discrepancyId, note },
          {
            onSuccess: () => {
              close();
              onResolved?.();
            },
          },
        );
      }}
    >
      <p className="text-ink">{summary}</p>
      <p>The note is kept with the handover record and can’t be changed later.</p>
      {resolve.isError && <ErrorAlert error={resolve.error} />}
      <TextAreaField
        label="Resolution note"
        required
        rows={4}
        maxLength={RESOLUTION_MAX}
        value={note}
        error={error}
        hint={`${note.trim().length}/${RESOLUTION_MAX} — for example “Charger replaced from stock”.`}
        onChange={(e) => {
          setNote(e.target.value);
          setError(undefined);
        }}
      />
    </ConfirmDialog>
  );
}
