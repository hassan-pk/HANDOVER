import type { HqData } from '../../desk/types';
import { FilterTabs } from '../../desk/ui/FilterTabs';
import { cx } from '../../desk/ui/cx';
import { accountsFor, noteOf, STEPS, stepOf, stuckDays, type Filter } from './accounts';

const TABS: { value: Filter; label: string }[] = [
  { value: 'all', label: 'All' },
  { value: 'stuck', label: 'Stuck' },
  { value: 'near', label: 'Near a limit' },
];

const EMPTY: Record<Filter, string> = {
  all: 'As soon as a company signs up, it appears here.',
  stuck: 'Nobody is stuck. Every new company did something in the last days.',
  near: 'Nobody is close to the limit of their plan.',
};

/** Each bar reaches the step the company has got to. */
export function Customers({
  data,
  now,
  filter,
  onFilter,
  picked,
  onPick,
}: {
  data: HqData;
  now: number;
  filter: Filter;
  onFilter: (filter: Filter) => void;
  picked: string | null;
  onPick: (organizationId: string) => void;
}) {
  const rows = accountsFor(data, filter, now);
  return (
    <section
      aria-labelledby="hq-customers"
      className="flex min-w-0 flex-[999_1_620px] flex-col gap-[18px] px-[clamp(20px,3vw,44px)] pt-8 pb-10"
    >
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id="hq-customers" className="text-[26px] leading-tight font-bold tracking-[-0.015em]">
          From signup to paying customer
        </h2>
        <FilterTabs
          label="Show"
          tabs={TABS.map((tab) => ({
            ...tab,
            count: accountsFor(data, tab.value, now).length,
          }))}
          value={filter}
          onChange={onFilter}
          size="sm"
          on="white"
        />
      </div>
      <div
        aria-hidden="true"
        className="grid grid-cols-5 text-xs font-semibold text-ink-soft sm:text-sm"
      >
        {STEPS.map((step) => (
          <span key={step}>{step}</span>
        ))}
      </div>
      {rows.length === 0 ? (
        <p className="rounded-[20px] bg-canvas px-5 py-10 text-center text-ink-soft">
          {EMPTY[filter]}
        </p>
      ) : (
        <ul className="flex flex-col gap-1.5">
          {rows.map((a) => {
            const step = stepOf(a);
            const stuck = stuckDays(a, now) > 0;
            const note = noteOf(a, now);
            const on = a.organizationId === picked;
            return (
              <li key={a.organizationId}>
                <button
                  type="button"
                  aria-pressed={on}
                  aria-label={`${a.name}, step ${step} of 5: ${STEPS[step - 1] ?? ''}. ${note}`}
                  onClick={() => onPick(a.organizationId)}
                  className={cx(
                    'relative flex min-h-[60px] w-full items-center justify-between gap-3 overflow-hidden rounded-[20px] bg-canvas px-5 py-2 text-left',
                    step === 5 && 'text-white',
                  )}
                >
                  <span
                    aria-hidden="true"
                    className={cx(
                      'absolute inset-y-0 left-0 rounded-[20px] transition-[width] duration-400',
                      stuck ? 'bg-[#ffb79e]' : step === 5 ? 'bg-blue' : 'bg-[#9db4ff]',
                    )}
                    style={{ width: `${step * 20}%` }}
                  />
                  <strong className="relative min-w-0 truncate text-[17px] font-bold">
                    {a.name}
                  </strong>
                  <span className="relative shrink-0 text-[15px] font-semibold">{note}</span>
                  {on && (
                    <span
                      aria-hidden="true"
                      className="absolute inset-0 rounded-[20px] ring-3 ring-ink ring-inset"
                    />
                  )}
                </button>
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}
