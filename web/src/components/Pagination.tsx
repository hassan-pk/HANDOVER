import { PAGE_SIZES, pageCount } from '../lib/assetQuery';
import { Button } from './Button';
import { InlineSelect } from './Field';
import { Icon } from './Icon';

/** Footer with "1–25 of 80", page size and previous / next. */
export function Pagination({
  page,
  pageSize,
  total,
  onPage,
  onPageSize,
  extra,
}: {
  page: number;
  pageSize: number;
  total: number;
  onPage: (page: number) => void;
  onPageSize?: (size: number) => void;
  extra?: string;
}) {
  if (total <= 0) return null;
  const pages = pageCount(total, pageSize);
  return (
    <nav
      aria-label="Pagination"
      className="flex flex-wrap items-center justify-between gap-3 border-t border-outline-variant px-5 py-3.5 sm:px-7 text-[15px] text-ink-muted"
    >
      <p aria-live="polite">
        {(page - 1) * pageSize + 1}–{Math.min(page * pageSize, total)} of {total}
        {extra && <> · {extra}</>}
      </p>
      <div className="flex flex-wrap items-center gap-2">
        {onPageSize && (
          <InlineSelect
            label="Rows per page"
            className="max-sm:min-w-[9.5rem]!"
            value={String(pageSize)}
            onChange={(e) => onPageSize(Number(e.target.value))}
          >
            {PAGE_SIZES.map((n) => (
              <option key={n} value={n}>
                {n} per page
              </option>
            ))}
          </InlineSelect>
        )}
        <span className="inline-flex items-center gap-2">
          <Button
            size="sm"
            variant="secondary"
            disabled={page <= 1}
            onClick={() => onPage(page - 1)}
            aria-label="Previous page"
          >
            <Icon name="chevronLeft" className="size-4" />
          </Button>
          <span className="whitespace-nowrap tabular-nums">
            Page {Math.min(page, pages)} of {pages}
          </span>
          <Button
            size="sm"
            variant="secondary"
            disabled={page >= pages}
            onClick={() => onPage(page + 1)}
            aria-label="Next page"
          >
            <Icon name="chevronRight" className="size-4" />
          </Button>
        </span>
      </div>
    </nav>
  );
}
