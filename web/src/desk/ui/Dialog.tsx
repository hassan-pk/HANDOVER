import { useEffect, useId, useRef, type ReactNode } from 'react';
import { Glyph } from './Glyph';
import { cx } from './cx';

/**
 * Where the focus starts: on a field marked `data-autofocus`, with a mouse on the first field, and
 * otherwise on the title. On a phone the keyboard would hide half of a form nobody has read yet.
 */
function firstStop(dialog: HTMLElement): HTMLElement | null {
  const fine =
    typeof window.matchMedia !== 'function' || window.matchMedia('(pointer: fine)').matches;
  return (
    dialog.querySelector<HTMLElement>('[data-autofocus]') ??
    (fine
      ? dialog.querySelector<HTMLElement>('input:not([type=radio]), textarea, select')
      : null) ??
    dialog.querySelector<HTMLElement>('h2')
  );
}

/**
 * A modal on the native <dialog>: the browser keeps the focus inside, makes the page behind it
 * inert and gives the focus back. On a phone it is a sheet from the bottom edge.
 * `side="right"` is a tall sheet at the edge on larger screens, for longer forms.
 * The content is unmounted while closed, so a form starts fresh each time it opens.
 */
export function Dialog({
  open,
  onClose,
  title,
  description,
  children,
  footer,
  onSubmit,
  side = 'center',
  locked = false,
}: {
  open: boolean;
  onClose: () => void;
  title: ReactNode;
  description?: ReactNode;
  children?: ReactNode;
  /** The buttons. They stay visible while the content scrolls. */
  footer?: ReactNode;
  /** Makes the dialog a form: Enter submits, and the footer needs a `type="submit"` button. */
  onSubmit?: () => void;
  side?: 'center' | 'right';
  /** While something is being saved: Escape and the cross do nothing. */
  locked?: boolean;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const bodyId = useId();

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog || !open) return;
    // jsdom has no showModal.
    if (typeof dialog.showModal === 'function') dialog.showModal();
    else dialog.setAttribute('open', '');
    firstStop(dialog)?.focus();
    const { overflow } = document.body.style;
    document.body.style.overflow = 'hidden';
    return () => {
      document.body.style.overflow = overflow;
      if (typeof dialog.close === 'function') dialog.close();
      else dialog.removeAttribute('open');
    };
  }, [open]);

  const inner = (
    <>
      <div className="flex items-start justify-between gap-4 px-5 pt-5 sm:px-7 sm:pt-7">
        <div className="min-w-0">
          <h2
            id={titleId}
            tabIndex={-1}
            className="outline-none text-2xl leading-tight font-bold tracking-[-0.02em] text-balance break-words"
          >
            {title}
          </h2>
          {description && (
            <p id={bodyId} className="mt-1.5 text-ink-soft">
              {description}
            </p>
          )}
        </div>
        <button
          type="button"
          aria-label="Close"
          disabled={locked}
          onClick={onClose}
          className="-mt-1 -mr-2 grid size-11 shrink-0 place-items-center rounded-[14px] text-ink-soft hover:bg-mist"
        >
          <Glyph name="close" />
        </button>
      </div>
      {/* `relative`: a hidden radio inside would otherwise scroll the whole dialog. */}
      <div className="relative flex min-h-0 flex-1 flex-col gap-5 overflow-y-auto overscroll-contain px-5 py-5 *:shrink-0 sm:px-7">
        {children}
      </div>
      {footer && (
        <div className="flex flex-wrap gap-2.5 border-t border-line px-5 pt-4 pb-[max(1.25rem,env(safe-area-inset-bottom))] *:max-sm:flex-1 sm:px-7 sm:pb-6">
          {footer}
        </div>
      )}
    </>
  );

  return (
    <dialog
      ref={ref}
      aria-labelledby={titleId}
      aria-describedby={description ? bodyId : undefined}
      onCancel={(e) => {
        e.preventDefault();
        if (!locked) onClose();
      }}
      onMouseDown={(e) => {
        // Only the backdrop itself: a drag that starts inside the sheet must not close it.
        if (e.target === ref.current && !locked) onClose();
      }}
      className={cx(
        'bg-white p-0 text-ink shadow-2xl backdrop:bg-night/55',
        open && 'flex animate-rise flex-col',
        'fixed inset-x-0 top-auto bottom-0 m-0 max-h-[92dvh] w-full max-w-none rounded-t-[28px]',
        side === 'center'
          ? 'sm:inset-0 sm:m-auto sm:h-fit sm:max-h-[min(860px,92dvh)] sm:w-[min(560px,calc(100vw-3rem))] sm:rounded-[28px]'
          : 'sm:inset-y-0 sm:right-0 sm:left-auto sm:h-dvh sm:max-h-none sm:w-[520px] sm:rounded-none sm:rounded-l-[28px]',
      )}
    >
      {open &&
        (onSubmit ? (
          <form
            className="flex min-h-0 flex-1 flex-col"
            noValidate
            onSubmit={(e) => {
              e.preventDefault();
              onSubmit();
            }}
          >
            {inner}
          </form>
        ) : (
          inner
        ))}
    </dialog>
  );
}
