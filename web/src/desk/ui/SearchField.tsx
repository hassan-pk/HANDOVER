import type { InputHTMLAttributes, Ref } from 'react';
import { Glyph } from './Glyph';
import { cx } from './cx';

export function SearchField({
  label,
  value,
  onChange,
  className,
  ref,
  ...rest
}: {
  /** Read out instead of a visible label. */
  label: string;
  value: string;
  onChange: (value: string) => void;
  className?: string;
  ref?: Ref<HTMLInputElement>;
} & Omit<InputHTMLAttributes<HTMLInputElement>, 'onChange' | 'value' | 'type' | 'className'>) {
  return (
    <div
      className={cx(
        'flex min-h-12 items-center gap-2.5 rounded-control border border-line-strong bg-white pl-4 text-ink',
        'focus-within:border-blue focus-within:ring-2 focus-within:ring-blue/30',
        className,
      )}
    >
      <Glyph name="search" className="size-5 text-ink-muted" weight={2} />
      <input
        ref={ref}
        type="search"
        aria-label={label}
        autoComplete="off"
        value={value}
        onChange={(e) => onChange(e.target.value)}
        className="h-[46px] w-full min-w-0 bg-transparent pr-4 outline-none placeholder:text-ink-muted"
        {...rest}
      />
      {value && (
        <button
          type="button"
          aria-label="Clear search"
          onClick={() => onChange('')}
          className="mr-1 grid size-10 shrink-0 place-items-center rounded-xl text-ink-muted hover:bg-mist"
        >
          <Glyph name="close" className="size-4" weight={2.4} />
        </button>
      )}
    </div>
  );
}
