import { useCallback, useEffect, useState, type ReactNode } from 'react';
import { Glyph } from './Glyph';
import { ToastContext, type ToastMessage } from './toastContext';
import { cx } from './cx';

/**
 * One message at a time, above the bottom navigation. Errors stay until they are closed; a message
 * with an action stays longer, and hovering or focusing it stops the clock.
 */
export function ToastProvider({ children }: { children: ReactNode }) {
  const [shown, setShown] = useState<(ToastMessage & { id: number }) | null>(null);
  const [held, setHeld] = useState(false);
  const show = useCallback((message: ToastMessage) => {
    setHeld(false);
    setShown((old) => ({ ...message, id: (old?.id ?? 0) + 1 }));
  }, []);

  useEffect(() => {
    if (!shown || held || shown.tone === 'error') return;
    const timer = setTimeout(() => setShown(null), shown.action ? 9000 : 5000);
    return () => clearTimeout(timer);
  }, [shown, held]);

  const error = shown?.tone === 'error';
  return (
    <ToastContext value={show}>
      {children}
      <div
        // The region exists before the message, or screen readers would miss the first one.
        aria-live={error ? 'assertive' : 'polite'}
        className="pointer-events-none fixed inset-x-3 bottom-[calc(6.25rem+env(safe-area-inset-bottom))] z-50 flex justify-center lg:bottom-8 lg:left-[272px] print:hidden"
      >
        {shown && (
          <div
            key={shown.id}
            onPointerEnter={() => setHeld(true)}
            onPointerLeave={() => setHeld(false)}
            onFocus={() => setHeld(true)}
            onBlur={() => setHeld(false)}
            className={cx(
              'pointer-events-auto flex w-full max-w-[520px] animate-rise items-center gap-3 rounded-[20px] py-2 pr-2 pl-4 text-ink shadow-[0_18px_40px_-12px_rgba(6,12,40,.45)]',
              error ? 'bg-orange-50' : 'bg-green-100',
            )}
          >
            <Glyph name={error ? 'alert' : 'check'} weight={2.2} />
            <span className="min-w-0 flex-1 py-1.5">
              <span className="block font-semibold break-words">{shown.text}</span>
              {shown.detail && <span className="block text-[15px]">{shown.detail}</span>}
            </span>
            {shown.action && (
              <button
                type="button"
                onClick={() => {
                  const { action } = shown;
                  setShown(null);
                  action?.run();
                }}
                className="min-h-11 rounded-[14px] px-3 font-bold underline underline-offset-4 hover:bg-white/60"
              >
                {shown.action.label}
              </button>
            )}
            <button
              type="button"
              aria-label="Close message"
              onClick={() => setShown(null)}
              className="grid size-11 shrink-0 place-items-center rounded-[14px] hover:bg-white/60"
            >
              <Glyph name="close" className="size-[18px]" />
            </button>
          </div>
        )}
      </div>
    </ToastContext>
  );
}
