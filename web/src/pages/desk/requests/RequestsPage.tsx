import { useState } from 'react';
import { useSearchParams } from 'react-router';
import { useDesk } from '../../../desk/deskContext';
import {
  GuestLinkDialog,
  HandoverDialog,
  LoanForm,
  ReturnDialog,
  itemOf,
} from '../../../desk/loans';
import { firstName, partyOf } from '../../../desk/people';
import { boardColumns, longDay } from '../../../desk/schedule';
import { itemTitle, type Message } from '../../../desk/scheduleMessages';
import type { Item, Loan } from '../../../desk/types';
import {
  Button,
  Dialog,
  EmptyState,
  ExtendDialog,
  Glyph,
  MessageDialog,
  PageTitle,
  Panel,
  TextArea,
} from '../../../desk/ui';
import { DecisionPanel } from './DecisionPanel';
import { RequestBoard } from './RequestBoard';
import { RequestSheet } from './RequestSheet';

type Open = {
  what: 'sheet' | 'extend' | 'handover' | 'sign' | 'return' | 'decline';
  loanId: string;
} | null;
/** The last answer, so that the person can be told about it. */
type Answer = { loanId: string; yes: boolean; askedFor: string } | null;

export default function RequestsPage() {
  const { data, api, run, canManage } = useDesk();
  const [params, setParams] = useSearchParams();
  const [open, setOpen] = useState<Open>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [answer, setAnswer] = useState<Answer>(null);
  const [writing, setWriting] = useState(false);

  const asked = boardColumns(data.loans, data.today)[0]?.loans ?? [];
  const current = canManage
    ? (asked.find((l) => l.id === params.get('request')) ?? asked[0])
    : undefined;
  const openLoan = open ? data.loans.find((l) => l.id === open.loanId) : undefined;
  const answered = answer ? data.loans.find((l) => l.id === answer.loanId) : undefined;
  const close = () => setOpen(null);

  function setParam(name: string, value: string | null) {
    setParams(
      (old) => {
        const next = new URLSearchParams(old);
        if (value === null) next.delete(name);
        else next.set(name, value);
        return next;
      },
      { replace: true },
    );
  }

  function decide(loan: Loan) {
    setAnswer(null);
    setParam('request', loan.id);
    // The panel is above the board; on a phone it is out of sight.
    requestAnimationFrame(() => {
      const heading = document.getElementById('decide');
      heading?.focus({ preventScroll: true });
      heading?.closest('section')?.scrollIntoView({ block: 'center', behavior: 'smooth' });
    });
  }

  async function approve(loan: Loan, item: Item) {
    setBusy(loan.id);
    const result = await run(() =>
      api.moveLoan(loan.id, 'approved', item.id === loan.assetId ? {} : { assetId: item.id }),
    );
    setBusy(null);
    if (result.ok) setAnswer({ loanId: loan.id, yes: true, askedFor: loan.assetId });
  }

  async function takeBackAnswer(loanId: string, askedFor: string) {
    setBusy(loanId);
    const result = await run(() => api.moveLoan(loanId, 'asked', { assetId: askedFor }), {
      done: 'The request is open again',
    });
    setBusy(null);
    if (result.ok) setAnswer(null);
  }

  async function step(loan: Loan, direction: 'next' | 'back') {
    const item = itemOf(data, loan.assetId)?.name ?? 'The item';
    const who = partyOf(data, loan).name;
    if (direction === 'next' && loan.status === 'ready') {
      setOpen({ what: loan.memberId ? 'handover' : 'sign', loanId: loan.id });
      return;
    }
    if (direction === 'next' && loan.status === 'out') {
      setOpen({ what: 'return', loanId: loan.id });
      return;
    }
    const from = loan.status;
    const to =
      direction === 'next' ? 'ready' : loan.status === 'ready' ? 'approved' : ('asked' as const);
    setBusy(loan.id);
    await run(() => api.moveLoan(loan.id, to), {
      done:
        to === 'ready'
          ? `${item} is ready for ${who}`
          : to === 'approved'
            ? `${item} is back in Approved`
            : `${item} is back in Asked`,
      undo: () => api.moveLoan(loan.id, from),
    });
    setBusy(null);
  }

  const empty = data.loans.length === 0 && data.journeys.length === 0;
  const n = asked.length;
  const title = !canManage
    ? 'Your requests'
    : n === 0
      ? 'Every request is answered'
      : n === 1
        ? 'One request to answer'
        : `${n} requests to answer`;
  const person = answered ? partyOf(data, answered) : null;

  return (
    <>
      <PageTitle
        title={title}
        tab="Requests"
        sub={
          canManage
            ? 'From the first question to the item back on the shelf'
            : 'What you asked for and what you have'
        }
      >
        {!empty && (
          <Button className="whitespace-nowrap max-sm:w-full" onClick={() => setParam('new', '1')}>
            {canManage ? 'New request' : 'Ask for an item'}
          </Button>
        )}
      </PageTitle>

      {answered && person && answer && (
        <div
          role="status"
          className="flex flex-wrap items-center gap-x-4 gap-y-2.5 rounded-[20px] bg-green-100 py-3 pr-3 pl-5 text-green-ink"
        >
          <span className="min-w-0 flex-1 basis-52 font-semibold break-words">
            {answer.yes
              ? `Approved. ${itemOf(data, answered.assetId)?.name ?? 'The item'} is booked for ${person.name}.`
              : `You said no to ${person.name}.`}
          </span>
          <span className="flex gap-2">
            <Button look="dark" size="sm" onClick={() => setWriting(true)}>
              Tell {firstName(person.person)}
            </Button>
            {answer.yes && answered.status === 'approved' && (
              <Button
                look="outline"
                size="sm"
                busy={busy === answered.id}
                onClick={() => void takeBackAnswer(answered.id, answer.askedFor)}
              >
                Undo
              </Button>
            )}
            <button
              type="button"
              aria-label="Close"
              onClick={() => setAnswer(null)}
              className="grid size-11 place-items-center rounded-[14px] hover:bg-white/60"
            >
              <Glyph name="close" />
            </button>
          </span>
        </div>
      )}

      {current && (
        <DecisionPanel
          key={current.id}
          loan={current}
          busy={busy === current.id}
          onApprove={(item) => void approve(current, item)}
          onDecline={() => setOpen({ what: 'decline', loanId: current.id })}
        />
      )}

      {empty ? (
        <Panel bare>
          <EmptyState
            art="Camera"
            title={
              canManage ? 'Nobody has asked for anything yet' : 'You have not asked for anything'
            }
            action={
              <Button onClick={() => setParam('new', '1')}>
                {canManage ? 'New request' : 'Ask for an item'}
              </Button>
            }
          >
            {canManage
              ? 'Enter a request here, or book an item for someone under Loans.'
              : 'Say what you need and for how long. Your manager sees it at once.'}
          </EmptyState>
        </Panel>
      ) : (
        <RequestBoard
          selected={current?.id ?? null}
          busy={busy}
          onDecide={decide}
          onStep={(loan, direction) => void step(loan, direction)}
          onOpen={(loan) => setOpen({ what: 'sheet', loanId: loan.id })}
        />
      )}

      <LoanForm
        open={params.get('new') === '1'}
        book={false}
        onClose={() => setParam('new', null)}
      />
      {open?.what === 'sheet' && openLoan && (
        <RequestSheet
          loan={openLoan}
          onClose={close}
          onExtend={() => setOpen({ what: 'extend', loanId: openLoan.id })}
        />
      )}
      <ExtendDialog loan={open?.what === 'extend' ? (openLoan ?? null) : null} onClose={close} />
      <ReturnDialog loan={open?.what === 'return' ? (openLoan ?? null) : null} onClose={close} />
      <GuestLinkDialog
        loan={open?.what === 'sign' ? (openLoan ?? null) : null}
        kind="out"
        onClose={close}
      />
      {open?.what === 'handover' && openLoan && (
        <HandoverDialog
          item={itemOf(data, openLoan.assetId) ?? null}
          person={partyOf(data, openLoan).person}
          direction="out"
          done={openLoan.status === 'out'}
          onClose={close}
        />
      )}
      {open?.what === 'decline' && openLoan && (
        <DeclineDialog
          loan={openLoan}
          onClose={close}
          onDone={() => {
            close();
            setAnswer({ loanId: openLoan.id, yes: false, askedFor: openLoan.assetId });
          }}
        />
      )}
      {writing && answered && person && answer && (
        <MessageDialog
          open
          reminder={false}
          name={person.person}
          about={
            answered.memberId
              ? { memberId: answered.memberId }
              : answered.contactId
                ? { contactId: answered.contactId }
                : null
          }
          message={answerMessage(data, answered, answer.yes)}
          onPrepared={() => setAnswer(null)}
          onClose={() => setWriting(false)}
        />
      )}
    </>
  );
}

function answerMessage(
  data: ReturnType<typeof useDesk>['data'],
  loan: Loan,
  yes: boolean,
): Message {
  const who = partyOf(data, loan);
  const item = itemOf(data, loan.assetId);
  const name = item ? itemTitle(item) : 'item';
  const days =
    loan.startsOn === loan.dueOn
      ? `on ${longDay(loan.startsOn, data.today)}`
      : `from ${longDay(loan.startsOn, data.today)} until ${longDay(loan.dueOn, data.today)}`;
  const text = yes
    ? `yes, you can have the ${name} ${days}.${loan.dueOn === loan.startsOn ? '' : ' Please bring it back by then.'}`
    : `I can’t lend you the ${name} ${days}.${loan.note ? ` ${loan.note}` : ''}`;
  return {
    to: who.email,
    subject: `${yes ? 'Booked for you' : 'Your request'}: ${name}`,
    body: `Hello ${firstName(who.person)},\n\n${text}\n\nThank you,\n${data.me.name}\n${data.organizationName}`,
  };
}

function DeclineDialog({
  loan,
  onClose,
  onDone,
}: {
  loan: Loan;
  onClose: () => void;
  onDone: () => void;
}) {
  const { data, api, run } = useDesk();
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const who = partyOf(data, loan);

  async function save() {
    setBusy(true);
    const result = await run(() =>
      api.moveLoan(loan.id, 'declined', note.trim() ? { note: note.trim() } : {}),
    );
    setBusy(false);
    if (result.ok) onDone();
  }

  return (
    <Dialog
      open
      onClose={onClose}
      onSubmit={() => void save()}
      locked={busy}
      title={`Say no to ${firstName(who.person)}?`}
      description={`${itemOf(data, loan.assetId)?.name ?? 'The item'} leaves the board. They can ask again.`}
      footer={
        <>
          <Button type="submit" look="dark" busy={busy}>
            Say no
          </Button>
          <Button look="quiet" onClick={onClose} disabled={busy}>
            Cancel
          </Button>
        </>
      }
    >
      <TextArea
        label="Why"
        optional
        rows={3}
        maxLength={500}
        placeholder="We need it ourselves that week."
        hint="It is saved with the request and goes into your message."
        value={note}
        onChange={setNote}
      />
    </Dialog>
  );
}
