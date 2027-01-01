import { useEffect, useState } from 'react';
import { QrImage } from '../../components/QrImage';
import type { FriendlyError } from '../../lib/errors';
import { useDesk } from '../deskContext';
import { firstName, partyOf } from '../people';
import { longDay } from '../schedule';
import { guestLink, localTime } from '../scheduleMessages';
import type { Loan } from '../types';
import { Button, Dialog, Glyph, MessageDialog, Notice, useToast } from '../ui';
import { itemOf, returnText } from './loanText';

/** A link that an outside borrower can sign without an account (docs/desk.md, rule 2). */
export function GuestLinkDialog({
  loan,
  kind,
  onClose,
}: {
  loan: Loan | null;
  kind: 'out' | 'back';
  onClose: () => void;
}) {
  return loan ? <OpenLink key={loan.id + kind} loan={loan} kind={kind} onClose={onClose} /> : null;
}

const POLL_MS = 8000;

function OpenLink({
  loan,
  kind,
  onClose,
}: {
  loan: Loan;
  kind: 'out' | 'back';
  onClose: () => void;
}) {
  const { data, api, run, reload } = useDesk();
  const toast = useToast();
  const [link, setLink] = useState<{ url: string; until: string } | null>(null);
  const [error, setError] = useState<FriendlyError | null>(null);
  const [busy, setBusy] = useState(false);
  const [writing, setWriting] = useState(false);
  const who = partyOf(data, loan);
  const first = firstName(who.person);
  const item = itemOf(data, loan.assetId);
  const fresh = data.loans.find((l) => l.id === loan.id);
  const signed = kind === 'out' ? fresh?.status === 'out' : fresh?.status === 'back';

  const waiting = link !== null && !signed;
  useEffect(() => {
    if (!waiting) return;
    const timer = setInterval(() => {
      if (!document.hidden) void reload();
    }, POLL_MS);
    return () => clearInterval(timer);
  }, [waiting, reload]);

  async function create() {
    setBusy(true);
    setError(null);
    const result = await run(() => api.createGuestLink(loan.id, kind), { quiet: true });
    setBusy(false);
    if (result.ok) {
      const { token, expiresAt } = result.value;
      setLink({
        url: guestLink(token, window.location.origin),
        until: longDay(localTime(expiresAt, data.timeZone).day, data.today),
      });
    } else setError(result.error);
  }

  if (writing && link) {
    const name = item?.name ?? 'the item';
    return (
      <MessageDialog
        open
        reminder={false}
        name={who.person}
        about={loan.contactId ? { contactId: loan.contactId } : null}
        message={{
          to: who.email,
          subject: kind === 'out' ? `Please sign for ${name}` : `Please sign the return of ${name}`,
          body: `Hello ${first},\n\n${
            kind === 'out'
              ? `please check ${name} and sign that you received it. It is yours until ${longDay(loan.dueOn, data.today)}.`
              : `please sign that you returned ${name}.`
          }\n\n${link.url}\n\nThe link works until ${link.until}. You need no account.\n\nThank you,\n${data.me.name}\n${data.organizationName}`,
        }}
        onClose={() => setWriting(false)}
      />
    );
  }

  return (
    <Dialog
      open
      onClose={onClose}
      locked={busy}
      title={
        signed
          ? `${first} has signed`
          : kind === 'out'
            ? `Let ${first} sign for it`
            : `Let ${first} sign the return`
      }
      description={
        signed
          ? undefined
          : `${first} checks the ${item?.name ?? 'item'} and signs on a phone or computer. No account needed.`
      }
      footer={
        signed ? (
          <Button onClick={onClose}>Done</Button>
        ) : link ? (
          <>
            <Button onClick={() => setWriting(true)}>Write an email</Button>
            <Button
              look="soft"
              onClick={() => {
                navigator.clipboard.writeText(link.url).then(
                  () => toast({ text: 'Link copied' }),
                  () =>
                    toast({
                      tone: 'error',
                      text: 'The link could not be copied.',
                      detail: 'Select it and copy it by hand.',
                    }),
                );
              }}
            >
              Copy the link
            </Button>
          </>
        ) : (
          <>
            <Button busy={busy} onClick={() => void create()}>
              Create the link
            </Button>
            <Button look="quiet" onClick={onClose} disabled={busy}>
              Cancel
            </Button>
          </>
        )
      }
    >
      {signed ? (
        <p role="status" className="flex items-center gap-3 rounded-[20px] bg-green-100 p-5">
          <Glyph name="check" weight={2.4} />
          {kind === 'out'
            ? `${item?.name ?? 'The item'} is with ${who.name} now.`
            : `${returnText(item?.name ?? 'The item', fresh?.conditionBack ?? null)}.`}
        </p>
      ) : link ? (
        <>
          <div className="grid items-center gap-5 sm:grid-cols-[176px_1fr]">
            <div className="mx-auto rounded-[22px] border border-line p-4">
              <QrImage payload={link.url} alt="QR code of the signing link" className="size-36" />
            </div>
            <div className="min-w-0">
              <p className="font-semibold">Is {first} with you?</p>
              <p className="text-ink-soft">
                Let them scan the code with their phone’s camera. Otherwise send the link.
              </p>
            </div>
          </div>
          <input
            readOnly
            aria-label="Signing link"
            value={link.url}
            onFocus={(e) => e.target.select()}
            className="h-12 w-full min-w-0 rounded-[14px] border border-line-strong bg-canvas px-4 text-[15px]"
          />
          <p role="status" className="text-[15px] text-ink-soft">
            It works once, until {link.until}. This page updates when {first} has signed.
          </p>
        </>
      ) : (
        <ul className="flex list-none flex-col gap-2.5 text-ink-soft">
          <li>
            {kind === 'out'
              ? 'The item stays in stock until they sign.'
              : 'The loan ends when they sign.'}
          </li>
          <li>The link works once and for 14 days.</li>
          <li>A new link ends the one before it.</li>
        </ul>
      )}
      {error && (
        <Notice tone="error" title={error.title}>
          {error.description}
        </Notice>
      )}
    </Dialog>
  );
}
