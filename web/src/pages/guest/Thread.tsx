import type { GuestView } from '../../desk/types';
import { ItemArt } from '../../desk/ui/ItemArt';
import { initials } from './words';

export function ItemTile({ view, className }: { view: GuestView; className: string }) {
  return (
    <span className={`grid place-items-center rounded-[22px] bg-blue-100 ${className}`}>
      <ItemArt category={view.category} name={view.itemName} className="size-[68%]" />
    </span>
  );
}

function Face({ name, role, tone }: { name: string; role: string; tone: string }) {
  return (
    <span className="relative z-10 flex w-28 flex-col items-center gap-2 text-center">
      <span
        className={`grid size-16 place-items-center rounded-full text-xl font-bold lg:size-20 lg:text-2xl ${tone}`}
      >
        {initials(name)}
      </span>
      <span className="w-full text-sm leading-tight font-semibold text-balance break-words">
        {name}
        {role && <span className="block font-normal opacity-80">{role}</span>}
      </span>
    </span>
  );
}

/**
 * Who gives the item to whom, as in the app: two people and the item on the thread between them.
 * Once it is on record the item has arrived.
 */
export function Thread({ view, arrived = false }: { view: GuestView; arrived?: boolean }) {
  const lender = { name: view.lenderName, role: '' };
  const borrower = { name: view.borrowerName, role: 'You' };
  const [from, to] = view.kind === 'out' ? [lender, borrower] : [borrower, lender];
  return (
    <div className="relative flex items-start justify-between">
      <p className="sr-only">
        {view.itemName} goes from {from.name} to {to.name}.
      </p>
      <svg
        viewBox="0 0 300 80"
        preserveAspectRatio="none"
        className="absolute top-0 right-14 left-14 h-16 w-[calc(100%-7rem)] lg:h-20"
        aria-hidden="true"
      >
        <path
          d="M0 40C80 40 90 14 150 14S220 40 300 40"
          fill="none"
          stroke="currentColor"
          strokeWidth="4"
          vectorEffect="non-scaling-stroke"
        />
      </svg>
      <div aria-hidden="true" className="contents">
        <Face {...from} tone="bg-yellow text-ink" />
        {arrived ? (
          <span className="absolute top-6 right-[72px] z-20 lg:top-9 lg:right-20">
            <ItemTile
              view={view}
              className="guest-arrive size-12 rounded-[16px]! border-3 border-white [--from:-160px]"
            />
          </span>
        ) : (
          <ItemTile
            view={view}
            className="guest-arrive absolute left-1/2 z-10 -ml-9 size-[72px] lg:-ml-12 lg:size-24"
          />
        )}
        <Face {...to} tone="bg-white text-blue-deep" />
      </div>
    </div>
  );
}
