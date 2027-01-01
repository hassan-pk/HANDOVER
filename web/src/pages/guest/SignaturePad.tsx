import { useId, useRef, type PointerEvent } from 'react';
import { PAD_RATIO, strokePath, type Stroke } from './signature';

const VIEW = 600;

/** Sign with a finger, a pen or the mouse. People who can't use the typed name beside it. */
export function SignaturePad({
  strokes,
  onChange,
  disabled,
  invalid,
  describedBy,
}: {
  strokes: Stroke[];
  onChange: (strokes: Stroke[]) => void;
  disabled: boolean;
  invalid: boolean;
  describedBy?: string | undefined;
}) {
  const drawing = useRef<number | null>(null);
  const hint = useId();

  function point(event: PointerEvent<HTMLDivElement>): [number, number] {
    const box = event.currentTarget.getBoundingClientRect();
    const clamp = (n: number, max: number) => Math.min(Math.max(n, 0), max);
    return [
      clamp((event.clientX - box.left) / box.width, 1),
      clamp((event.clientY - box.top) / box.width, PAD_RATIO),
    ];
  }

  return (
    <div
      role="img"
      aria-label={strokes.length ? 'Your signature' : 'Empty signature field'}
      aria-describedby={[hint, describedBy].filter(Boolean).join(' ')}
      // The finger draws here; scrolling starts beside the field.
      className={`relative w-full touch-none overflow-hidden rounded-[28px] bg-canvas select-none ${
        disabled ? 'opacity-60' : 'cursor-crosshair'
      } ${invalid ? 'outline-3 outline-error-700' : ''}`}
      style={{ aspectRatio: `1 / ${PAD_RATIO}` }}
      onPointerDown={(event) => {
        if (disabled || drawing.current !== null || event.button !== 0) return;
        drawing.current = event.pointerId;
        event.currentTarget.setPointerCapture(event.pointerId);
        onChange([...strokes, [point(event)]]);
      }}
      onPointerMove={(event) => {
        if (event.pointerId !== drawing.current) return;
        const last = strokes[strokes.length - 1];
        if (!last) return;
        onChange([...strokes.slice(0, -1), [...last, point(event)]]);
      }}
      onPointerUp={() => (drawing.current = null)}
      onPointerCancel={() => (drawing.current = null)}
    >
      <span id={hint} className="sr-only">
        If you can’t draw here, type your name instead.
      </span>
      <svg
        viewBox={`0 0 ${VIEW} ${VIEW * PAD_RATIO}`}
        className="pointer-events-none absolute inset-0 size-full"
        aria-hidden="true"
      >
        <path d="M40 216H560" stroke="#8b95b3" strokeWidth="2" />
        {strokes.map((stroke, i) => (
          <path
            key={i}
            d={strokePath(stroke, VIEW)}
            fill="none"
            stroke="#0c1633"
            strokeWidth="5.5"
            strokeLinecap="round"
            strokeLinejoin="round"
          />
        ))}
      </svg>
      {strokes.length === 0 && (
        <span className="pointer-events-none absolute inset-x-0 bottom-3 text-center text-sm text-ink-muted">
          Use your finger or the mouse
        </span>
      )}
    </div>
  );
}
