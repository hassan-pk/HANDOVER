import { useEffect, useRef, useState } from 'react';
import { useSearchParams } from 'react-router';
import { addDays } from '../../../lib/dates';
import { useDesk } from '../../../desk/deskContext';
import { LoanForm, itemOf, type LoanStart } from '../../../desk/loans';
import {
  dayColumns,
  isLate,
  timelineRows,
  windowText,
  type LoanFilter,
} from '../../../desk/schedule';
import {
  Button,
  Dialog,
  EmptyState,
  FilterTabs,
  Glyph,
  IconButton,
  PageTitle,
  Panel,
  SearchField,
} from '../../../desk/ui';
import { LoanList } from './LoanList';
import { LoanDialogs, LoanPanel, type LoanStep } from './LoanPanel';
import { Legend, Timeline } from './Timeline';
import { useNarrow } from './useNarrow';

const DAYS = 14;
/** Today is not at the edge: what just became late is the most interesting part. */
const DAYS_BEFORE = 5;

export default function LoansPage() {
  const { data } = useDesk();
  const { today, loans } = data;
  const [params, setParams] = useSearchParams();
  const narrow = useNarrow();
  const wanted = loans.find((l) => l.id === params.get('loan'));
  const home = addDays(today, -DAYS_BEFORE);
  // A link to a loan far away opens the timeline where that loan is.
  const [from, setFrom] = useState(() =>
    wanted &&
    (wanted.startsOn > addDays(home, DAYS - 1) || wanted.dueOn < home) &&
    !isLate(wanted, today)
      ? addDays(wanted.startsOn, -2)
      : home,
  );
  const [filter, setFilter] = useState<LoanFilter>('all');
  const [view, setView] = useState<'timeline' | 'list'>('timeline');
  const [search, setSearch] = useState('');
  const [booking, setBooking] = useState<LoanStart>({});
  const [step, setStep] = useState<{ loanId: string; open: LoanStep } | null>(null);
  const stepLoan = step && loans.find((l) => l.id === step.loanId);
  const detail = useRef<HTMLDivElement>(null);

  const late = loans.filter((l) => isLate(l, today)).length;
  const rows = timelineRows(data, from, DAYS, filter, search);
  const list = narrow || view === 'list';
  const chosen = wanted ?? loans.find((l) => isLate(l, today)) ?? rows[0]?.bars[0]?.loan;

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

  const picked = useRef(false);
  function select(loanId: string) {
    picked.current = true;
    setParam({ loan: loanId });
  }
  const chosenId = chosen?.id;
  useEffect(() => {
    // Only after a click: the details are below, maybe out of sight.
    if (!picked.current || narrow) return;
    picked.current = false;
    detail.current?.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
  }, [chosenId, narrow]);

  const title =
    late === 0
      ? loans.some((l) => l.status === 'out')
        ? 'Nothing is late'
        : 'Nothing is lent out'
      : late === 1
        ? 'One loan is late'
        : `${late} loans are late`;

  return (
    <>
      <PageTitle
        title={title}
        tab="Loans"
        sub={
          list
            ? 'Loans and bookings'
            : `Loans and bookings, ${windowText(from, addDays(from, DAYS - 1))}`
        }
      >
        {loans.length > 0 && (
          <Button
            className="whitespace-nowrap max-sm:w-full"
            onClick={() => {
              setBooking({});
              setParam({ new: '1' });
            }}
          >
            Book an item
          </Button>
        )}
      </PageTitle>

      {loans.length === 0 ? (
        <Panel bare>
          <EmptyState
            art="Tool"
            title="No loans yet"
            action={<Button onClick={() => setParam({ new: '1' })}>Book an item</Button>}
          >
            Book an item for a colleague or a contractor, and you see here when it is due back.
          </EmptyState>
        </Panel>
      ) : (
        <>
          <div className="flex flex-wrap items-center justify-between gap-3">
            <FilterTabs
              label="Show"
              value={filter}
              onChange={setFilter}
              tabs={[
                { value: 'all', label: 'All' },
                { value: 'week', label: 'Due this week' },
                { value: 'next', label: 'Coming up' },
              ]}
            />
            <div className="flex flex-1 flex-wrap items-center justify-end gap-2.5">
              <SearchField
                label="Find an item"
                placeholder="Find an item"
                value={search}
                onChange={setSearch}
                className="min-w-[180px] flex-1 sm:max-w-[260px]"
              />
              <div role="group" aria-label="View" className="hidden gap-1 sm:flex">
                {(['timeline', 'list'] as const).map((v) => (
                  <button
                    key={v}
                    type="button"
                    aria-pressed={view === v}
                    onClick={() => setView(v)}
                    className="min-h-12 rounded-control bg-white px-4 font-semibold hover:bg-blue-50 aria-pressed:bg-night aria-pressed:text-white"
                  >
                    {v === 'timeline' ? 'Timeline' : 'List'}
                  </button>
                ))}
              </div>
            </div>
          </div>

          {list ? (
            <LoanList
              filter={filter}
              search={search}
              selected={narrow ? null : (chosen?.id ?? null)}
              onSelect={select}
            />
          ) : (
            <section
              aria-label="Timeline"
              className="flex flex-col gap-3 rounded-panel bg-white px-3 py-4 lg:px-[22px] lg:py-5"
            >
              <div className="flex items-center gap-1.5">
                <IconButton label="A week earlier" onClick={() => setFrom(addDays(from, -7))}>
                  <Glyph name="back" weight={2.2} />
                </IconButton>
                <Button
                  look="quiet"
                  size="sm"
                  disabled={from === home}
                  onClick={() => setFrom(home)}
                >
                  Today
                </Button>
                <IconButton label="A week later" onClick={() => setFrom(addDays(from, 7))}>
                  <Glyph name="next" weight={2.2} />
                </IconButton>
                <strong aria-live="polite" className="ml-2 text-[17px]">
                  {windowText(from, addDays(from, DAYS - 1))}
                </strong>
              </div>
              {rows.length > 0 ? (
                <Timeline
                  rows={rows}
                  days={dayColumns(from, DAYS, today)}
                  selected={chosen?.id ?? null}
                  onSelect={select}
                  onBook={(row, gap) => {
                    const startsOn = addDays(from, gap.from);
                    setBooking({
                      assetId: row.item.id,
                      startsOn,
                      dueOn: addDays(startsOn, Math.min(2, gap.to - gap.from)),
                    });
                    setParam({ new: '1' });
                  }}
                />
              ) : (
                <p role="status" className="px-4 py-14 text-center text-ink-soft">
                  {search.trim()
                    ? `Nothing fits “${search.trim()}” in these two weeks.`
                    : filter === 'all'
                      ? 'Nothing is lent out or booked in these two weeks.'
                      : 'No loan of this kind in these two weeks.'}
                </p>
              )}
              <Legend />
            </section>
          )}

          {!narrow && chosen && (
            <div ref={detail} className="scroll-my-6">
              <LoanPanel
                key={chosen.id}
                loan={chosen}
                onOpen={(open) => setStep({ loanId: chosen.id, open })}
              />
            </div>
          )}
          {narrow && wanted && !stepLoan && (
            <Dialog
              open
              onClose={() => setParam({ loan: null })}
              title={itemOf(data, wanted.assetId)?.name ?? 'Loan'}
            >
              <LoanPanel
                key={wanted.id}
                loan={wanted}
                sheet
                onOpen={(open) => setStep({ loanId: wanted.id, open })}
              />
            </Dialog>
          )}
        </>
      )}

      {step && stepLoan && (
        <LoanDialogs loan={stepLoan} open={step.open} onClose={() => setStep(null)} />
      )}
      <LoanForm
        open={params.get('new') === '1'}
        book
        start={booking}
        onClose={() => setParam({ new: null })}
        onDone={(loanId) => setParam({ loan: loanId, new: null })}
      />
    </>
  );
}
