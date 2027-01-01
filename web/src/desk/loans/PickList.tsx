import { useId, useState, type ReactNode } from 'react';
import { SearchField, cx } from '../ui';

export interface PickOption {
  id: string;
  title: string;
  sub?: string;
  /** A picture or an avatar. */
  face?: ReactNode;
  /** A short state at the end of the line. */
  tag?: ReactNode;
  /** More words the search should find. */
  words?: string;
}

const SHOWN = 30;

/**
 * Choose one of many: search, then a list of radio buttons. Once chosen it folds down to one line
 * with "Change", so a long form stays short on a phone.
 */
export function PickList({
  label,
  placeholder,
  options,
  value,
  onChange,
  error,
  empty,
}: {
  label: string;
  placeholder: string;
  options: readonly PickOption[];
  value: string | null;
  onChange: (id: string | null) => void;
  error?: string | undefined;
  /** Shown when there is nothing to choose from at all. */
  empty: ReactNode;
}) {
  const name = useId();
  const [search, setSearch] = useState('');
  const chosen = options.find((o) => o.id === value);
  const words = search.trim().toLowerCase().split(/\s+/).filter(Boolean);
  const found = options.filter((o) => {
    const text = `${o.title} ${o.sub ?? ''} ${o.words ?? ''}`.toLowerCase();
    return words.every((word) => text.includes(word));
  });

  // `relative` keeps the hidden radio buttons inside the scrolling list: otherwise focusing one
  // scrolls the whole dialog.
  return (
    <fieldset className="min-w-0" aria-describedby={error ? `${name}-error` : undefined}>
      <legend className="mb-1.5 font-semibold">{label}</legend>
      {chosen ? (
        <div className="flex min-h-16 items-center gap-3 rounded-[18px] bg-blue-50 py-2 pr-2 pl-4">
          {chosen.face}
          <span className="min-w-0 flex-1 leading-snug">
            <strong className="block font-semibold break-words">{chosen.title}</strong>
            {chosen.sub && <span className="text-[15px] text-ink-soft">{chosen.sub}</span>}
          </span>
          <button
            type="button"
            aria-label={`Change ${chosen.title}`}
            onClick={() => onChange(null)}
            className="min-h-11 shrink-0 rounded-[14px] px-3.5 font-bold text-blue-deep hover:bg-blue-100"
          >
            Change
          </button>
        </div>
      ) : options.length === 0 ? (
        <p className="rounded-[18px] bg-canvas px-4 py-3.5 text-ink-soft">{empty}</p>
      ) : (
        <>
          <SearchField
            label={`Search: ${label}`}
            placeholder={placeholder}
            value={search}
            onChange={setSearch}
          />
          <div className="relative mt-2 flex max-h-[276px] flex-col gap-1 overflow-y-auto overscroll-contain rounded-[18px] bg-canvas p-1.5">
            {found.slice(0, SHOWN).map((o) => (
              <label
                key={o.id}
                className="flex min-h-14 shrink-0 cursor-pointer items-center gap-3 rounded-[13px] px-3 py-2 hover:bg-white has-focus-visible:outline-3 has-focus-visible:-outline-offset-2 has-focus-visible:outline-orange"
              >
                {/* A click or the space bar chooses. Arrow keys only move, or the list would fold
                    away at the first press. */}
                <input
                  type="radio"
                  name={name}
                  className="sr-only"
                  checked={false}
                  onChange={() => onChange(o.id)}
                  onKeyDown={(e) => {
                    const step = { ArrowDown: 1, ArrowRight: 1, ArrowUp: -1, ArrowLeft: -1 }[e.key];
                    if (!step) return;
                    e.preventDefault();
                    const all = [
                      ...(e.currentTarget
                        .closest('fieldset')
                        ?.querySelectorAll<HTMLInputElement>('input[type=radio]') ?? []),
                    ];
                    all[(all.indexOf(e.currentTarget) + step + all.length) % all.length]?.focus();
                  }}
                />
                {o.face}
                <span className="min-w-0 flex-1 leading-snug">
                  <span className="block font-semibold break-words">{o.title}</span>
                  {o.sub && <span className="text-[15px] text-ink-soft">{o.sub}</span>}
                </span>
                {o.tag}
              </label>
            ))}
            <p
              role="status"
              className={cx('px-3 text-[15px] text-ink-soft', found.length > 0 ? 'py-1' : 'py-4')}
            >
              {found.length === 0
                ? `Nothing found for “${search.trim()}”.`
                : found.length > SHOWN
                  ? `${found.length - SHOWN} more. Search to find them.`
                  : ''}
            </p>
          </div>
        </>
      )}
      {error && (
        <p id={`${name}-error`} className="mt-1.5 text-[15px] font-semibold text-error-700">
          {error}
        </p>
      )}
    </fieldset>
  );
}
