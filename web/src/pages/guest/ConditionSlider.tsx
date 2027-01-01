import type { CSSProperties } from 'react';
import type { Condition } from '../../desk/types';
import { CONDITION_LABEL } from '../../lib/format';
import { CONDITION_COLOR, SCALE } from '../../desk/ui/condition';
import { CONDITION_TEXT } from './words';

/** The app's condition scale, from unusable to new, as one native slider. */
export function ConditionSlider({
  value,
  onChange,
  disabled,
  describedBy,
}: {
  value: Condition;
  onChange: (condition: Condition) => void;
  disabled: boolean;
  describedBy: string;
}) {
  const index = SCALE.indexOf(value);
  return (
    <div className="rounded-[28px] bg-canvas px-5 pt-5 pb-4 text-center">
      <p className="text-2xl leading-tight font-bold tracking-tight">{CONDITION_LABEL[value]}</p>
      <p className="mt-0.5 text-ink-soft">{CONDITION_TEXT[value]}</p>
      <div className="relative mt-2 h-12">
        <div aria-hidden="true" className="absolute inset-0 flex items-center gap-1.5">
          {SCALE.map((c) => (
            <span
              key={c}
              className="h-3 flex-1 rounded-full"
              style={{ background: CONDITION_COLOR[c] }}
            />
          ))}
        </div>
        <input
          type="range"
          aria-label="Condition"
          aria-valuetext={`${CONDITION_LABEL[value]}: ${CONDITION_TEXT[value]}`}
          aria-describedby={describedBy}
          min={0}
          max={SCALE.length - 1}
          step={1}
          value={index}
          disabled={disabled}
          onChange={(e) => onChange(SCALE[Number(e.target.value)] ?? value)}
          // The thumb travels between the middles of the first and the last segment.
          className="guest-range absolute inset-y-0 left-[calc(8.33%-18px)] w-[calc(83.34%+36px)] cursor-pointer rounded-full"
          style={{ '--thumb': CONDITION_COLOR[value] } as CSSProperties}
        />
      </div>
      <div aria-hidden="true" className="flex justify-between text-sm text-ink-soft">
        <span>Unusable</span>
        <span>New</span>
      </div>
    </div>
  );
}
