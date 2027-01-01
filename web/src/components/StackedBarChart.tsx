import { useEffect, useId, useRef, useState } from 'react';
import { MOVE_SERIES, type ChartBar } from '../lib/analytics';

const HEIGHT = 240;
const PAD = { top: 12, right: 12, bottom: 28, left: 36 };

/**
 * Hand-rolled stacked bar chart (no chart library). Accessible: the SVG has a title and summary,
 * every bar is focusable with a full text label, a legend names each colour and the caller renders
 * the same numbers as a table.
 */
export function StackedBarChart({
  bars,
  max,
  ticks,
  title,
}: {
  bars: ChartBar[];
  max: number;
  ticks: number[];
  title: string;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(720);
  const [active, setActive] = useState<number | null>(null);
  const titleId = useId();
  const descId = useId();

  useEffect(() => {
    const el = ref.current;
    if (!el || typeof ResizeObserver === 'undefined') return;
    const observer = new ResizeObserver(([entry]) => {
      if (entry) setWidth(Math.max(280, Math.floor(entry.contentRect.width)));
    });
    observer.observe(el);
    return () => observer.disconnect();
  }, []);

  const plotW = width - PAD.left - PAD.right;
  const plotH = HEIGHT - PAD.top - PAD.bottom;
  const slot = bars.length > 0 ? plotW / bars.length : plotW;
  const barW = Math.max(2, Math.min(48, slot * 0.7));
  const y = (v: number) => PAD.top + plotH - (v / max) * plotH;
  const labelEvery = Math.max(1, Math.ceil(bars.length / Math.max(1, Math.floor(plotW / 90))));
  const total = bars.reduce((sum, b) => sum + b.total, 0);
  const activeBar = active === null ? null : bars[active];

  return (
    <div>
      <ul className="mb-3 flex flex-wrap gap-4 text-[15px] text-ink" aria-label="Legend">
        {MOVE_SERIES.map((s) => (
          <li key={s.key} className="inline-flex items-center gap-2">
            <span
              className="size-3 rounded-sm"
              style={{ background: s.color }}
              aria-hidden="true"
            />
            {s.label}
          </li>
        ))}
      </ul>
      <div ref={ref} className="relative w-full">
        <svg
          width={width}
          height={HEIGHT}
          role="group"
          aria-labelledby={titleId}
          aria-describedby={descId}
          className="block max-w-full overflow-visible"
          onMouseLeave={() => setActive(null)}
        >
          <title id={titleId}>{title}</title>
          <desc id={descId}>
            {`${bars.length} periods, ${total} completed handovers in total. Use Tab to move between periods, or open the data table below.`}
          </desc>
          {ticks.map((t) => (
            <g key={t} aria-hidden="true">
              <line
                x1={PAD.left}
                x2={width - PAD.right}
                y1={y(t)}
                y2={y(t)}
                stroke="#DFE3EE"
                strokeWidth={1}
              />
              <text
                x={PAD.left - 6}
                y={y(t)}
                dy="0.32em"
                textAnchor="end"
                fontSize={11}
                fill="#56617F"
              >
                {Number.isInteger(t) ? t : ''}
              </text>
            </g>
          ))}
          {bars.map((bar, i) => {
            const cx = PAD.left + slot * i + slot / 2;
            const x = cx - barW / 2;
            const visible = bar.segments.filter((s) => s.value > 0);
            const label = `${bar.label}: ${bar.segments
              .map(
                (s) =>
                  `${s.value} ${MOVE_SERIES.find((m) => m.key === s.key)?.label.toLowerCase() ?? s.key}`,
              )
              .join(', ')}`;
            return (
              <g
                key={bar.bucketStart}
                tabIndex={0}
                role="img"
                aria-label={label}
                onMouseEnter={() => setActive(i)}
                onFocus={() => setActive(i)}
                onBlur={() => setActive(null)}
                className="outline-none focus-visible:[&>rect.hit]:stroke-brand-600"
              >
                <rect
                  className="hit"
                  x={PAD.left + slot * i}
                  y={PAD.top}
                  width={slot}
                  height={plotH}
                  fill={active === i ? 'rgba(12,22,51,0.05)' : 'transparent'}
                  strokeWidth={2}
                />
                {visible.map((s, j) => {
                  const top = y(s.y1);
                  const bottom = y(s.y0);
                  // 2px surface gap between stacked segments.
                  const h = Math.max(0, bottom - top - (j < visible.length - 1 ? 2 : 0));
                  const color = MOVE_SERIES.find((m) => m.key === s.key)?.color ?? '#999';
                  const isTop = j === visible.length - 1;
                  return (
                    <path
                      key={s.key}
                      d={roundedTopRect(x, top, barW, h, isTop ? Math.min(4, barW / 2, h) : 0)}
                      fill={color}
                    />
                  );
                })}
                {i % labelEvery === 0 && (
                  <text
                    x={cx}
                    y={HEIGHT - PAD.bottom + 16}
                    textAnchor="middle"
                    fontSize={11}
                    fill="#56617F"
                    aria-hidden="true"
                  >
                    {bar.label.replace(/^Week of /, '')}
                  </text>
                )}
              </g>
            );
          })}
          <line
            x1={PAD.left}
            x2={width - PAD.right}
            y1={y(0)}
            y2={y(0)}
            stroke="#B9C1D6"
            aria-hidden="true"
          />
        </svg>
        {activeBar && active !== null && (
          <div
            className="pointer-events-none absolute z-10 rounded-lg border border-outline-variant bg-surface px-3 py-2 text-sm shadow-lg"
            style={{
              left: Math.min(width - 170, Math.max(0, PAD.left + slot * active + slot / 2 - 80)),
              top: 0,
            }}
            aria-hidden="true"
          >
            <p className="font-semibold text-ink">{activeBar.label}</p>
            {[...activeBar.segments].reverse().map((s) => {
              const meta = MOVE_SERIES.find((m) => m.key === s.key);
              return (
                <p key={s.key} className="flex items-center gap-2 text-ink">
                  <span className="size-2 rounded-sm" style={{ background: meta?.color }} />
                  {meta?.label}
                  <span className="ml-auto pl-3 tabular-nums">{s.value}</span>
                </p>
              );
            })}
            <p className="mt-1 border-t border-outline-variant pt-1 text-ink-muted">
              Total <span className="float-right tabular-nums">{activeBar.total}</span>
            </p>
          </div>
        )}
      </div>
    </div>
  );
}

/** A rectangle whose top corners are rounded by r (the data end); the baseline stays square. */
function roundedTopRect(x: number, y: number, w: number, h: number, r: number): string {
  if (h <= 0) return '';
  if (r <= 0) return `M${x},${y}h${w}v${h}h${-w}z`;
  return `M${x},${y + h}V${y + r}Q${x},${y} ${x + r},${y}H${x + w - r}Q${x + w},${y} ${x + w},${y + r}V${y + h}z`;
}
