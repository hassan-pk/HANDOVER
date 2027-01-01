import { addDays } from '../../../lib/dates';
import { useDesk } from '../../../desk/deskContext';
import { itemOf, loanWhen } from '../../../desk/loans';
import { partyOf } from '../../../desk/people';
import {
  daysLate,
  isLate,
  matchesFilter,
  startOfWeek,
  type LoanFilter,
} from '../../../desk/schedule';
import type { DeskData, Loan } from '../../../desk/types';
import { Glyph, ItemArt, Panel, Tag, cx } from '../../../desk/ui';

/** Open loans in the order in which they need attention. */
function groups(data: DeskData, loans: readonly Loan[]): { name: string; loans: Loan[] }[] {
  const { today } = data;
  const sunday = addDays(startOfWeek(today), 6);
  const out = loans
    .filter((l) => l.status === 'out')
    .sort((a, b) => a.dueOn.localeCompare(b.dueOn));
  const starts = (list: Loan[]) => list.sort((a, b) => a.startsOn.localeCompare(b.startsOn));
  return [
    { name: 'Late', loans: out.filter((l) => isLate(l, today)) },
    { name: 'Back today', loans: out.filter((l) => l.dueOn === today) },
    { name: 'Back this week', loans: out.filter((l) => l.dueOn > today && l.dueOn <= sunday) },
    { name: 'Back later', loans: out.filter((l) => l.dueOn > sunday) },
    {
      name: 'Booked',
      loans: starts(loans.filter((l) => l.status === 'approved' || l.status === 'ready')),
    },
    { name: 'Asked for', loans: starts(loans.filter((l) => l.status === 'asked')) },
  ].filter((group) => group.loans.length > 0);
}

/** The same loans as a list: for phones, and for anyone who would rather read than look. */
export function LoanList({
  filter,
  search,
  selected,
  onSelect,
}: {
  filter: LoanFilter;
  search: string;
  selected: string | null;
  onSelect: (loanId: string) => void;
}) {
  const { data } = useDesk();
  const words = search.trim().toLowerCase().split(/\s+/).filter(Boolean);
  const shown = groups(
    data,
    data.loans.filter((loan) => {
      if (loan.status === 'back' || loan.status === 'declined' || loan.status === 'cancelled') {
        return false;
      }
      const item = itemOf(data, loan.assetId);
      const text =
        `${item?.name ?? ''} ${item?.tag ?? ''} ${item?.category ?? ''} ${partyOf(data, loan).name}`.toLowerCase();
      return matchesFilter(loan, filter, data.today) && words.every((word) => text.includes(word));
    }),
  );
  if (shown.length === 0) {
    return (
      <Panel>
        <p className="py-4 text-center text-ink-soft">
          {words.length > 0 ? `No open loan fits “${search.trim()}”.` : 'No loans here.'}
        </p>
      </Panel>
    );
  }
  return (
    <div className="flex flex-col gap-5">
      {shown.map((group) => (
        <section key={group.name} aria-label={`${group.name}, ${group.loans.length}`}>
          <h2 className="mb-2 text-[17px] font-bold">
            {group.name} <span className="font-semibold text-ink-muted">{group.loans.length}</span>
          </h2>
          <ul className="flex list-none flex-col gap-1 rounded-panel bg-white p-2">
            {group.loans.map((loan) => {
              const item = itemOf(data, loan.assetId);
              const late = daysLate(loan, data.today) > 0;
              return (
                <li key={loan.id}>
                  <button
                    type="button"
                    aria-pressed={loan.id === selected}
                    onClick={() => onSelect(loan.id)}
                    className={cx(
                      'flex min-h-16 w-full items-center gap-3 rounded-[20px] px-3 py-2.5 text-left hover:bg-canvas',
                      loan.id === selected && 'bg-blue-50 hover:bg-blue-50',
                    )}
                  >
                    <span className="grid w-12 shrink-0 place-items-center">
                      <ItemArt
                        category={item?.category ?? ''}
                        name={item?.name ?? ''}
                        className="max-h-10 w-full"
                      />
                    </span>
                    <span className="min-w-0 flex-1 leading-snug">
                      <strong className="block font-semibold break-words">
                        {item?.name ?? 'Item no longer listed'}
                      </strong>
                      <span className="block text-[15px] break-words text-ink-soft">
                        {partyOf(data, loan).name}
                      </span>
                      <Tag tone={late ? 'late' : 'calm'} className="mt-1.5 sm:hidden">
                        {loanWhen(loan, data.today)}
                      </Tag>
                    </span>
                    <Tag tone={late ? 'late' : 'calm'} className="max-sm:hidden">
                      {loanWhen(loan, data.today)}
                    </Tag>
                    <Glyph name="next" className="size-5 text-ink-muted sm:hidden" />
                  </button>
                </li>
              );
            })}
          </ul>
        </section>
      ))}
    </div>
  );
}
