import { useMemo, useState } from 'react';
import { Link } from 'react-router';
import { useDesk } from '../../../desk/deskContext';
import { itemOf, loanWhen } from '../../../desk/loans';
import { possessive, partyOf } from '../../../desk/people';
import {
  BOARD_LABEL,
  boardColumns,
  daysLate,
  shortDay,
  type BoardStatus,
} from '../../../desk/schedule';
import { kitSummary } from '../../../desk/scheduleJourney';
import type { Journey, Loan } from '../../../desk/types';
import { Avatar, Button, FilterTabs, Glyph, IconButton, cx } from '../../../desk/ui';

const NEXT_STEP: Record<BoardStatus, string> = {
  asked: 'Check and decide',
  approved: 'Mark ready',
  ready: 'Hand over',
  out: 'Record return',
  back: '',
};

/** A long column would push everything else off the screen, so it folds after this many. */
const FOLD = 5;

/** Starter kits wait on the same board, because they are packed on the same table. */
function useKits() {
  const { data } = useDesk();
  return useMemo(() => {
    const kits: Record<BoardStatus, Journey[]> = {
      asked: [],
      approved: [],
      ready: [],
      out: [],
      back: [],
    };
    for (const journey of data.journeys) {
      if (journey.kind !== 'joiner' || journey.doneAt || journey.kit.length === 0) continue;
      const kit = kitSummary(journey, data.items);
      if (kit.given === kit.total) continue;
      kits[kit.complete ? 'ready' : 'approved'].push(journey);
    }
    return kits;
  }, [data]);
}

export function RequestBoard({
  selected,
  busy,
  onDecide,
  onStep,
  onOpen,
}: {
  selected: string | null;
  /** The loan that is being moved. */
  busy: string | null;
  onDecide: (loan: Loan) => void;
  onStep: (loan: Loan, direction: 'next' | 'back') => void;
  onOpen: (loan: Loan) => void;
}) {
  const { data, canManage } = useDesk();
  const kits = useKits();
  const columns = boardColumns(data.loans, data.today);
  const first = columns.find((c) => c.loans.length > 0)?.status ?? 'asked';
  const [shown, setShown] = useState<BoardStatus>(first);
  const [whole, setWhole] = useState<readonly BoardStatus[]>([]);

  return (
    <div className="flex flex-col gap-4">
      {/* A phone shows one column at a time. */}
      <div className="sm:hidden">
        <FilterTabs
          label="Show"
          value={shown}
          onChange={setShown}
          tabs={columns.map((c) => ({
            value: c.status,
            label: BOARD_LABEL[c.status],
            count: c.loans.length + kits[c.status].length,
          }))}
        />
      </div>
      <div
        // Focusable, so that it can be scrolled with the arrow keys.
        tabIndex={0}
        role="region"
        aria-label="Request board"
        className="rounded-[22px] sm:-mx-2 sm:overflow-x-auto sm:px-2 sm:pb-2"
      >
        <div className="sm:grid sm:min-w-[1080px] sm:grid-cols-[repeat(5,minmax(206px,1fr))] sm:gap-3.5">
          {columns.map(({ status, loans }, index) => {
            const count = loans.length + kits[status].length;
            return (
              <section
                key={status}
                aria-label={`${BOARD_LABEL[status]}, ${count}`}
                className={cx('flex flex-col gap-2.5', shown !== status && 'max-sm:hidden')}
              >
                <div className="relative flex h-11 items-center max-sm:hidden">
                  <span
                    aria-hidden="true"
                    className={cx(
                      'absolute top-5 left-0 h-1 bg-line-strong',
                      index === 4 ? 'right-[40%]' : '-right-3.5',
                    )}
                  />
                  <span
                    className={cx(
                      'relative flex h-11 items-center gap-[9px] rounded-full px-4 font-bold text-white ring-6 ring-canvas',
                      status === 'asked' && count > 0
                        ? 'bg-blue'
                        : status === 'back'
                          ? 'bg-green'
                          : 'bg-night',
                    )}
                  >
                    {BOARD_LABEL[status]}
                    <span className="font-semibold">{count}</span>
                  </span>
                </div>
                {(whole.includes(status) ? loans : loans.slice(0, FOLD)).map((loan) => (
                  <LoanCard
                    key={loan.id}
                    loan={loan}
                    selected={loan.id === selected}
                    busy={busy === loan.id}
                    canManage={canManage}
                    onDecide={onDecide}
                    onStep={onStep}
                    onOpen={onOpen}
                  />
                ))}
                {loans.length > FOLD && (
                  <Button
                    look="quiet"
                    size="sm"
                    aria-expanded={whole.includes(status)}
                    onClick={() =>
                      setWhole(
                        whole.includes(status)
                          ? whole.filter((s) => s !== status)
                          : [...whole, status],
                      )
                    }
                  >
                    {whole.includes(status) ? 'Show fewer' : `Show ${loans.length - FOLD} more`}
                  </Button>
                )}
                {kits[status].map((journey) => (
                  <KitCard key={journey.id} journey={journey} />
                ))}
                {count === 0 && (
                  <p className="rounded-[20px] border-2 border-dashed border-line-strong px-4 py-6 text-center text-ink-muted">
                    Nothing here
                  </p>
                )}
              </section>
            );
          })}
        </div>
      </div>
    </div>
  );
}

const CARD = 'flex flex-col gap-3 rounded-[20px] bg-white p-4';

function LoanCard({
  loan,
  selected,
  busy,
  canManage,
  onDecide,
  onStep,
  onOpen,
}: {
  loan: Loan;
  selected: boolean;
  busy: boolean;
  canManage: boolean;
  onDecide: (loan: Loan) => void;
  onStep: (loan: Loan, direction: 'next' | 'back') => void;
  onOpen: (loan: Loan) => void;
}) {
  const { data } = useDesk();
  const item = itemOf(data, loan.assetId);
  const who = partyOf(data, loan);
  const status = loan.status as BoardStatus;
  const title = item?.name ?? 'Item no longer listed';
  const next = canManage ? NEXT_STEP[status] : '';
  const before = status === 'ready' ? 'approved' : status === 'approved' ? 'asked' : null;
  return (
    <article className={cx(CARD, selected && 'inset-ring-3 inset-ring-blue')}>
      <div className="flex items-start gap-2.5">
        <span className="min-w-0 flex-1">
          <button
            type="button"
            onClick={() => onOpen(loan)}
            aria-label={`Details: ${title} for ${who.name}`}
            className="-mx-1 -my-0.5 rounded-lg px-1 py-0.5 text-left text-[17px] leading-tight font-semibold break-words hover:underline"
          >
            {title}
          </button>
          <span className="block text-[15px] break-words text-ink-soft">
            {who.name}
            {item?.tag && who.company && (
              <>
                , <span className="whitespace-nowrap">{item.tag}</span>
              </>
            )}
          </span>
        </span>
        <Avatar name={who.name} size={36} me={who.me} />
      </div>
      <span
        className={cx(
          'text-[15px] leading-[1.3] font-semibold',
          daysLate(loan, data.today) > 0 && 'text-orange-ink',
        )}
      >
        {loanWhen(loan, data.today)}
      </span>
      {next && (
        <div className="flex gap-1.5">
          {before && (
            <IconButton
              label={`Move ${title} for ${who.name} back to ${BOARD_LABEL[before]}`}
              disabled={busy}
              onClick={() => onStep(loan, 'back')}
            >
              <Glyph name="back" className="size-5" weight={2.2} />
            </IconButton>
          )}
          <Button
            look="soft"
            size="sm"
            className="flex-1 px-2.5!"
            busy={busy}
            aria-label={`${next}: ${title} for ${who.name}`}
            onClick={() => (status === 'asked' ? onDecide(loan) : onStep(loan, 'next'))}
          >
            {next}
          </Button>
        </div>
      )}
    </article>
  );
}

function KitCard({ journey }: { journey: Journey }) {
  const { data } = useDesk();
  const kit = kitSummary(journey, data.items);
  const [missing] = kit.missing;
  return (
    <article className={CARD}>
      <div className="flex items-start gap-2.5">
        <span className="min-w-0 flex-1">
          <strong className="block text-[17px] leading-tight font-semibold">Starter kit</strong>
          <span className="block text-[15px] break-words text-ink-soft">{journey.personName}</span>
        </span>
        <Avatar name={journey.personName} size={36} />
      </div>
      <span className="text-[15px] leading-[1.3] font-semibold">
        {shortDay(journey.onDate, data.today)}
        {missing &&
          (kit.missing.length === 1
            ? `, ${missing.toLowerCase()} to choose`
            : `, ${kit.missing.length} things to choose`)}
      </span>
      <Link
        to={`/journeys?journey=${journey.id}`}
        aria-label={`Open ${possessive(journey.personName)} kit`}
        className="flex min-h-11 items-center justify-center rounded-[14px] bg-blue-50 px-2.5 text-[15px] font-bold text-blue-deep hover:bg-blue-100"
      >
        {kit.complete ? 'Hand over' : `Choose ${missing ? missing.toLowerCase() : 'items'}`}
      </Link>
    </article>
  );
}
