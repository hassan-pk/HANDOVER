import { useLayoutEffect, useRef, type ReactNode } from 'react';
import './table.css';

export const TH =
  'px-4 py-3 font-medium whitespace-nowrap first:pl-5 last:pr-5 sm:first:pl-7 sm:last:pr-7';
export const TD = 'px-4 py-3.5 first:pl-5 last:pr-5 sm:first:pl-7 sm:last:pr-7';

/**
 * A table with rows divided by thin lines. Where there is less room than 48rem each row becomes a block of its own, with
 * the column names in front of the values (table.css); nobody has to scroll sideways for the button at the end.
 */
export function Table({
  caption,
  head,
  children,
  minWidth = '44rem',
  dimmed = false,
}: {
  caption: string;
  head: ReactNode;
  children: ReactNode;
  minWidth?: string;
  dimmed?: boolean;
}) {
  const ref = useRef<HTMLTableElement>(null);
  // The names come from the header, so a page writes each of them once. After every render,
  // because rows come and go.
  useLayoutEffect(() => {
    const table = ref.current;
    if (!table) return;
    const names = Array.from(table.tHead?.rows[0]?.cells ?? [], (cell) =>
      cell.querySelector('.sr-only, input') ? '' : cell.textContent.trim(),
    );
    for (const row of table.tBodies[0]?.rows ?? []) {
      for (const cell of row.cells) cell.dataset.label = names[cell.cellIndex] ?? '';
    }
  });
  return (
    // `relative` keeps hidden labels inside the scrolling area; they would widen the page.
    <div className="@container relative overflow-x-auto pb-2">
      <table
        ref={ref}
        className="stacked-table w-full text-left text-[15px]"
        style={{ '--table-min': minWidth } as React.CSSProperties}
      >
        <caption className="sr-only">{caption}</caption>
        <thead className="text-sm text-ink-muted">
          <tr>{head}</tr>
        </thead>
        <tbody className={dimmed ? 'opacity-60' : undefined}>{children}</tbody>
      </table>
    </div>
  );
}
