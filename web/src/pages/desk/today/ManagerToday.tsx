import { useMemo, useState } from 'react';
import { Link } from 'react-router';
import { useDesk } from '../../../desk/deskContext';
import {
  comingBack,
  comingBackNote,
  dayWord,
  itemPlaces,
  numberWord,
  tasks as findTasks,
  todayTitle,
  type Task,
} from '../../../desk/derive';
import { shortDay, longDay } from '../../../desk/schedule';
import { useWide } from '../../../desk/useWide';
import { Avatar, Button, cx, Dialog, Glyph, PageTitle, Panel, Tag, Thread } from '../../../desk/ui';
import { DeskSearch } from '../../../layout/DeskSearch';
import { StartDialog } from '../../../layout/StartDialog';
import { useTaskActions } from './useTaskActions';

export function ManagerToday() {
  const { data } = useDesk();
  const wide = useWide();
  const all = useMemo(() => findTasks(data), [data]);
  // "Later" only moves a task to the end for now: tomorrow it is as urgent as before.
  const [later, setLater] = useState<readonly string[]>([]);
  const [chosen, setChosen] = useState<string | null>(null);
  const [starting, setStarting] = useState(false);

  const tasks = useMemo(
    () =>
      [...all].sort(
        (a, b) => later.indexOf(a.id) - later.indexOf(b.id) || all.indexOf(a) - all.indexOf(b),
      ),
    [all, later],
  );
  const now = tasks.find((t) => t.id === chosen) ?? tasks[0];
  const title = todayTitle(tasks.length);

  return (
    <>
      {wide ? (
        <>
          <PageTitle title={title} tab="Today" sub={longDay(data.today)}>
            <DeskSearch className="min-w-[220px] flex-1" />
            <Button onClick={() => setStarting(true)}>New handover</Button>
          </PageTitle>
          {now ? (
            <div className="grid items-stretch gap-5 lg:grid-cols-2">
              <TaskList tasks={tasks} now={now} onPick={setChosen} />
              <TaskDetail task={now} />
            </div>
          ) : (
            <AllClear />
          )}
        </>
      ) : (
        <PhoneTasks
          title={title}
          now={now}
          rest={tasks.filter((t) => t !== now)}
          onPick={(id) => {
            setChosen(id);
            window.scrollTo({ top: 0, behavior: 'smooth' });
          }}
          onLater={(id) => {
            setLater([...later.filter((x) => x !== id), id]);
            setChosen(null);
          }}
        />
      )}
      <div className="grid gap-4 md:grid-cols-2 lg:gap-5">
        <ComingBack />
        <Places />
      </div>
      <StartDialog open={starting} onClose={() => setStarting(false)} />
    </>
  );
}

function TaskList({
  tasks,
  now,
  onPick,
}: {
  tasks: Task[];
  now: Task;
  onPick: (id: string) => void;
}) {
  return (
    <ul
      aria-label="Tasks"
      className="flex max-h-[760px] min-w-0 flex-col gap-1 overflow-y-auto rounded-panel bg-white p-2.5"
    >
      {tasks.map((task) => (
        <li key={task.id} className="flex flex-[1_0_auto]">
          <button
            type="button"
            aria-pressed={task === now}
            onClick={() => onPick(task.id)}
            className={cx(
              'flex w-full items-center gap-4 rounded-[20px] p-4 text-left text-ink transition-colors focus-visible:-outline-offset-3',
              task === now ? 'bg-blue-50' : 'hover:bg-canvas',
            )}
          >
            <Avatar name={task.who} />
            <span className="min-w-0 flex-1">
              <strong className="block text-lg leading-[1.3] font-semibold break-words">
                {task.title}
              </strong>
              <span className="break-words text-ink-soft">{task.sub}</span>
            </span>
            <Tag tone={task.tone}>{task.when}</Tag>
          </button>
        </li>
      ))}
    </ul>
  );
}

/** The two ends of the line: from me to them, or from them back to me. */
function useEnds(task: Task) {
  const { data } = useDesk();
  const me = { name: data.me.name, me: true };
  const them = { name: task.who };
  return task.outward ? { from: me, to: them } : { from: them, to: me };
}

function TaskDetail({ task }: { task: Task }) {
  const { main, other, dialogs } = useTaskActions();
  const ends = useEnds(task);
  return (
    <Panel tone="blue" bare className="flex flex-col gap-[22px] p-[clamp(22px,2.4vw,32px)]">
      <Thread {...ends} item={task.item} />
      <div aria-live="polite" className="flex flex-col gap-[22px]">
        <div>
          <h2 className="mb-2 text-[28px] leading-[1.15] font-bold tracking-[-0.02em] text-balance break-words">
            {task.head}
          </h2>
          <p className="text-[17px] [overflow-wrap:anywhere] text-pretty">{task.body}</p>
        </div>
        <dl className="border-t border-blue-line">
          {task.rows.map((row) => (
            <div
              key={row.label}
              className="flex justify-between gap-4 border-b border-blue-line py-3"
            >
              <dt className="min-w-0 break-words">{row.label}</dt>
              <dd className="min-w-0 text-right font-semibold break-words">{row.value}</dd>
            </div>
          ))}
        </dl>
      </div>
      <div className="mt-auto flex flex-wrap gap-2.5">
        {main(task, 'white')}
        {other(task)}
      </div>
      {dialogs}
    </Panel>
  );
}

/** One task at a time at the top, the others below it to tap. */
function PhoneTasks({
  title,
  now,
  rest,
  onPick,
  onLater,
}: {
  title: string;
  now: Task | undefined;
  rest: Task[];
  onPick: (id: string) => void;
  onLater: (id: string) => void;
}) {
  const [searching, setSearching] = useState(false);
  return (
    <>
      <section className="-mx-(--page-pad) -mt-3 flex flex-col gap-3.5 rounded-b-[32px] bg-blue px-5 pt-3 pb-5 text-white md:px-(--page-pad)">
        <div className="flex items-center justify-between gap-3">
          <h1 className="text-[clamp(25px,7.2vw,28px)] leading-[1.1] font-extrabold tracking-[-0.02em]">
            {title}
          </h1>
          <button
            type="button"
            aria-label="Search"
            onClick={() => setSearching(true)}
            className="grid size-12 shrink-0 place-items-center rounded-control bg-blue-deep text-white"
          >
            <Glyph name="search" className="size-6" />
          </button>
        </div>
        {now ? (
          <PhoneTask key={now.id} task={now} more={rest.length > 0} onLater={onLater} />
        ) : null}
        {!now && <ClearNote />}
      </section>
      {rest.length > 0 && (
        <ul aria-label="More tasks" className="-mx-1 flex flex-col gap-1.5">
          {rest.map((task) => (
            <li key={task.id}>
              <button
                type="button"
                onClick={() => onPick(task.id)}
                className="flex min-h-[72px] w-full items-center gap-3 rounded-[20px] bg-white px-3.5 py-2 text-left text-ink"
              >
                <Avatar name={task.who} size={46} />
                <span className="min-w-0 flex-1">
                  <strong className="line-clamp-2 leading-tight font-semibold break-words">
                    {task.title}
                  </strong>
                  <span className="line-clamp-2 text-[15px] leading-snug break-words text-ink-soft">
                    {task.sub}
                  </span>
                </span>
                <Tag tone={task.tone} className="px-[9px]">
                  {task.when}
                </Tag>
              </button>
            </li>
          ))}
        </ul>
      )}
      <Dialog open={searching} onClose={() => setSearching(false)} title="Find">
        <div className="min-h-[50dvh]">
          <DeskSearch inline autoFocus onDone={() => setSearching(false)} />
        </div>
      </Dialog>
    </>
  );
}

function PhoneTask({
  task,
  more,
  onLater,
}: {
  task: Task;
  more: boolean;
  onLater: (id: string) => void;
}) {
  const { main, dialogs } = useTaskActions();
  return (
    <>
      <Thread {...useEnds(task)} item={task.item} size="sm" />
      <div aria-live="polite" className="min-h-[74px]">
        <h2 className="mb-1 text-[21px] leading-[1.2] font-bold break-words">{task.head}</h2>
        <p className="[overflow-wrap:anywhere]">{task.body}</p>
      </div>
      <div className="flex gap-2">
        {main(task, 'white', 'lg', 'flex-1 min-w-0')}
        {more && (
          <Button
            look="deep"
            size="lg"
            className="w-[104px] text-base!"
            onClick={() => onLater(task.id)}
          >
            Later
          </Button>
        )}
      </div>
      {dialogs}
    </>
  );
}

function useClearText() {
  const { data } = useDesk();
  const [today] = comingBack(data);
  return today && today.count > 0
    ? `${numberWord(today.count)} ${today.count === 1 ? 'item is' : 'items are'} coming back today.`
    : comingBackNote(data);
}

function ClearNote() {
  return <p className="min-h-16 text-lg">Nobody is waiting for an answer. {useClearText()}</p>;
}

/** Calm on purpose: no confetti for a normal day. */
function AllClear() {
  const text = useClearText();
  return (
    <Panel tone="green" className="items-start py-10!">
      <span className="grid size-14 place-items-center rounded-full bg-green text-white">
        <Glyph name="check" className="size-7" weight={2.4} />
      </span>
      <div>
        <h2 className="text-[28px] leading-tight font-bold tracking-[-0.02em]">
          Nobody is waiting for an answer
        </h2>
        <p className="mt-1.5 text-[17px]">{text}</p>
      </div>
    </Panel>
  );
}

function ComingBack() {
  const { data } = useDesk();
  const days = comingBack(data);
  const most = Math.max(...days.map((d) => d.count));
  const startsMonday = new Date(`${data.today}T00:00:00Z`).getUTCDay() === 1;
  return (
    <Panel title={startsMonday ? 'Coming back this week' : 'Coming back in the next days'}>
      <ul
        className="grid gap-2 text-center"
        style={{ gridTemplateColumns: `repeat(${days.length}, minmax(0, 1fr))` }}
      >
        {days.map(({ day, count }) => (
          <li
            key={day}
            className={cx(
              'rounded-[18px] px-1 py-3.5',
              day === data.today
                ? 'bg-orange-50'
                : count === most && count > 1
                  ? 'bg-blue-100'
                  : 'bg-canvas',
              count === 0 && 'text-ink-muted',
            )}
          >
            <strong className="block text-[30px] leading-[1.1]">{count}</strong>
            <span className="text-sm whitespace-nowrap">
              {day === data.today ? dayWord(day, data.today) : shortDay(day).replace(/ \w+$/, '')}
            </span>
          </li>
        ))}
      </ul>
      <p className="text-ink-soft">{comingBackNote(data)}</p>
    </Panel>
  );
}

function Places() {
  const { data } = useDesk();
  const { total, places } = itemPlaces(data);
  return (
    <Panel
      title={total === 1 ? 'Where your item is' : `Where your ${total} items are`}
      action={
        <Link
          to="/items"
          className="-my-2.5 shrink-0 py-2.5 font-semibold text-blue hover:text-blue-deep"
        >
          See all
        </Link>
      }
    >
      {total === 0 ? (
        <p className="text-ink-soft">There are no items yet.</p>
      ) : (
        <>
          <div aria-hidden="true" className="flex h-[26px] gap-1">
            {places.map((p) => (
              <span
                key={p.key}
                className="min-w-2 rounded-[8px]"
                style={{ flex: p.count, background: p.color }}
              />
            ))}
          </div>
          <ul className="flex flex-wrap gap-x-5 gap-y-2.5">
            {places.map((p) => (
              <li key={p.key}>
                <strong className="block text-2xl leading-[1.2]">{p.count}</strong>
                <span className="inline-flex items-center gap-[7px] text-[15px] text-ink-soft">
                  <i
                    aria-hidden="true"
                    className="size-[11px] rounded"
                    style={{ background: p.color }}
                  />
                  {p.label}
                </span>
              </li>
            ))}
          </ul>
        </>
      )}
    </Panel>
  );
}
