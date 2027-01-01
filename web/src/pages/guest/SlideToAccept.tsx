import { useRef, useState, type PointerEvent } from 'react';

const THUMB = 64;
const PAD = 6;

/**
 * Slide to accept, as in the app: harder to do by accident than a tap. The text button below does
 * the same for the keyboard, screen readers, and anyone who can't or doesn't want to slide.
 */
export function SlideToAccept({
  label,
  buttonLabel,
  ready,
  busy,
  onAccept,
}: {
  label: string;
  buttonLabel: string;
  /** False while something is missing; accepting then points to it. */
  ready: boolean;
  busy: boolean;
  onAccept: () => void;
}) {
  const track = useRef<HTMLDivElement>(null);
  const start = useRef<number | null>(null);
  const [x, setX] = useState(0);
  const [dragging, setDragging] = useState(false);

  const room = () => Math.max((track.current?.clientWidth ?? 0) - THUMB - 2 * PAD, 1);

  function end(event: PointerEvent, cancelled: boolean) {
    if (start.current === null) return;
    const moved = Math.min(Math.max(event.clientX - start.current, 0), room());
    start.current = null;
    setDragging(false);
    setX(0);
    if (!cancelled && moved >= room() * 0.85) onAccept();
  }

  return (
    <div>
      <div
        ref={track}
        aria-hidden="true"
        className={`relative flex h-19 touch-pan-y items-center overflow-hidden rounded-[26px] select-none ${
          ready || busy ? 'bg-blue text-white' : 'bg-mist text-ink-muted'
        }`}
      >
        <span
          className={`w-full text-center text-lg font-semibold ${busy ? 'pr-20 pl-5' : 'pr-5 pl-20'}`}
          style={{ opacity: busy ? 1 : 1 - Math.min(x / 160, 0.9) }}
        >
          {busy ? 'Putting it on record…' : label}
        </span>
        <span
          className={`absolute top-1.5 grid h-16 cursor-grab place-items-center rounded-[21px] bg-white text-blue shadow-sm active:cursor-grabbing ${
            dragging ? '' : 'transition-[left] duration-300'
          }`}
          style={{ width: THUMB, left: busy ? `calc(100% - ${THUMB + PAD}px)` : PAD + x }}
          onPointerDown={(event) => {
            if (busy || event.button !== 0) return;
            start.current = event.clientX;
            setDragging(true);
            event.currentTarget.setPointerCapture(event.pointerId);
          }}
          onPointerMove={(event) => {
            if (start.current === null) return;
            setX(Math.min(Math.max(event.clientX - start.current, 0), room()));
          }}
          onPointerUp={(event) => end(event, false)}
          onPointerCancel={(event) => end(event, true)}
        >
          {busy ? (
            <span className="size-6 animate-spin rounded-full border-3 border-blue-100 border-t-blue" />
          ) : (
            <svg
              viewBox="0 0 24 24"
              className="size-7"
              fill="none"
              stroke="currentColor"
              strokeWidth="2.4"
              strokeLinecap="round"
              strokeLinejoin="round"
            >
              <path d="M9 5l7 7-7 7" />
            </svg>
          )}
        </span>
      </div>
      <button
        type="button"
        disabled={busy}
        onClick={onAccept}
        className="mt-1 min-h-12 w-full rounded-2xl font-semibold text-blue disabled:text-ink-muted"
      >
        {buttonLabel}
      </button>
    </div>
  );
}
