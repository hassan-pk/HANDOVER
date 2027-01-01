import { useState } from 'react';
import { useSearchParams } from 'react-router';
import { useDesk } from '../../../desk/deskContext';
import { firstName } from '../../../desk/people';
import { longDay, shortDay } from '../../../desk/schedule';
import { holdings, kitSummary, sortJourneys } from '../../../desk/scheduleJourney';
import type { DeskData, Journey } from '../../../desk/types';
import { Avatar, Button, EmptyState, PageTitle, Panel } from '../../../desk/ui';
import { Joiner } from './Joiner';
import { Leaver } from './Leaver';
import { PlanDialog } from './PlanDialog';

function stateText(data: DeskData, journey: Journey): string {
  const day = shortDay(journey.onDate, data.today);
  if (journey.doneAt) return 'Finished';
  if (journey.kind === 'leaver') {
    const n = holdings(data.items, journey.memberId).length;
    return `Leaves ${day}, ${n === 0 ? 'nothing left' : n === 1 ? '1 item' : `${n} items`}`;
  }
  const kit = kitSummary(journey, data.items);
  const state =
    kit.total === 0
      ? 'no kit yet'
      : kit.given === kit.total
        ? 'has everything'
        : kit.complete
          ? 'kit ready'
          : `${kit.missing.length} to choose`;
  return `Starts ${day}, ${state}`;
}

function titleFor(data: DeskData, journey: Journey): string {
  const first = firstName(journey.personName);
  if (journey.kind === 'joiner') {
    return journey.doneAt
      ? `${first} has started`
      : `${first} starts on ${longDay(journey.onDate, data.today)}`;
  }
  const n = holdings(data.items, journey.memberId).length;
  return n === 0
    ? `Nothing is left with ${first}`
    : `Get ${n === 1 ? '1 item' : `${n} items`} back from ${first}`;
}

export default function JourneysPage() {
  const { data } = useDesk();
  const [params, setParams] = useSearchParams();
  const [changing, setChanging] = useState(false);
  const [showDone, setShowDone] = useState(false);
  const all = sortJourneys(data.journeys);
  const open = all.filter((j) => !j.doneAt);
  const done = all.filter((j) => j.doneAt);
  const current = all.find((j) => j.id === params.get('journey')) ?? open[0];
  const wanted = params.get('new');
  const planning = wanted === 'leaver' || wanted === 'joiner' ? wanted : null;
  const finished = current?.doneAt ? true : showDone;
  const shown = finished ? all : open;
  // Below a leaver there is room for who starts next.
  const next = current?.kind === 'leaver' ? open.find((j) => j.kind === 'joiner') : undefined;

  function setParam(changes: Record<string, string | null>) {
    setParams(
      (old) => {
        const next = new URLSearchParams(old);
        for (const [name, value] of Object.entries(changes)) {
          if (value === null) next.delete(name);
          else next.set(name, value);
        }
        return next;
      },
      { replace: true },
    );
  }

  const person = current && data.staff.find((s) => s.memberId === current.memberId);
  return (
    <>
      <PageTitle
        title={current ? titleFor(data, current) : 'Nobody is joining or leaving'}
        tab="Joiners and leavers"
        sub={
          current
            ? [
                [current.personName, person?.title, current.place].filter(Boolean).join(', '),
                `${current.kind === 'leaver' ? 'Last' : 'First'} day ${longDay(current.onDate, data.today)}`,
              ].join('. ') + '.'
            : 'Plan it early, and nothing gets lost'
        }
      >
        {current && !current.doneAt && (
          <Button look="quiet" className="bg-white!" onClick={() => setChanging(true)}>
            Change
          </Button>
        )}
        {all.length > 0 && (
          <Button className="max-sm:flex-1" onClick={() => setParam({ new: 'leaver' })}>
            Plan a joiner or leaver
          </Button>
        )}
      </PageTitle>

      {all.length === 0 ? (
        <Panel bare>
          <EmptyState
            art="Laptop"
            title="Plan the next joiner or leaver"
            action={
              <>
                <Button onClick={() => setParam({ new: 'leaver' })}>Someone leaves</Button>
                <Button look="soft" onClick={() => setParam({ new: 'joiner' })}>
                  Someone starts
                </Button>
              </>
            }
          >
            For a leaver you see everything they have to return. For a joiner you put a starter kit
            together.
          </EmptyState>
        </Panel>
      ) : (
        (shown.length > 1 || done.length > 0) && (
          <div
            role="group"
            aria-label="People"
            className="-mx-4 flex [scrollbar-width:none] gap-2 overflow-x-auto px-4 py-1 sm:mx-0 sm:flex-wrap sm:px-0"
          >
            {shown.map((j) => (
              <button
                key={j.id}
                type="button"
                aria-pressed={j.id === current?.id}
                onClick={() => setParam({ journey: j.id })}
                className="flex min-h-[66px] max-w-[320px] shrink-0 items-center gap-3 rounded-[18px] bg-white py-2.5 pr-4 pl-3 text-left leading-snug hover:bg-blue-50 aria-pressed:bg-night aria-pressed:text-white"
              >
                <Avatar name={j.personName} size={44} />
                <span className="min-w-0">
                  <strong className="block truncate">{j.personName}</strong>
                  <span className="block truncate text-[15px]">{stateText(data, j)}</span>
                </span>
              </button>
            ))}
            {done.length > 0 && !current?.doneAt && (
              <button
                type="button"
                aria-pressed={showDone}
                onClick={() => setShowDone(!showDone)}
                className="min-h-[66px] shrink-0 rounded-[18px] px-4 font-semibold text-ink-soft hover:bg-mist"
              >
                {showDone ? 'Hide finished' : `Show finished (${done.length})`}
              </button>
            )}
          </div>
        )
      )}

      {current?.kind === 'leaver' && <Leaver key={current.id} journey={current} />}
      {current?.kind === 'joiner' && <Joiner key={current.id} journey={current} />}
      {next && <Joiner key={next.id} journey={next} />}

      {planning && (
        <PlanDialog
          key={planning}
          kind={planning}
          onClose={() => setParam({ new: null })}
          onSaved={(id) => setParam({ journey: id, new: null })}
        />
      )}
      {changing && current && (
        <PlanDialog
          kind={current.kind}
          journey={current}
          onClose={() => setChanging(false)}
          onSaved={() => setChanging(false)}
        />
      )}
    </>
  );
}
