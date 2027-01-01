import { useState } from 'react';
import { addDays, isValidDate } from '../../lib/dates';
import { useDesk } from '../deskContext';
import { firstName, partyOf } from '../people';
import { availability, rangeText, similarFreeItems } from '../schedule';
import { Button, Dialog, Glyph, TextField } from '../ui';
import { PickList } from './PickList';
import { blockedText, itemOf } from './loanText';
import { borrowerFrom, borrowerKey, borrowerOptions, itemOptions } from './options';

export interface LoanStart {
  assetId?: string;
  memberId?: string | null;
  contactId?: string | null;
  startsOn?: string;
  dueOn?: string;
}

/**
 * A new request or a booking. A request may ask for days that are taken, because someone decides
 * on it later. A booking may not, and offers what is free instead.
 */
export function LoanForm({
  open,
  book,
  start = {},
  onClose,
  onDone,
}: {
  open: boolean;
  book: boolean;
  start?: LoanStart;
  onClose: () => void;
  /** Called instead of `onClose` once it is saved: two changes of the address would undo each other. */
  onDone?: (loanId: string) => void;
}) {
  return open ? <OpenForm book={book} start={start} onClose={onClose} onDone={onDone} /> : null;
}

function OpenForm({
  book: bookFirst,
  start,
  onClose,
  onDone,
}: {
  book: boolean;
  start: LoanStart;
  onClose: () => void;
  onDone: ((loanId: string) => void) | undefined;
}) {
  const { data, api, organizationId, canManage, run } = useDesk();
  const { today } = data;
  const [assetId, setAssetId] = useState(start.assetId ?? null);
  const [who, setWho] = useState(canManage ? borrowerKey(start) : `member:${data.me.memberId}`);
  const [startsOn, setStartsOn] = useState(start.startsOn ?? today);
  const [dueOn, setDueOn] = useState(start.dueOn ?? addDays(start.startsOn ?? today, 2));
  const [purpose, setPurpose] = useState('');
  const [book, setBook] = useState(bookFirst);
  const [tried, setTried] = useState(false);
  const [busy, setBusy] = useState(false);
  const [refused, setRefused] = useState<string>();

  const item = assetId ? itemOf(data, assetId) : undefined;
  const daysOk = isValidDate(startsOn) && isValidDate(dueOn) && startsOn <= dueOn && dueOn >= today;
  const state = item && daysOk ? availability(item, data.loans, startsOn, dueOn, today) : null;
  const others =
    item && state && !state.free
      ? similarFreeItems(data, item.id, startsOn, dueOn).slice(0, 2)
      : [];
  const blocked = book && state?.free === false;
  const person = who ? partyOf(data, borrowerFrom(who)) : null;

  const errors = {
    item: item ? undefined : 'Choose an item.',
    who: who ? undefined : 'Choose who gets it.',
    startsOn: isValidDate(startsOn) ? undefined : 'Choose a day.',
    dueOn: !isValidDate(dueOn)
      ? 'Choose a day.'
      : dueOn < startsOn
        ? 'This is before the first day.'
        : dueOn < today
          ? 'This day is over.'
          : undefined,
  };
  const show = (error: string | undefined) => (tried ? error : undefined);

  async function save() {
    setTried(true);
    if (!item || !who || !person || errors.startsOn || errors.dueOn || blocked) return;
    setBusy(true);
    setRefused(undefined);
    const result = await run(
      () =>
        api.askForLoan(organizationId, {
          ...borrowerFrom(who),
          assetId: item.id,
          startsOn,
          dueOn,
          ...(purpose.trim() ? { purpose: purpose.trim() } : {}),
          book,
        }),
      {
        quiet: true,
        done: book
          ? `${item.name} is booked for ${person.name}, ${rangeText(startsOn, dueOn)}`
          : canManage
            ? 'The request is on the board'
            : 'Asked. Your manager decides',
      },
    );
    setBusy(false);
    if (result.ok) {
      if (onDone) onDone(result.value);
      else onClose();
    } else {
      setRefused([result.error.title, result.error.description].filter(Boolean).join(' '));
    }
  }

  return (
    <Dialog
      open
      side="right"
      onClose={onClose}
      onSubmit={() => void save()}
      locked={busy}
      title={bookFirst ? 'Book an item' : canManage ? 'New request' : 'Ask for an item'}
      footer={
        <>
          <Button type="submit" busy={busy} disabled={blocked}>
            {book ? 'Book it' : canManage ? 'Add the request' : 'Ask for it'}
          </Button>
          <Button look="quiet" onClick={onClose} disabled={busy}>
            Cancel
          </Button>
        </>
      }
    >
      <PickList
        label="Item"
        placeholder="Name, number or kind"
        options={itemOptions(
          data,
          data.items
            .filter((i) => i.status !== 'retired' && i.status !== 'lost')
            // What is on the shelf first: that is what people ask for.
            .sort(
              (a, b) =>
                Number(b.status === 'available') - Number(a.status === 'available') ||
                a.name.localeCompare(b.name),
            ),
        )}
        value={assetId}
        onChange={setAssetId}
        error={show(errors.item)}
        empty="There are no items yet. Add them under Items first."
      />
      {canManage && (
        <PickList
          label="Who gets it"
          placeholder="Name or company"
          options={borrowerOptions(data)}
          value={who}
          onChange={setWho}
          error={show(errors.who)}
          empty="There is nobody to choose. Add them under People and companies first."
        />
      )}
      <div className="grid grid-cols-1 gap-4 min-[420px]:grid-cols-2">
        <TextField
          label="From"
          type="date"
          value={startsOn}
          error={show(errors.startsOn)}
          onChange={(day) => {
            // Keep the length of the loan when it moves past its own end.
            if (isValidDate(day) && day > dueOn) setDueOn(addDays(day, 2));
            setStartsOn(day);
          }}
        />
        <TextField
          label="Back by"
          type="date"
          min={startsOn > today ? startsOn : today}
          value={dueOn}
          error={show(errors.dueOn)}
          onChange={setDueOn}
        />
      </div>
      <div aria-live="polite" className="empty:hidden">
        {item && state && (
          <div
            className={
              state.free
                ? 'rounded-[18px] bg-green-100 px-4 py-3.5 text-green-ink'
                : 'rounded-[18px] bg-orange-50 px-4 py-3.5'
            }
          >
            <p className="flex items-start gap-2.5 font-semibold">
              <Glyph name={state.free ? 'check' : 'alert'} weight={2.2} />
              {state.free ? 'Free on these days' : `${blockedText(data, item, state)}.`}
            </p>
            {others.length > 0 && (
              <div className="mt-2.5 flex flex-wrap gap-2">
                {others.map((other) => (
                  <Button key={other.id} look="dark" size="sm" onClick={() => setAssetId(other.id)}>
                    Take {other.name}
                    {other.tag ? `, ${other.tag}` : ''}
                  </Button>
                ))}
              </div>
            )}
            {!state.free && others.length === 0 && (
              <p className="mt-1 pl-8 text-[15px]">
                {book
                  ? 'Nothing of this kind is free then. Choose other days.'
                  : 'You can ask anyway. Whoever decides sees this too.'}
              </p>
            )}
          </div>
        )}
      </div>
      <TextField
        label="What for"
        optional
        placeholder="Survey, Main Street 12"
        maxLength={200}
        value={purpose}
        onChange={setPurpose}
      />
      {canManage && !bookFirst && (
        <label className="flex min-h-12 cursor-pointer items-center gap-3 font-semibold">
          <input
            type="checkbox"
            checked={book}
            onChange={(e) => setBook(e.target.checked)}
            className="size-5 accent-blue"
          />
          Approve it right away
        </label>
      )}
      {person && !person.email && canManage && (
        <p className="text-[15px] text-ink-muted">
          No email address is saved for {firstName(person.person)}.
        </p>
      )}
      {refused && (
        <p role="alert" className="font-semibold text-error-700">
          {refused}
        </p>
      )}
    </Dialog>
  );
}
