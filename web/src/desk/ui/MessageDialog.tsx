import { useState } from 'react';
import { firstName } from '../people';
import { mailtoHref, type Message } from '../scheduleMessages';
import { useDesk } from '../deskContext';
import { Button } from './Button';
import { Dialog } from './Dialog';
import { TextArea, TextField } from './Field';
import { useToast } from './toastContext';

/** Where the note "Reminder prepared" goes. Exactly one id. */
export type MessageAbout = { companyId: string } | { contactId: string } | { memberId: string };

/**
 * A finished text that opens in the user's own mail program. The Desk cannot know whether it was
 * sent, so the timeline only says that it was prepared.
 */
export function MessageDialog({
  open,
  onClose,
  name,
  message,
  about,
  reminder = true,
  onPrepared,
}: {
  open: boolean;
  onClose: () => void;
  /** The person it goes to. */
  name: string;
  message: Message;
  about: MessageAbout | null;
  /** False for an ordinary message. */
  reminder?: boolean;
  onPrepared?: () => void;
}) {
  const { api, organizationId, canManage, run } = useDesk();
  const toast = useToast();
  const [to, setTo] = useState<string | null>(null);
  const [body, setBody] = useState<string | null>(null);
  const address = to ?? message.to ?? '';
  const text = body ?? message.body;
  const valid = /^\S+@\S+\.\S+$/.test(address.trim());

  function close() {
    setTo(null);
    setBody(null);
    onClose();
  }

  async function note(how: string) {
    if (about && canManage) {
      await run(
        () =>
          api.addEntry(organizationId, {
            ...about,
            kind: 'message',
            title: `${reminder ? 'Reminder' : 'Message'} prepared for ${name}`,
            body: text.trim(),
          }),
        { done: how },
      );
    }
    onPrepared?.();
    close();
  }

  return (
    <Dialog
      open={open}
      onClose={close}
      title={reminder ? `Remind ${firstName(name)}` : `Write to ${firstName(name)}`}
      description="It opens in your own mail program. You send it from there."
      footer={
        <>
          {/* A link, because browsers only open mail programs from a real click. */}
          <a
            href={
              valid
                ? mailtoHref({ to: address.trim(), subject: message.subject, body: text })
                : undefined
            }
            aria-disabled={!valid || undefined}
            onClick={(e) => {
              if (valid) void note('Opened in your mail program');
              else e.preventDefault();
            }}
            role="link"
            className="inline-flex min-h-12 items-center justify-center rounded-control bg-orange px-[22px] text-center font-bold text-on-orange hover:bg-orange-hover aria-disabled:cursor-not-allowed aria-disabled:opacity-60"
          >
            Open in mail
          </a>
          <Button
            look="quiet"
            onClick={() => {
              navigator.clipboard.writeText(text).then(
                () => void note('Text copied'),
                () => toast({ tone: 'error', text: 'The text could not be copied.' }),
              );
            }}
          >
            Copy the text
          </Button>
        </>
      }
    >
      <TextField
        label={`Email address of ${name}`}
        type="email"
        value={address}
        onChange={setTo}
        {...(message.to ? {} : { hint: 'No address is saved. Enter one, or copy the text.' })}
      />
      <TextArea label="Message" rows={9} value={text} onChange={setBody} />
    </Dialog>
  );
}
