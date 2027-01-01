import { useState } from 'react';
import { useDesk } from '../../../desk/deskContext';
import { dayWord, type EventKind, type TimelineEvent } from '../../../desk/derive';
import { Button, cx, FilterTabs, Glyph, Tag, type GlyphName } from '../../../desk/ui';
import type { MessageAbout } from '../../../desk/ui/MessageDialog';
import { EntryDialog } from './EntryDialog';

const MARK: Record<EventKind, { icon: GlyphName; look: string }> = {
  hand: { icon: 'handover', look: 'rounded-full bg-blue text-white' },
  mail: { icon: 'mail', look: 'rounded-control bg-blue-100 text-blue-deep' },
  call: { icon: 'phone', look: 'rounded-control bg-blue-100 text-blue-deep' },
  note: { icon: 'note', look: 'rounded-control bg-yellow-100 text-ink' },
  deal: { icon: 'check', look: 'rounded-full bg-night text-white' },
};

type Show = 'all' | 'hand' | 'mail' | 'note' | 'deal';
const TABS: readonly { value: Show; label: string }[] = [
  { value: 'all', label: 'All' },
  { value: 'hand', label: 'Handovers' },
  { value: 'mail', label: 'Messages' },
  { value: 'note', label: 'Notes' },
  { value: 'deal', label: 'Agreements' },
];
const PAGE = 12;

/** Everything between the team and one person or company, with a line to write a note. */
export function Timeline({ events, about }: { events: TimelineEvent[]; about: MessageAbout }) {
  const { data, api, organizationId, run } = useDesk();
  const [show, setShow] = useState<Show>('all');
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [writing, setWriting] = useState(false);
  const [count, setCount] = useState(PAGE);
  const list = events.filter(
    (e) => show === 'all' || (e.kind === 'call' ? 'mail' : e.kind) === show,
  );
  const shown = list.slice(0, count);

  async function save() {
    const text = note.trim();
    if (!text || busy) return;
    setBusy(true);
    const result = await run(
      () => api.addEntry(organizationId, { ...about, kind: 'note', title: text }),
      { done: 'Note saved' },
    );
    setBusy(false);
    if (!result.ok) return;
    setNote('');
    setShow('all');
  }

  return (
    <section
      aria-labelledby="timeline-title"
      className="flex min-w-0 flex-[999_1_480px] flex-col gap-5"
    >
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id="timeline-title" className="text-[28px] leading-tight font-bold tracking-[-0.02em]">
          Everything between you
        </h2>
        <FilterTabs label="Show" size="sm" tabs={TABS} value={show} onChange={setShow} />
      </div>
      <div>
        <form
          onSubmit={(e) => {
            e.preventDefault();
            void save();
          }}
          className="flex gap-2.5 rounded-[20px] bg-white p-2 focus-within:ring-2 focus-within:ring-blue"
        >
          <input
            aria-label="New note"
            placeholder="Write a note for your team"
            value={note}
            maxLength={160}
            onChange={(e) => setNote(e.target.value)}
            className="min-h-[46px] min-w-0 flex-1 bg-transparent px-3.5 text-ink outline-none placeholder:text-ink-muted"
          />
          <Button type="submit" look="soft" busy={busy} disabled={!note.trim()}>
            Save note
          </Button>
        </form>
        <button
          type="button"
          onClick={() => setWriting(true)}
          className="mt-1 min-h-11 rounded-xl px-1 font-semibold text-blue hover:text-blue-deep"
        >
          Add a call, message or agreement
        </button>
      </div>
      {shown.length === 0 ? (
        <p className="rounded-[20px] border-2 border-dashed border-line-strong px-5 py-8 text-center text-ink-muted">
          {show === 'all'
            ? 'Nothing yet. Loans, returns and your notes will be listed here.'
            : 'Nothing of this kind yet.'}
        </p>
      ) : (
        <ol>
          {shown.map((event, i) => {
            const mark = MARK[event.kind];
            return (
              <li
                key={event.id}
                className="grid grid-cols-[46px_minmax(0,1fr)] gap-x-3.5 sm:grid-cols-[96px_46px_minmax(0,1fr)]"
              >
                <time
                  dateTime={event.at}
                  className="col-start-2 row-start-1 text-[15px] text-ink-soft sm:col-start-1 sm:pt-[11px] sm:text-right"
                >
                  {dayWord(event.day, data.today)}
                </time>
                <div className="col-start-1 row-span-2 row-start-1 flex flex-col items-center sm:col-start-2 sm:row-span-1">
                  <span
                    className={cx(
                      'grid size-[46px] shrink-0 place-items-center',
                      event.late ? 'rounded-full bg-orange text-on-orange' : mark.look,
                    )}
                  >
                    <Glyph name={mark.icon} weight={2.2} />
                  </span>
                  <span
                    aria-hidden="true"
                    className={cx(
                      'min-h-[18px] w-1 flex-1',
                      i < shown.length - 1 && 'bg-line-strong',
                    )}
                  />
                </div>
                <div className="col-start-2 min-w-0 pb-[26px] sm:col-start-3 sm:pt-[9px]">
                  <h3 className="text-lg leading-[1.35] font-semibold break-words">
                    {event.title}
                  </h3>
                  {event.text && (
                    <p className="mt-[3px] break-words whitespace-pre-line text-pretty text-ink-soft">
                      {event.text}
                    </p>
                  )}
                  {event.tag && (
                    <Tag tone={event.tag.tone} className="mt-[9px]">
                      {event.tag.text}
                    </Tag>
                  )}
                </div>
              </li>
            );
          })}
        </ol>
      )}
      {list.length > shown.length && (
        <Button look="quiet" className="self-start" onClick={() => setCount(count + PAGE)}>
          Show older ({list.length - shown.length})
        </Button>
      )}
      {writing && <EntryDialog about={about} onClose={() => setWriting(false)} />}
    </section>
  );
}
