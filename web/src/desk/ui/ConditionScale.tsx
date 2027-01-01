import type { Condition } from '../types';
import { CONDITION_LABEL } from '../../lib/format';
import { CONDITION_COLOR, SCALE } from './condition';
import { cx } from './cx';

const centre = (c: Condition) => ((SCALE.indexOf(c) + 0.5) / SCALE.length) * 100;

/** Before and after on one scale from unusable to new. */
export function ConditionScale({
  before,
  after,
  on = 'night',
  beforeLabel = 'Went out',
  afterLabel = 'Came back',
}: {
  before: Condition | null;
  after: Condition | null;
  on?: 'night' | 'white';
  beforeLabel?: string;
  afterLabel?: string;
}) {
  const words = [
    before && `${beforeLabel}: ${CONDITION_LABEL[before]}`,
    after && `${afterLabel}: ${CONDITION_LABEL[after]}`,
  ].filter(Boolean);
  const mark = (c: Condition, label: string, top: boolean) => {
    const pos = centre(c);
    // Near the ends the words would leave the panel, so they line up with the edge instead.
    const edge = pos < 20 ? 'items-start' : pos > 80 ? 'items-end' : 'items-center';
    const shift = pos < 20 ? '-17px' : pos > 80 ? 'calc(-100% + 17px)' : '-50%';
    return (
      <span
        className={cx(
          'absolute flex gap-[5px] font-semibold whitespace-nowrap transition-[left] duration-500',
          top ? 'top-0 flex-col' : 'bottom-0 flex-col-reverse',
          edge,
        )}
        style={{ left: `${pos}%`, transform: `translateX(${shift})` }}
      >
        <span>{`${label}: ${CONDITION_LABEL[c]}`}</span>
        <i
          className={cx(
            'size-[34px] rounded-full border-8',
            on === 'night' ? 'border-white' : 'border-ink',
          )}
          style={{ background: CONDITION_COLOR[c] }}
        />
      </span>
    );
  };
  return (
    <div
      role="img"
      aria-label={`Condition from unusable to new. ${words.join('. ') || 'Not recorded'}`}
      className="relative py-[46px]"
    >
      <div className="grid grid-cols-6 gap-1.5">
        {SCALE.map((c) => (
          <span
            key={c}
            className="h-[22px] rounded-full"
            style={{ background: CONDITION_COLOR[c] }}
          />
        ))}
      </div>
      {before && mark(before, beforeLabel, true)}
      {after && mark(after, afterLabel, false)}
    </div>
  );
}
