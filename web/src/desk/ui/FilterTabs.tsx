import { cx } from './cx';

export interface FilterTab<T extends string> {
  value: T;
  label: string;
  count?: number;
}

/** Filters over one list: buttons with a pressed state, because they do not open other panels. */
export function FilterTabs<T extends string>({
  label,
  tabs,
  value,
  onChange,
  size = 'md',
  on = 'canvas',
}: {
  /** What the group does, for screen readers: "Show". */
  label: string;
  tabs: readonly FilterTab<T>[];
  value: T;
  onChange: (value: T) => void;
  size?: 'sm' | 'md';
  /** The surface behind it. */
  on?: 'canvas' | 'white';
}) {
  return (
    <div
      role="group"
      aria-label={label}
      // On a phone the row scrolls sideways instead of taking three lines.
      className="-mx-4 flex [scrollbar-width:none] gap-2 overflow-x-auto px-4 py-1 sm:-mx-1 sm:flex-wrap sm:px-1"
    >
      {tabs.map((tab) => {
        const active = tab.value === value;
        return (
          <button
            key={tab.value}
            type="button"
            aria-pressed={active}
            onClick={() => onChange(tab.value)}
            className={cx(
              'inline-flex shrink-0 items-center gap-2.5 font-semibold whitespace-nowrap transition-colors',
              size === 'md'
                ? 'min-h-12 rounded-control px-[18px]'
                : 'min-h-11 rounded-[13px] px-[15px] text-[15px]',
              active
                ? 'bg-night text-white'
                : on === 'white'
                  ? 'bg-mist text-ink hover:bg-blue-50'
                  : 'bg-white text-ink hover:bg-blue-50',
            )}
          >
            {tab.label}
            {tab.count !== undefined && <span className="font-bold">{tab.count}</span>}
          </button>
        );
      })}
    </div>
  );
}
