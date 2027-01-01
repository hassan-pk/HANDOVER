import { Link } from 'react-router';
import { useDesk } from '../../../desk/deskContext';
import { GuestLinkDialog, HandoverDialog, ReturnDialog, itemOf } from '../../../desk/loans';
import { firstName, partyOf } from '../../../desk/people';
import {
  bookingAtRisk,
  countDays,
  daysLate,
  isLate,
  longDay,
  rangeText,
  returnRecord,
  shortDay,
  weekday,
} from '../../../desk/schedule';
import { loanMessage, localTime } from '../../../desk/scheduleMessages';
import type { DeskData, Loan } from '../../../desk/types';
import {
  Avatar,
  Button,
  ButtonLink,
  ExtendDialog,
  Glyph,
  MessageDialog,
  cx,
} from '../../../desk/ui';
import { SwapDialog } from './SwapDialog';

function words(data: DeskData, loan: Loan): { head: string; body: string } {
  const who = partyOf(data, loan);
  const { today } = data;
  const day = (d: string) => longDay(d, today);
  const late = daysLate(loan, today);
  const lender = data.staff.find((s) => s.memberId === loan.createdByMemberId)?.name;
  const went = loan.outAt ? localTime(loan.outAt, data.timeZone).day : loan.startsOn;
  const lent = `${lender ?? 'A colleague'} lent it on ${day(went)}${
    loan.conditionOut ? `, condition ${loan.conditionOut}` : ''
  }.`;
  const risk = bookingAtRisk(data.loans, loan, today);
  if (late > 0) {
    const record = returnRecord(data, loan);
    const next = risk && firstName(partyOf(data, risk).person);
    const needs =
      risk && next
        ? `, and ${next} needs it ${risk.startsOn <= today ? 'now' : `on ${weekday(risk.startsOn)}`}`
        : '';
    return {
      head: `${countDays(late)} late${needs}`,
      body: [
        `Due back on ${day(loan.dueOn)}.`,
        lent,
        record.total > 0
          ? `${who.name} returned ${record.onTime} of ${record.total} earlier loans on time.`
          : '',
      ]
        .filter(Boolean)
        .join(' '),
    };
  }
  switch (loan.status) {
    case 'out':
      return {
        head: loan.dueOn === today ? 'Comes back today' : `Comes back on ${day(loan.dueOn)}`,
        body: `${lent}${loan.purpose ? ` For: ${loan.purpose}.` : ''}`,
      };
    case 'asked':
      return {
        head: `${firstName(who.person)} asks for it, ${rangeText(loan.startsOn, loan.dueOn)}`,
        body: `${loan.purpose ? `For: ${loan.purpose}. ` : ''}Nothing is booked until you approve it.`,
      };
    case 'back':
      return {
        head: `Came back on ${day(loan.backAt ? localTime(loan.backAt, data.timeZone).day : loan.dueOn)}`,
        body: `${lent}${loan.conditionBack ? ` It came back ${loan.conditionBack}.` : ''}${
          loan.note ? ` ${loan.note}` : ''
        }`,
      };
    default: {
      const holder = data.loans.find((l) => l.assetId === loan.assetId && isLate(l, today));
      return {
        head: `Booked from ${day(loan.startsOn)}`,
        body: holder
          ? `At risk: ${partyOf(data, holder).name} has not brought it back yet. Offer another item if it is not here in time.`
          : `Until ${day(loan.dueOn)}. The days are blocked for everyone else.${
              loan.status === 'ready' ? ' It is packed and ready.' : ''
            }`,
      };
    }
  }
}

export type LoanStep = 'swap' | 'message' | 'extend' | 'return' | 'sign' | 'handover';

/**
 * What the buttons of the panel open. The page renders it, not the panel: the panel moves into a sheet
 * when the window gets narrow or a phone is turned, and a signing link on the screen must survive that.
 */
export function LoanDialogs({
  loan,
  open,
  onClose: close,
}: {
  loan: Loan;
  open: LoanStep;
  onClose: () => void;
}) {
  const { data } = useDesk();
  const who = partyOf(data, loan);
  return (
    <>
      {open === 'message' && (
        <MessageDialog
          open
          name={who.person}
          message={loanMessage(data, loan)}
          reminder={loan.status === 'out'}
          about={
            loan.memberId
              ? { memberId: loan.memberId }
              : loan.contactId
                ? { contactId: loan.contactId }
                : null
          }
          onClose={close}
        />
      )}
      {open === 'swap' && <SwapDialog loan={loan} onClose={close} />}
      <ExtendDialog loan={open === 'extend' ? loan : null} onClose={close} />
      <ReturnDialog loan={open === 'return' ? loan : null} onClose={close} />
      <GuestLinkDialog loan={open === 'sign' ? loan : null} kind="out" onClose={close} />
      {open === 'handover' && (
        <HandoverDialog
          item={itemOf(data, loan.assetId) ?? null}
          person={who.person}
          direction="out"
          done={loan.status === 'out'}
          onClose={close}
        />
      )}
    </>
  );
}

/** One loan: where it stands, what can be done, and the message that fits. */
export function LoanPanel({
  loan,
  onOpen: setOpen,
  sheet = false,
}: {
  loan: Loan;
  onOpen: (step: LoanStep) => void;
  sheet?: boolean;
}) {
  const { data } = useDesk();
  const item = itemOf(data, loan.assetId);
  const who = partyOf(data, loan);
  const first = firstName(who.person);
  const late = isLate(loan, data.today);
  const { head, body } = words(data, loan);
  const message = loanMessage(data, loan);
  const booked = loan.status === 'approved' || loan.status === 'ready';
  const moving = booked || loan.status === 'out';

  const tone = late
    ? 'bg-orange text-on-orange on-orange'
    : loan.status === 'out'
      ? 'bg-blue text-white'
      : booked
        ? 'bg-night text-white'
        : loan.status === 'back'
          ? 'bg-green-100 text-green-ink'
          : 'bg-blue-100 text-ink';
  const pale = loan.status === 'asked' || loan.status === 'back';
  const strong = late || pale ? 'dark' : 'white';
  const weak = late || pale ? 'outline' : loan.status === 'out' ? 'deep' : 'quiet';

  const reminder = data.entries.find(
    (e) =>
      e.kind === 'message' &&
      e.title.startsWith('Reminder prepared') &&
      e.happenedAt >= loan.createdAt &&
      (loan.memberId
        ? e.memberId === loan.memberId
        : e.contactId === loan.contactId ||
          (who.company !== null && e.companyId === who.company.id)),
  );
  const signature = data.signatures.find((s) => s.loanId === loan.id && s.kind === 'out');

  return (
    <section
      aria-label="Chosen loan"
      aria-live={sheet ? undefined : 'polite'}
      className={cx(
        'grid gap-x-12 gap-y-6 rounded-panel p-[22px] sm:p-[34px] xl:grid-cols-2',
        tone,
      )}
    >
      <div className="flex min-w-0 flex-col gap-3.5">
        <div className="flex items-center gap-3.5">
          <Avatar name={who.name} size={56} face="#FFFFFF" />
          <span className="min-w-0 text-[17px] leading-snug break-words">
            <strong className="font-semibold">{who.name}</strong>
            {who.company && `, ${who.person}`}
            <br />
            {[item?.name ?? 'Item no longer listed', item?.tag].filter(Boolean).join(', ')}
          </span>
        </div>
        <h2 className="text-[27px] leading-[1.1] font-bold tracking-[-0.025em] text-balance break-words sm:text-[32px]">
          {head}
        </h2>
        <p className="max-w-[520px] text-[17px] text-pretty break-words">{body}</p>
        {signature && loan.status === 'out' && (
          <p className="flex items-center gap-2 text-[15px]">
            <Glyph name="check" className="size-5" weight={2.2} />
            {signature.signedName} signed for it
          </p>
        )}
        <div className="mt-1 flex flex-wrap gap-2.5">
          {loan.status === 'out' && (
            <Button look={strong} onClick={() => setOpen('return')}>
              Record return
            </Button>
          )}
          {booked && item?.status !== 'available' && (
            <Button look={strong} onClick={() => setOpen('swap')}>
              Offer another item
            </Button>
          )}
          {booked &&
            item?.status === 'available' &&
            (loan.contactId ? (
              <Button look={strong} onClick={() => setOpen('sign')}>
                Signing link
              </Button>
            ) : (
              <Button look={strong} onClick={() => setOpen('handover')}>
                Hand over
              </Button>
            ))}
          {loan.status === 'asked' && (
            <ButtonLink to={`/requests?request=${loan.id}`} look={strong}>
              Check and decide
            </ButtonLink>
          )}
          {moving && (
            <Button look={weak} onClick={() => setOpen('extend')}>
              Extend
            </Button>
          )}
        </div>
      </div>
      <div className="flex min-w-0 flex-col gap-3 rounded-[22px] bg-white px-5 py-5 text-ink sm:px-6">
        <strong className="font-semibold text-ink-soft">Message to {first}</strong>
        <p className="line-clamp-[12] text-[17px] leading-normal break-words whitespace-pre-line">
          {message.body}
        </p>
        {reminder && (
          <p className="text-[15px] text-success-700">
            Reminder prepared{' '}
            {shortDay(localTime(reminder.happenedAt, data.timeZone).day, data.today)}
          </p>
        )}
        <div className="mt-auto flex flex-wrap gap-2.5 pt-1.5">
          <Button look="blue" onClick={() => setOpen('message')}>
            {loan.status === 'out' ? 'Prepare reminder' : 'Prepare message'}
          </Button>
          <Link
            to={who.href}
            className="inline-flex min-h-12 items-center rounded-control bg-mist px-5 py-2 font-semibold text-ink hover:bg-[#d9dfee]"
          >
            Open {who.company ? who.company.name : first}
          </Link>
        </div>
      </div>
    </section>
  );
}
