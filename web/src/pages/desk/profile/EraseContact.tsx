import { useState } from 'react';
import { useNavigate } from 'react-router';
import { useDesk } from '../../../desk/deskContext';
import type { Contact } from '../../../desk/types';
import { Button, Dialog } from '../../../desk/ui';

/** For someone who asks to be forgotten. Cannot be undone, so it says exactly what goes. */
export function EraseContact({ contact, holds }: { contact: Contact; holds: boolean }) {
  const { api, run } = useDesk();
  const navigate = useNavigate();
  const [asking, setAsking] = useState(false);
  const [busy, setBusy] = useState(false);

  async function erase() {
    setBusy(true);
    const result = await run(() => api.eraseContact(contact.id), {
      done: 'Personal details erased',
    });
    setBusy(false);
    if (!result.ok) return;
    setAsking(false);
    void navigate(contact.companyId ? `/people/company/${contact.companyId}` : '/people');
  }

  return (
    <section>
      <Button look="quiet" size="sm" disabled={holds} onClick={() => setAsking(true)}>
        Erase personal details
      </Button>
      {holds && (
        <p className="mt-2 text-[15px] text-ink-muted">
          Possible once everything they have is back.
        </p>
      )}
      <Dialog
        open={asking}
        onClose={() => setAsking(false)}
        locked={busy}
        title={`Erase the details of ${contact.name}?`}
        description="This cannot be undone."
        footer={
          <>
            <Button look="danger" busy={busy} onClick={() => void erase()}>
              Erase for good
            </Button>
            <Button look="quiet" onClick={() => setAsking(false)} disabled={busy}>
              Keep
            </Button>
          </>
        }
      >
        <div>
          <h3 className="font-bold">What goes</h3>
          <ul className="mt-1 list-disc space-y-1 pl-5">
            <li>Name, email address, phone number and job title</li>
            <li>Their signatures, and the notes and calls on this page</li>
            <li>Bookings that have not started</li>
          </ul>
        </div>
        <div>
          <h3 className="font-bold">What stays</h3>
          <p className="mt-1">
            That an item was lent and came back, with its dates and condition. The record then says
            “Former contact”.
          </p>
        </div>
      </Dialog>
    </section>
  );
}
