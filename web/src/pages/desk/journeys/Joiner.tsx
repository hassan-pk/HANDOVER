import { useState } from 'react';
import { Link } from 'react-router';
import { useDesk } from '../../../desk/deskContext';
import { HandoverDialog, PickList, itemOf, itemOptions } from '../../../desk/loans';
import { firstName, possessive } from '../../../desk/people';
import { longDay, shortDay } from '../../../desk/schedule';
import { kitCandidates, kitState, kitSummary } from '../../../desk/scheduleJourney';
import { localTime } from '../../../desk/scheduleMessages';
import type { Item, Journey, KitItem } from '../../../desk/types';
import { Button, Dialog, Glyph, ItemArt, TextField, cx } from '../../../desk/ui';
import { itemKind } from '../../../desk/ui/itemKind';

/** Items on the shelf that fit a label such as "Phone", best first. */
function fitting(items: readonly Item[], label: string): Item[] {
  const kind = itemKind(label);
  const word = label.trim().toLowerCase();
  return items.filter(
    (item) =>
      item.category.toLowerCase() === word ||
      (kind !== 'box' && itemKind(item.category, item.name) === kind),
  );
}

/** "a phone", "an access card", and "keys" as it is. */
const withArticle = (label: string) => {
  const word = label.trim().toLowerCase();
  if (word.endsWith('s')) return word;
  return `${/^[aeiou]/.test(word) ? 'an' : 'a'} ${word}`;
};

const STATE_TEXT = {
  choose: 'Choose one',
  ready: 'Ready',
  given: 'Handed over',
  taken: 'With someone else',
  unusable: 'Not in stock',
} as const;

/** A starter kit in its tray, and what is still missing from it. */
export function Joiner({ journey }: { journey: Journey }) {
  const { data, api, run } = useDesk();
  const first = firstName(journey.personName);
  const kit = kitSummary(journey, data.items);
  const done = journey.doneAt !== null;
  const open = journey.kit.find((k) => {
    const state = kitState(k, data.items, journey.memberId);
    return state !== 'ready' && state !== 'given';
  });
  const [editing, setEditing] = useState<KitItem | 'new' | null>(null);
  const [handing, setHanding] = useState<Item | null>(null);
  const [finishing, setFinishing] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const choices = open ? fitting(kitCandidates(data), open.label).slice(0, 3) : [];
  const allGiven = kit.total > 0 && kit.given === kit.total;

  const [missing] = kit.missing;
  const head = done
    ? `${first} has started`
    : kit.total === 0
      ? `What does ${first} need?`
      : allGiven
        ? `${first} has everything`
        : kit.complete
          ? `${possessive(first)} kit is ready`
          : kit.missing.length === 1 && missing
            ? `${possessive(first)} kit needs ${withArticle(missing)}`
            : `${possessive(first)} kit needs ${kit.missing.length} things`;

  async function choose(kitItem: KitItem, item: Item) {
    setBusy(item.id);
    await run(
      () => api.saveKitItem(journey.id, { id: kitItem.id, label: kitItem.label, assetId: item.id }),
      {
        done: `${item.name} is in the kit`,
        undo: () =>
          api.saveKitItem(journey.id, {
            id: kitItem.id,
            label: kitItem.label,
            assetId: kitItem.assetId,
          }),
      },
    );
    setBusy(null);
  }

  async function finish() {
    setBusy('finish');
    const result = await run(() => api.finishJourney(journey.id), {
      done: `${journey.personName} is done`,
    });
    setBusy(null);
    if (result.ok) setFinishing(false);
  }

  return (
    <section
      aria-labelledby={`kit-${journey.id}`}
      className="flex flex-wrap items-center gap-x-12 gap-y-7 rounded-panel bg-yellow-100 p-[22px] sm:p-9"
    >
      <div className="flex min-w-0 flex-[1_1_300px] flex-col items-start gap-3">
        <h2
          id={`kit-${journey.id}`}
          className="text-[27px] leading-[1.1] font-extrabold tracking-[-0.02em] text-balance break-words sm:text-[30px]"
        >
          {head}
        </h2>
        <p className="max-w-[400px]">
          {done
            ? `Finished on ${shortDay(localTime(journey.doneAt ?? '', data.timeZone).day, data.today)}.`
            : `${journey.personName} starts on ${longDay(journey.onDate, data.today)}${
                journey.place ? `, ${journey.place}` : ''
              }. ${first} accepts each item in the app on the first morning.`}
        </p>
        {!done && open && (
          <div className="flex w-full max-w-[400px] flex-col gap-2">
            {choices.map((item) => (
              <button
                key={item.id}
                type="button"
                disabled={busy !== null}
                onClick={() => void choose(open, item)}
                className="flex min-h-[58px] items-center justify-between gap-3 rounded-2xl bg-white px-[18px] py-2 text-left leading-snug hover:bg-night hover:text-white disabled:opacity-60"
              >
                <span className="min-w-0">
                  <strong className="block break-words">{item.name}</strong>
                  <span className="text-[15px]">
                    {[item.tag, item.condition, item.locationName].filter(Boolean).join(', ')}
                  </span>
                </span>
                <span className="font-semibold">{busy === item.id ? 'Adding' : 'Add'}</span>
              </button>
            ))}
            {choices.length === 0 && (
              <p className="rounded-2xl bg-white/70 px-4 py-3">
                No {open.label.toLowerCase()} is free in stock.
              </p>
            )}
            <Button
              look="outline"
              size="sm"
              className="self-start"
              onClick={() => setEditing(open)}
            >
              Choose another item
            </Button>
          </div>
        )}
        {!done && !journey.memberId && kit.total > 0 && (
          <p className="max-w-[400px] rounded-2xl bg-white/70 px-4 py-3 text-[15px]">
            {first} is not in your team yet.{' '}
            <Link to="/team" className="font-semibold text-blue-deep underline underline-offset-4">
              Invite them
            </Link>{' '}
            and then link the person under “Change”.
          </p>
        )}
        {!done && kit.complete && (
          <Button look={allGiven ? 'dark' : 'outline'} onClick={() => setFinishing(true)}>
            Finish
          </Button>
        )}
      </div>

      <div className="grid min-w-0 flex-[2_1_300px] grid-cols-2 gap-3 rounded-[26px] bg-yellow p-4 sm:flex-[2_1_460px] sm:gap-3.5 sm:p-[22px] min-[560px]:grid-cols-3">
        {journey.kit.map((kitItem) => {
          const item = kitItem.assetId ? itemOf(data, kitItem.assetId) : undefined;
          const state = kitState(kitItem, data.items, journey.memberId);
          const empty = state === 'choose';
          return (
            <div
              key={kitItem.id}
              className={cx(
                'relative flex min-h-[200px] min-w-0 flex-col items-center gap-2.5 rounded-[18px] px-2 pt-5 pb-2 text-center',
                empty ? 'outline-3 -outline-offset-3 outline-ink outline-dashed' : 'bg-yellow-deep',
              )}
            >
              {!done && state === 'ready' && journey.memberId && (
                <button
                  type="button"
                  aria-label={`Change ${kitItem.label}`}
                  title={`Change ${kitItem.label}`}
                  onClick={() => setEditing(kitItem)}
                  className="absolute top-1.5 right-1.5 grid size-11 place-items-center rounded-xl hover:bg-white/50"
                >
                  <Glyph name="edit" className="size-5" />
                </button>
              )}
              <ItemArt
                category={item?.category ?? kitItem.label}
                name={item?.name ?? kitItem.label}
                className={cx('h-[76px] w-full max-sm:w-3/5', empty && 'opacity-25')}
              />
              <strong className="mt-auto w-full text-[15px] leading-snug break-words">
                {item?.name ?? kitItem.label}
                <br />
                {item?.tag ?? STATE_TEXT[state]}
              </strong>
              {!empty && (
                <span
                  className={cx(
                    'inline-flex items-center gap-1 rounded-lg px-2 py-0.5 text-[13px] font-semibold',
                    state === 'given' || state === 'ready'
                      ? 'bg-yellow-100'
                      : 'bg-orange-50 text-orange-ink',
                  )}
                >
                  {state === 'given' && <Glyph name="check" className="size-3.5" weight={2.6} />}
                  {STATE_TEXT[state]}
                </span>
              )}
              {!done && state !== 'given' && (
                <span className="flex w-full gap-1.5">
                  {state === 'ready' && journey.memberId && item && (
                    <button
                      type="button"
                      aria-label={`Hand over ${item.name}`}
                      onClick={() => setHanding(item)}
                      className="min-h-11 flex-1 rounded-xl bg-night px-1.5 text-sm font-semibold text-white hover:bg-night-soft"
                    >
                      Hand over
                    </button>
                  )}
                  {!(state === 'ready' && journey.memberId) && (
                    <button
                      type="button"
                      aria-label={`${empty ? 'Choose' : 'Change'} ${kitItem.label}`}
                      onClick={() => setEditing(kitItem)}
                      className="min-h-11 flex-1 rounded-xl bg-white/60 px-1.5 text-sm font-semibold hover:bg-white"
                    >
                      {empty ? 'Choose' : 'Change'}
                    </button>
                  )}
                </span>
              )}
            </div>
          );
        })}
        {!done && (
          <button
            type="button"
            onClick={() => setEditing('new')}
            className="col-span-full flex min-h-12 items-center justify-center gap-2 rounded-[18px] px-3 font-semibold hover:bg-yellow-deep"
          >
            <Glyph name="plus" weight={2.4} />
            Add to the kit
          </button>
        )}
      </div>

      {editing && (
        <KitDialog
          journey={journey}
          kitItem={editing === 'new' ? null : editing}
          onClose={() => setEditing(null)}
        />
      )}
      <HandoverDialog
        item={handing}
        person={journey.personName}
        direction="out"
        done={handing !== null && itemOf(data, handing.id)?.holderMemberId === journey.memberId}
        onClose={() => setHanding(null)}
      />
      <Dialog
        open={finishing}
        onClose={() => setFinishing(false)}
        locked={busy === 'finish'}
        title={`Finish with ${first}?`}
        footer={
          <>
            <Button busy={busy === 'finish'} onClick={() => void finish()}>
              Finish
            </Button>
            <Button look="quiet" disabled={busy === 'finish'} onClick={() => setFinishing(false)}>
              Not yet
            </Button>
          </>
        }
      >
        <p>
          {allGiven
            ? `${first} has the whole kit. The list closes and stays in the record.`
            : `${kit.total - kit.given} of ${kit.total} items are not handed over yet. If you finish now, they stay in stock and are free for others again.`}
        </p>
      </Dialog>
    </section>
  );
}

const COMMON = ['Laptop', 'Phone', 'Access card', 'Monitor', 'Headset', 'Key'];

/** One place in the kit: what it is for, and which item fills it. */
function KitDialog({
  journey,
  kitItem,
  onClose,
}: {
  journey: Journey;
  kitItem: KitItem | null;
  onClose: () => void;
}) {
  const { data, api, run } = useDesk();
  const [label, setLabel] = useState(kitItem?.label ?? '');
  const [assetId, setAssetId] = useState(kitItem?.assetId ?? null);
  const [tried, setTried] = useState(false);
  const [busy, setBusy] = useState<'save' | 'remove' | null>(null);
  const all = kitCandidates(data, '', kitItem?.assetId ?? null);
  const fit = label.trim() ? fitting(all, label) : [];
  const chosen = all.find((item) => item.id === assetId);
  const name = label.trim() || chosen?.category || '';

  async function save() {
    setTried(true);
    if (!name) return;
    setBusy('save');
    const result = await run(
      () =>
        api.saveKitItem(journey.id, {
          ...(kitItem ? { id: kitItem.id } : {}),
          label: name,
          assetId,
        }),
      { done: 'The kit is saved' },
    );
    setBusy(null);
    if (result.ok) onClose();
  }

  async function remove() {
    if (!kitItem) return;
    setBusy('remove');
    const result = await run(() => api.removeKitItem(kitItem.id), {
      done: `${kitItem.label} is out of the kit`,
      undo: () => api.saveKitItem(journey.id, { label: kitItem.label, assetId: kitItem.assetId }),
    });
    setBusy(null);
    if (result.ok) onClose();
  }

  return (
    <Dialog
      open
      side="right"
      onClose={onClose}
      onSubmit={() => void save()}
      locked={busy !== null}
      title={kitItem ? kitItem.label : 'Add to the kit'}
      footer={
        <>
          <Button type="submit" busy={busy === 'save'} disabled={busy !== null}>
            Save
          </Button>
          {kitItem && (
            <Button
              look="quiet"
              busy={busy === 'remove'}
              disabled={busy !== null}
              onClick={() => void remove()}
            >
              Remove from the kit
            </Button>
          )}
        </>
      }
    >
      <div>
        <TextField
          label="What it is"
          placeholder="Phone"
          maxLength={80}
          value={label}
          onChange={setLabel}
          error={tried && !name ? 'Say what belongs here, or choose an item.' : undefined}
        />
        {!kitItem && (
          <div className="mt-2.5 flex flex-wrap gap-1.5">
            {COMMON.map((word) => (
              <button
                key={word}
                type="button"
                aria-pressed={label === word}
                onClick={() => setLabel(word)}
                className="min-h-11 rounded-[13px] bg-mist px-3.5 text-[15px] font-semibold hover:bg-blue-50 aria-pressed:bg-night aria-pressed:text-white"
              >
                {word}
              </button>
            ))}
          </div>
        )}
      </div>
      <PickList
        label="Item, if you know it already"
        placeholder="Name, number or kind"
        // What fits the label comes first; the search still finds everything in stock.
        options={itemOptions(data, [...fit, ...all.filter((item) => !fit.includes(item))])}
        value={assetId}
        onChange={setAssetId}
        empty="Nothing is free in stock right now. Save it and choose later."
      />
    </Dialog>
  );
}
