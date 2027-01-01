import { faceColor, initials, MY_FACE } from '../people';
import { cx } from './cx';

const TEXT: [number, string][] = [
  [80, 'text-[30px]'],
  [60, 'text-[21px]'],
  [50, 'text-[17px]'],
  [44, 'text-[15px]'],
  [0, 'text-[13px]'],
];

/** Initials on a flat colour. Decorative: always print the name next to it. */
export function Avatar({
  name,
  size = 52,
  me = false,
  face,
  className,
}: {
  name: string;
  size?: number;
  /** The signed-in person. */
  me?: boolean;
  /** Overrides the colour, e.g. white on a coloured surface. */
  face?: string;
  className?: string;
}) {
  return (
    <span
      aria-hidden="true"
      className={cx(
        'grid shrink-0 place-items-center rounded-full font-bold text-ink select-none',
        TEXT.find(([from]) => size >= from)?.[1],
        className,
      )}
      style={{ width: size, height: size, background: face ?? (me ? MY_FACE : faceColor(name)) }}
    >
      {initials(name)}
    </span>
  );
}
