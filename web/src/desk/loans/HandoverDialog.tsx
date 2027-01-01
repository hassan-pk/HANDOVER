import { useEffect } from 'react';
import { QrImage } from '../../components/QrImage';
import { assetQrPayload } from '../../lib/qr';
import { useDesk } from '../deskContext';
import { DEMO } from '../deskClient';
import { firstName } from '../people';
import type { Item } from '../types';
import { Button, ButtonLink, Dialog, Glyph } from '../ui';

const POLL_MS = 6000;

/**
 * Custody of a colleague changes only when both confirm it in the app (docs/desk.md, rule 1). This
 * shows how, and notices when it has happened. `done` comes from the page's fresh data.
 */
export function HandoverDialog({
  item,
  person,
  direction,
  done,
  onClose,
}: {
  item: Item | null;
  /** The colleague on the other side. */
  person: string;
  /** `back`: they return it. `out`: they receive it. */
  direction: 'out' | 'back';
  done: boolean;
  onClose: () => void;
}) {
  const { reload } = useDesk();
  const waiting = item !== null && !done && !DEMO;
  useEffect(() => {
    if (!waiting) return;
    const timer = setInterval(() => {
      // A tab in the background asks again as soon as it is looked at.
      if (!document.hidden) void reload();
    }, POLL_MS);
    return () => clearInterval(timer);
  }, [waiting, reload]);

  const first = firstName(person);
  const back = direction === 'back';
  const link = item?.qrToken ? assetQrPayload(item.qrToken) : null;
  return (
    <Dialog
      open={item !== null}
      onClose={onClose}
      title={
        done
          ? back
            ? `${item?.name ?? 'It'} is back`
            : `${first} has it now`
          : back
            ? `Check in ${item?.name ?? ''} with the app`
            : `Hand over ${item?.name ?? ''} with the app`
      }
      footer={
        <>
          {link && !done && (
            <ButtonLink href={link} look="blue" className="lg:hidden">
              Open the Handover app
            </ButtonLink>
          )}
          <Button look={done ? 'main' : 'quiet'} onClick={onClose}>
            {done ? 'Done' : 'Close'}
          </Button>
        </>
      }
    >
      {item && done ? (
        <p role="status" className="flex items-center gap-3 rounded-[20px] bg-green-100 p-5">
          <Glyph name="check" weight={2.4} />
          <span>
            {back
              ? `The return from ${person} is signed and in the record.`
              : `${person} confirmed it. The handover is in the record.`}
          </span>
        </p>
      ) : item ? (
        <div className="grid items-center gap-6 sm:grid-cols-[176px_1fr]">
          {link ? (
            <div className="mx-auto rounded-[22px] border border-line bg-white p-4">
              <QrImage
                payload={link}
                alt={`QR code of ${item.name}${item.tag ? `, ${item.tag}` : ''}`}
                className="size-36"
              />
            </div>
          ) : (
            <ButtonLink to={`/items/${item.id}`} look="soft">
              Show the item and its QR code
            </ButtonLink>
          )}
          <ol className="flex list-none flex-col gap-3">
            {[
              back
                ? `${first} scans this code, or the label on the item, with their phone.`
                : 'Scan this code, or the label on the item, with your phone.',
              back
                ? `In the Handover app they choose “Return”, check the condition and sign.`
                : `In the Handover app, choose “Hand over” and ${person}. Check the condition and sign.`,
              back
                ? 'You get it on your phone, check it and sign.'
                : `${first} accepts and signs on their phone.`,
            ].map((step, i) => (
              <li key={step} className="flex gap-3">
                <span className="grid size-7 shrink-0 place-items-center rounded-full bg-blue-50 text-sm font-bold text-blue-deep">
                  {i + 1}
                </span>
                {step}
              </li>
            ))}
          </ol>
        </div>
      ) : null}
      {item && !done && (
        <p className="text-[15px] text-ink-soft" role="status">
          {DEMO
            ? 'This is sample data, so no handover will arrive here. With your own account this page updates by itself.'
            : 'This page updates by itself as soon as both have signed.'}
        </p>
      )}
    </Dialog>
  );
}
