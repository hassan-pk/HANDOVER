import { useState } from 'react';
import { useDesk } from '../../../desk/deskContext';
import { blockedText, itemOf } from '../../../desk/loans';
import { firstName, initials, partyOf } from '../../../desk/people';
import {
  availability,
  blockedUntil,
  decisionDays,
  isBlocking,
  longDay,
  overlaps,
  rangeText,
  similarFreeItems,
  weekday,
  type DayColumn,
} from '../../../desk/schedule';
import type { DeskData, Item, Loan } from '../../../desk/types';
import { Avatar, Button, cx } from '../../../desk/ui';

/** The request that is being decided: who wants what, whether it is free, and what to answer. */
export function DecisionPanel({
  loan,
  busy,
  onApprove,
  onDecline,
}: {
  loan: Loan;
  busy: boolean;
  /** With another item when the one they asked for is taken. */
  onApprove: (item: Item) => void;
  onDecline: () => void;
}) {
  const { data } = useDesk();
  const { today } = data;
  const item = itemOf(data, loan.assetId);
  const who = partyOf(data, loan);
  const name = firstName(who.person);
  const [picked, setPicked] = useState<string | null>(null);

  const state = item
    ? availability(item, data.loans, loan.startsOn, loan.dueOn, today, loan.id)
    : null;
  const over = loan.dueOn < today;
  const others =
    item && state && !state.free && !over
      ? similarFreeItems(data, item.id, loan.startsOn, loan.dueOn)
      : [];
  const offer = others.find((o) => o.id === picked) ?? others[0];
  const free = state?.free === true && !over;
  const rivals = data.loans.filter(
    (other) =>
      other.status === 'asked' &&
      other.id !== loan.id &&
      other.assetId === loan.assetId &&
      overlaps(other.startsOn, other.dueOn, loan.startsOn, loan.dueOn),
  );
  const itemName = item?.name ?? 'item';
  const weekLater = loan.startsOn > decisionEnd(today);
  const days =
    loan.startsOn === loan.dueOn
      ? `on ${weekLater ? longDay(loan.startsOn, today) : weekday(loan.startsOn)}`
      : weekLater
        ? `from ${rangeText(loan.startsOn, loan.dueOn)}`
        : `from ${weekday(loan.startsOn)} to ${weekday(loan.dueOn)}`;

  const head = over
    ? `${name} wanted the ${itemName}, but those days are over`
    : free
      ? `Lend ${name} the ${itemName} ${days}?`
      : offer
        ? `The ${itemName} is taken. Offer ${name} the ${offer.name}?`
        : `The ${itemName} is taken, and nothing like it is free`;

  return (
    <section
      aria-labelledby="decide"
      className="grid gap-x-12 gap-y-7 rounded-panel bg-blue p-4 pt-5 text-white sm:p-[34px] xl:grid-cols-2 xl:items-center"
    >
      <div className="flex min-w-0 flex-col gap-4">
        <div className="flex items-center gap-3.5">
          <Avatar name={who.name} size={56} me={who.me} />
          <span className="min-w-0 text-[17px] leading-snug break-words">
            {who.company ? `${who.person}, ${who.name}` : who.name}
            {loan.purpose && <span className="block">{loan.purpose}</span>}
          </span>
        </div>
        <h2
          id="decide"
          tabIndex={-1}
          className="text-[28px] leading-[1.1] font-bold tracking-[-0.025em] text-balance break-words outline-none sm:text-[34px]"
        >
          {head}
        </h2>
        {offer && others.length > 1 && (
          <label className="flex flex-wrap items-center gap-2.5">
            <span>Or offer</span>
            <select
              value={offer.id}
              onChange={(e) => setPicked(e.target.value)}
              className="h-12 max-w-full min-w-0 rounded-[14px] bg-white px-3.5 font-semibold text-ink"
            >
              {others.map((o) => (
                <option key={o.id} value={o.id}>
                  {o.name}
                  {o.tag ? `, ${o.tag}` : ''}
                </option>
              ))}
            </select>
          </label>
        )}
        <div className="flex flex-wrap gap-2.5">
          {(free || offer) && (
            <Button
              look="white"
              size="md"
              busy={busy}
              onClick={() => {
                const chosen = free ? item : offer;
                if (chosen) onApprove(chosen);
              }}
            >
              {free ? 'Approve' : `Approve with the ${offer?.name ?? ''}`}
            </Button>
          )}
          <Button look="deep" disabled={busy} onClick={onDecline}>
            Say no
          </Button>
        </div>
      </div>
      <div className="flex min-w-0 flex-col gap-3.5 rounded-[22px] bg-white px-3 py-5 text-ink sm:px-6">
        <strong
          className={cx('text-[19px] leading-[1.3]', free ? 'text-success-700' : 'text-orange-ink')}
        >
          {free
            ? 'Free on those days'
            : over
              ? 'These days are over'
              : item && state && !state.free
                ? blockedText(data, item, state)
                : 'This item is not in your list any more'}
        </strong>
        {item && <WeekStrip data={data} loan={loan} item={item} name={name} />}
        <p className="text-ink-soft">
          {offer && !free
            ? `The ${offer.name}${offer.tag ? `, ${offer.tag},` : ''} is ${
                offer.status === 'available' ? 'in stock and ' : ''
              }free on those days.`
            : item
              ? [
                  [item.name, item.tag].filter(Boolean).join(', '),
                  item.status === 'available'
                    ? `In stock${item.locationName ? `, ${item.locationName}` : ''}, condition ${item.condition}`
                    : null,
                ]
                  .filter(Boolean)
                  .join('. ') + '.'
              : ''}
          {rivals.map((other) => (
            <span key={other.id} className="mt-1 block font-semibold text-ink">
              {partyOf(data, other).name} asks for it too, {rangeText(other.startsOn, other.dueOn)}.
            </span>
          ))}
        </p>
      </div>
    </section>
  );
}

/** Weekday names alone are clear for about a week. */
const decisionEnd = (today: string) => decisionDays(today, today, today).at(-1)?.day ?? today;

function WeekStrip({
  data,
  loan,
  item,
  name,
}: {
  data: DeskData;
  loan: Loan;
  item: Item;
  name: string;
}) {
  const days = decisionDays(loan.startsOn, loan.dueOn, data.today);
  const taken = data.loans.filter(
    (l) => l.assetId === item.id && l.id !== loan.id && isBlocking(l),
  );
  const last = days.at(-1)?.day ?? loan.dueOn;

  const tile = (d: DayColumn) => {
    const wanted = d.day >= loan.startsOn && d.day <= loan.dueOn;
    const by = taken.find((l) => d.day >= l.startsOn && d.day <= blockedUntil(l, data.today));
    const who = by ? firstName(partyOf(data, by).person) : null;
    const text = wanted && who ? 'Clash' : wanted ? name : (who ?? 'free');
    return (
      <li
        key={d.day}
        className={cx(
          'flex min-h-[76px] min-w-0 flex-col items-center gap-[5px] rounded-[13px] py-[9px] text-center text-sm max-sm:text-[13px] sm:px-0.5 leading-[1.2]',
          wanted && who
            ? 'bg-orange text-on-orange inset-ring-3 inset-ring-orange-ink'
            : wanted
              ? 'bg-blue-100 inset-ring-3 inset-ring-blue'
              : who
                ? 'bg-night text-white'
                : 'bg-canvas',
        )}
      >
        <span>{d.label}</span>
        <strong className="text-lg">{d.number}</strong>
        <span
          className="w-full truncate text-[13px] font-semibold max-sm:hidden"
          title={text}
          aria-hidden="true"
        >
          {text}
        </span>
        <span aria-hidden="true" className="text-xs font-semibold sm:hidden">
          {text.length > 6 ? initials(text) : text}
        </span>
        <span className="sr-only">
          {wanted && who
            ? `${name} wants it, ${who} has it`
            : wanted
              ? `${name} wants it`
              : who
                ? `${who} has it`
                : 'free'}
        </span>
      </li>
    );
  };
  return (
    <>
      <ul aria-label="The days" className="grid list-none grid-cols-7 gap-1 sm:gap-[5px]">
        {days.map(tile)}
      </ul>
      {last < loan.dueOn && (
        <p className="text-[15px] text-ink-soft">And on until {longDay(loan.dueOn, data.today)}.</p>
      )}
    </>
  );
}
