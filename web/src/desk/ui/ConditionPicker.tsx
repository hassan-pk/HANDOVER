import { useId } from 'react';
import type { Condition } from '../types';
import { CONDITION_LABEL } from '../../lib/format';
import { CONDITION_COLOR, SCALE } from './condition';

/** One choice out of the six conditions: a real radio group, so the arrow keys work. */
export function ConditionPicker({
  label,
  value,
  onChange,
}: {
  label: string;
  value: Condition | null;
  onChange: (value: Condition) => void;
}) {
  const name = useId();
  return (
    <fieldset className="min-w-0">
      <legend className="mb-2 font-semibold">{label}</legend>
      <div className="grid grid-cols-2 gap-2 min-[420px]:grid-cols-3">
        {[...SCALE].reverse().map((c) => (
          <label
            key={c}
            className="flex min-h-12 cursor-pointer items-center gap-2 rounded-[14px] bg-canvas px-3 text-[15px] font-semibold text-ink has-checked:bg-night has-checked:text-white has-focus-visible:outline-3 has-focus-visible:outline-offset-2 has-focus-visible:outline-orange"
          >
            <input
              type="radio"
              className="sr-only"
              name={name}
              checked={value === c}
              onChange={() => onChange(c)}
            />
            <i
              aria-hidden="true"
              className="size-3.5 shrink-0 rounded-full"
              style={{ background: CONDITION_COLOR[c] }}
            />
            {CONDITION_LABEL[c]}
          </label>
        ))}
      </div>
    </fieldset>
  );
}
