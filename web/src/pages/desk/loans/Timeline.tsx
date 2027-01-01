import { useRef, type KeyboardEvent } from 'react';
import { daysBetween } from '../../../lib/dates';
import { useDesk } from '../../../desk/deskContext';
import { whereText } from '../../../desk/loans';
import { firstName, initials, partyOf } from '../../../desk/people';
import {
  countDays,
  daysLate,
  longDay,
  returnedOn,
  stackBars,
  type Bar,
  type DayColumn,
  type Gap,
  type TimelineRow,
} from '../../../desk/schedule';
import type { DeskData } from '../../../desk/types';
import { cx } from '../../../desk/ui';

const LANE = 55;
const GRID = 'grid grid-cols-[150px_minmax(0,1fr)] lg:grid-cols-[206px_minmax(0,1fr)]';

const LOOK: Record<Bar['look'], string> = {
  out: 'bg-blue text-white',
  late: 'bg-orange text-on-orange',
  booked: 'bg-night text-white',
  asked: 'bg-blue-100 text-ink inset-ring-2 inset-ring-blue',
  back: 'bg-green-100 text-green-ink',
};

/** What a bar says to a screen reader; the same facts as its colour, place and length. */
function barLabel(data: DeskData, row: TimelineRow, bar: Bar): string {
  const { loan } = bar;
  const day = (d: string) => longDay(d, data.today);
  const late = daysLate(loan, data.today);
  const state =
    late > 0
      ? `${countDays(late)} late, was due ${day(loan.dueOn)}`
      : {
          out: `out until ${day(loan.dueOn)}`,
          late: '',
          booked: `booked from ${day(loan.startsOn)} until ${day(loan.dueOn)}`,
          asked: `asked for from ${day(loan.startsOn)} until ${day(loan.dueOn)}`,
          back: `returned ${day(returnedOn(loan, data.timeZone) ?? loan.dueOn)}`,
        }[bar.look];
  return [row.item.name, row.item.tag, partyOf(data, loan).name, state].filter(Boolean).join(', ');
}

/**
 * Two weeks of loans, one row for each item. It is a grid for the keyboard: one tab stop, the arrow
 * keys move between loans, up and down between items, and Enter shows the details.
 */
export function Timeline({
  rows,
  days,
  selected,
  onSelect,
  onBook,
}: {
  rows: readonly TimelineRow[];
  days: readonly DayColumn[];
  selected: string | null;
  onSelect: (loanId: string) => void;
  /** Books a free stretch of days. */
  onBook: (row: TimelineRow, gap: Gap) => void;
}) {
  const { data } = useDesk();
  const grid = useRef<HTMLDivElement>(null);
  const count = days.length;
  const percent = (n: number) => `${((n * 100) / count).toFixed(3)}%`;
  const today = days.findIndex((d) => d.today);

  // The one tab stop: the chosen loan, or the first thing there is.
  const all = rows.flatMap((row) => row.bars);
  const stop = all.find((bar) => bar.loan.id === selected) ?? all[0];

  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    const cells = [...(grid.current?.querySelectorAll<HTMLButtonElement>('[data-row]') ?? [])];
    const at = cells.indexOf(event.target as HTMLButtonElement);
    const current = cells[at];
    if (!current) return;
    const rowOf = (cell: HTMLElement) => Number(cell.dataset.row);
    const near = (row: number) => {
      const from = Number(current.dataset.from);
      return cells
        .filter((c) => rowOf(c) === row)
        .sort(
          (a, b) =>
            Math.abs(Number(a.dataset.from) - from) - Math.abs(Number(b.dataset.from) - from),
        )[0];
    };
    const seek = (step: 1 | -1) => {
      for (let row = rowOf(current) + step; row >= 0 && row < rows.length; row += step) {
        const cell = near(row);
        if (cell) return cell;
      }
      return undefined;
    };
    const moves: Record<string, (() => HTMLButtonElement | undefined) | undefined> = {
      ArrowRight: () => cells[at + 1],
      ArrowLeft: () => cells[at - 1],
      ArrowDown: () => seek(1),
      ArrowUp: () => seek(-1),
      Home: () => cells[0],
      End: () => cells.at(-1),
    };
    const target = moves[event.key]?.();
    if (!target) return;
    event.preventDefault();
    target.focus();
    target.scrollIntoView({ block: 'nearest', inline: 'nearest' });
  }

  return (
    <div
      className="overflow-x-auto rounded-panel px-1 pt-1 pb-2"
      // Scrollable with the keyboard where it does not fit.
      tabIndex={-1}
    >
      <div
        ref={grid}
        role="grid"
        aria-label="Loan timeline. Use the arrow keys to move between loans."
        aria-colcount={2}
        onKeyDown={onKeyDown}
        className="relative min-w-[820px] lg:min-w-[940px]"
      >
        <div role="row" className={GRID}>
          <span role="columnheader" className="sr-only">
            Item
          </span>
          <span aria-hidden="true" />
          <div role="columnheader" aria-label="Loans" className="col-start-2 row-start-1">
            <div
              aria-hidden="true"
              className="grid pb-2.5 text-center"
              style={{ gridTemplateColumns: `repeat(${count}, minmax(0, 1fr))` }}
            >
              {days.map((d) => (
                <span
                  key={d.day}
                  className={cx(
                    'text-sm leading-tight',
                    d.today ? 'font-semibold text-ink' : 'text-ink-muted',
                  )}
                >
                  {d.label}
                  <br />
                  <strong
                    className={cx(
                      'inline-grid h-[34px] min-w-[34px] place-items-center rounded-full text-[17px]',
                      d.today ? 'bg-orange text-on-orange' : 'text-ink',
                    )}
                  >
                    {d.number}
                  </strong>
                </span>
              ))}
            </div>
          </div>
        </div>
        {rows.map((row, rowIndex) => {
          const stacked = stackBars(row.bars);
          const lanes = Math.max(1, ...stacked.map(({ lane }) => lane + 1));
          return (
            <div key={row.item.id} role="row" className={cx(GRID, 'border-t border-line')}>
              <div
                role="rowheader"
                // Stays in view while the days scroll on a tablet.
                className="sticky left-0 z-[6] min-w-0 bg-white py-[11px] pr-3 leading-tight"
              >
                <strong className="block font-semibold break-words">{row.item.name}</strong>
                <span className="text-sm text-ink-muted">{row.item.tag}</span>
              </div>
              <div
                role="gridcell"
                className="relative"
                style={{ height: lanes * LANE + 9, minHeight: '100%' }}
              >
                {days.map(
                  (d, i) =>
                    d.weekend && (
                      <span
                        key={d.day}
                        aria-hidden="true"
                        className="absolute inset-y-0 bg-canvas"
                        style={{ left: percent(i), width: percent(1) }}
                      />
                    ),
                )}
                {today >= 0 && (
                  <span
                    aria-hidden="true"
                    className="pointer-events-none absolute inset-y-0 z-[1] w-[3px] bg-orange"
                    style={{ left: `calc(${percent(today + 0.5)} - 1.5px)` }}
                  />
                )}
                {row.bars.length === 0 && row.gaps.length === 0 && (
                  <span className="absolute inset-y-0 left-3 flex items-center text-[15px] text-ink-soft">
                    {whereText(data, row.item)}
                  </span>
                )}
                {row.gaps.map((gap) => {
                  const n = gap.to - gap.from + 1;
                  return (
                    <button
                      key={gap.from}
                      type="button"
                      data-row={rowIndex}
                      data-from={gap.from}
                      tabIndex={!stop && rowIndex === 0 && gap === row.gaps[0] ? 0 : -1}
                      onClick={() => onBook(row, gap)}
                      aria-label={`Book ${row.item.name}, free from ${longDay(days[gap.from]?.day ?? data.today, data.today)} for ${countDays(n)}`}
                      title="Book it for these days"
                      className="absolute top-[9px] z-[2] h-[46px] overflow-hidden rounded-[14px] border-2 border-dashed border-[#6FB89F] bg-white px-1 text-sm font-semibold whitespace-nowrap text-success-700 hover:bg-green-100"
                      style={{
                        left: `calc(${percent(gap.from)} + 3px)`,
                        width: `calc(${percent(n)} - 6px)`,
                      }}
                    >
                      {n === 1 ? 'Free' : `Free for ${n} days`}
                    </button>
                  );
                })}
                {stacked.map(({ bar, lane }) => {
                  const who = partyOf(data, bar.loan);
                  const on = bar.loan.id === selected;
                  const late = daysLate(bar.loan, data.today) > 0;
                  const n = bar.to - bar.from + 1;
                  // The two parts of a late loan touch, so they read as one.
                  const flatLeft = bar.look === 'late' || bar.startsBefore;
                  const flatRight = (late && bar.look === 'out') || bar.endsAfter;
                  return (
                    <button
                      key={bar.loan.id + bar.look}
                      type="button"
                      data-row={rowIndex}
                      data-from={bar.from}
                      tabIndex={bar === stop ? 0 : -1}
                      aria-pressed={on}
                      aria-label={barLabel(data, row, bar)}
                      onClick={() => onSelect(bar.loan.id)}
                      className={cx(
                        'absolute h-[46px] truncate text-[15px] font-semibold transition-[filter] hover:brightness-110 focus-visible:z-[5]',
                        LOOK[bar.look],
                        n === 1 ? 'px-0.5 text-center' : 'px-2.5 text-left',
                        flatLeft ? 'rounded-l-[4px]' : 'rounded-l-[14px]',
                        flatRight ? 'rounded-r-[4px]' : 'rounded-r-[14px]',
                        on ? 'z-[4] shadow-[0_0_0_3px_#fff,0_0_0_6px_#0c1633]' : 'z-[3]',
                      )}
                      style={{
                        top: lane * LANE + 9,
                        // One ring around both parts of a late loan.
                        ...(on && late && bar.look !== 'booked'
                          ? {
                              clipPath:
                                bar.look === 'late'
                                  ? 'inset(-8px -8px -8px 0)'
                                  : 'inset(-8px 0 -8px -8px)',
                            }
                          : {}),
                        left: `calc(${percent(bar.from)} + ${flatLeft ? 0 : 3}px)`,
                        width: `calc(${percent(n)} - ${(flatLeft ? 0 : 3) + (flatRight ? 0 : 3)}px)`,
                      }}
                    >
                      {bar.look === 'late'
                        ? `${countDays(daysBetween(bar.loan.dueOn, data.today))} late`
                        : n === 1
                          ? initials(who.name) + (bar.look === 'asked' ? '?' : '')
                          : bar.look === 'asked'
                            ? `${firstName(who.person)} asks`
                            : who.name}
                    </button>
                  );
                })}
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
}

const LEGEND: [string, string][] = [
  ['out', 'bg-blue'],
  ['late', 'bg-orange'],
  ['booked', 'bg-night'],
  ['asked for', 'bg-blue-100 inset-ring-2 inset-ring-blue'],
  ['returned', 'bg-green-100'],
  ['free', 'border-2 border-dashed border-[#6FB89F]'],
];

export function Legend() {
  return (
    <ul
      aria-hidden="true"
      className="flex list-none flex-wrap gap-x-6 gap-y-2 text-[15px] text-ink-soft"
    >
      {LEGEND.map(([name, look]) => (
        <li key={name} className="flex items-center gap-2">
          <i className={cx('h-3.5 w-[22px] rounded-[5px]', look)} />
          {name}
        </li>
      ))}
    </ul>
  );
}
