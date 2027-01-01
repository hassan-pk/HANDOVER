import { useState } from 'react';
import { Link } from 'react-router';
import { useDesk } from '../../../desk/deskContext';
import { HandoverDialog } from '../../../desk/loans';
import { firstName } from '../../../desk/people';
import { shortDay } from '../../../desk/schedule';
import { holdings, leaverItems, type LeaverItem } from '../../../desk/scheduleJourney';
import { localTime } from '../../../desk/scheduleMessages';
import type { Item, Journey } from '../../../desk/types';
import { Avatar, Button, Dialog, ItemArt, Panel, cx } from '../../../desk/ui';
import { MeetingCard } from './MeetingCard';
import { TakeBackPanel } from './TakeBackPanel';
import { useSeen } from './useSeen';

/** Everything a leaver still has, moving across to the office one by one. */
export function Leaver({ journey }: { journey: Journey }) {
  const { data, api, run } = useDesk();
  const held = holdings(data.items, journey.memberId);
  const seen = useSeen(
    journey.id,
    held.map((item) => item.id),
  );
  const items = leaverItems(data, journey, seen);
  const [taking, setTaking] = useState<string | null>(null);
  const [checking, setChecking] = useState<Item | null>(null);
  const [finishing, setFinishing] = useState(false);
  const [busy, setBusy] = useState(false);
  const first = firstName(journey.personName);
  const takingItem = held.find((item) => item.id === taking);
  const done = journey.doneAt !== null;

  async function finish() {
    setBusy(true);
    const result = await run(() => api.finishJourney(journey.id), {
      done: `${journey.personName} is done`,
    });
    setBusy(false);
    if (result.ok) setFinishing(false);
  }

  return (
    <div className="grid items-stretch gap-5 min-[1180px]:grid-cols-[minmax(0,1.75fr)_minmax(340px,1fr)]">
      <Panel
        bare
        tone="blue"
        aria-label={`Items to get back from ${journey.personName}`}
        className="flex flex-col gap-2 p-5 sm:p-8"
      >
        <div className="flex items-center justify-between gap-3 pb-3 text-[17px] leading-tight font-bold sm:text-[19px]">
          <span className="flex min-w-0 items-center gap-3">
            <Avatar name={journey.personName} size={60} className="max-sm:size-12!" />
            <span id="returns" tabIndex={-1} className="min-w-0 break-words outline-none">
              With {first}
            </span>
          </span>
          <span className="flex min-w-0 items-center gap-3 text-right">
            <span>Back with you</span>
            <Avatar name={data.me.name} me size={60} className="max-sm:size-12!" />
          </span>
        </div>
        {items.length > 0 ? (
          <ul className="list-none">
            {items.map((entry) => (
              <ReturnRow
                key={entry.item.id}
                entry={entry}
                name={first}
                active={taking === entry.item.id}
                onCheckIn={() => setChecking(entry.item)}
                onTakeBack={() => {
                  setTaking(entry.item.id);
                  // The form is in the other column, or below on a small screen.
                  requestAnimationFrame(() => document.getElementById('take-back')?.focus());
                }}
              />
            ))}
          </ul>
        ) : (
          <p className="border-t border-blue-line py-8 text-center text-[17px]">
            {journey.memberId
              ? `${first} has nothing on the record.`
              : `${first} is not linked to anyone on your team, so there is no list of items. Choose the person under “Change”.`}
          </p>
        )}
        {held.length === 0 && !done && (
          <div className="mt-auto flex flex-wrap items-center justify-between gap-3 border-t border-blue-line pt-5">
            <span className="min-w-0 flex-1 basis-52">
              {items.length > 0 ? 'Everything is back or accounted for.' : 'Nothing to return.'}
            </span>
            <Button look="white" onClick={() => setFinishing(true)}>
              Finish
            </Button>
          </div>
        )}
        {done && (
          <p className="mt-auto border-t border-blue-line pt-5 font-semibold">
            Finished on {shortDay(localTime(journey.doneAt ?? '', data.timeZone).day, data.today)}.
          </p>
        )}
      </Panel>

      <div className="flex min-w-0 flex-col gap-5">
        {!takingItem && !done && held.length > 0 && (
          <MeetingCard key={journey.meetingAt} journey={journey} items={held} />
        )}
        {takingItem ? (
          <TakeBackPanel
            key={takingItem.id}
            item={takingItem}
            holderName={journey.personName}
            onClose={() => {
              setTaking(null);
              requestAnimationFrame(() => document.getElementById('returns')?.focus());
            }}
          />
        ) : (
          <Panel tone="peach" className="flex-1 gap-3.5!" title="If something doesn’t come back">
            <p>
              You are never stuck. A manager can take an item back without {first}. You give a
              reason, and the record says plainly that they did not sign.
            </p>
            <div className="mt-auto rounded-2xl bg-white p-4 text-[15px]">
              <strong>Example record</strong>
              <br />
              {data.me.name} took back an office key. They left without returning it.{' '}
              {journey.personName} did not sign.
            </div>
          </Panel>
        )}
      </div>

      <HandoverDialog
        item={checking}
        person={journey.personName}
        direction="back"
        done={checking !== null && !held.some((item) => item.id === checking.id)}
        onClose={() => setChecking(null)}
      />
      <Dialog
        open={finishing}
        onClose={() => setFinishing(false)}
        locked={busy}
        title={`Finish with ${first}?`}
        footer={
          <>
            <Button busy={busy} onClick={() => void finish()}>
              Finish
            </Button>
            <Button look="quiet" disabled={busy} onClick={() => setFinishing(false)}>
              Not yet
            </Button>
          </>
        }
      >
        <p>
          The list closes and stays in the record. Access to the app is separate: remove {first} on
          the{' '}
          <Link to="/team" className="font-semibold text-blue underline underline-offset-4">
            Team page
          </Link>{' '}
          on the last day.
        </p>
      </Dialog>
    </div>
  );
}

function ReturnRow({
  entry,
  name,
  active,
  onCheckIn,
  onTakeBack,
}: {
  entry: LeaverItem;
  name: string;
  active: boolean;
  onCheckIn: () => void;
  onTakeBack: () => void;
}) {
  const { data } = useDesk();
  const { item, state } = entry;
  const back = state !== 'held';
  const note =
    entry.state === 'taken'
      ? entry.takeBack.reason === 'lost'
        ? `Marked as lost without ${name}’s signature.`
        : `Taken back without ${name}’s signature.`
      : state === 'returned'
        ? 'Returned. Both signed in the app.'
        : [item.tag, item.condition === 'new' ? 'like new' : item.condition]
            .filter(Boolean)
            .join(', ') + ' when last checked';
  return (
    <li
      className={cx(
        'flex flex-col gap-3 border-t border-blue-line pt-4 pb-3.5',
        active && '-mx-3 rounded-[20px] bg-blue-deep px-3',
      )}
    >
      <div className="relative mx-0.5 h-14">
        <span
          aria-hidden="true"
          className={cx(
            'absolute inset-x-5 top-[26px] h-1 rounded-sm',
            back ? 'bg-white' : 'bg-blue-line',
          )}
        />
        <strong
          className={cx(
            'absolute top-0 flex h-14 max-w-full items-center gap-3 rounded-[18px] pr-[18px] pl-3 text-[17px] text-ink',
            'shadow-[0_8px_18px_-8px_rgba(6,12,40,.6)] transition-[left,translate] duration-[450ms] ease-[cubic-bezier(.3,1.1,.4,1)]',
            entry.state === 'held'
              ? 'left-0 bg-white'
              : entry.state === 'returned'
                ? 'left-full -translate-x-full bg-green-100'
                : 'left-full -translate-x-full bg-orange-100',
          )}
        >
          <ItemArt category={item.category} name={item.name} className="h-8 w-9" />
          <span className="truncate">{item.name}</span>
        </strong>
      </div>
      <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2">
        <span>
          {note}
          {entry.state === 'taken' && entry.takeBack.note && (
            <span className="block text-[15px]">
              {shortDay(localTime(entry.takeBack.createdAt, data.timeZone).day, data.today)}:{' '}
              {entry.takeBack.note}
            </span>
          )}
        </span>
        {!back && (
          <span className="flex flex-wrap gap-2">
            <Button
              look="deep"
              size="sm"
              aria-pressed={active}
              aria-label={`${item.name} can’t be returned`}
              onClick={onTakeBack}
            >
              Can’t be returned
            </Button>
            <Button look="white" size="sm" aria-label={`Check in ${item.name}`} onClick={onCheckIn}>
              Check it in
            </Button>
          </span>
        )}
      </div>
    </li>
  );
}
