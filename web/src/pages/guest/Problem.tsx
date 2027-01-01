import { useEffect, useRef } from 'react';
import { buttonLook } from '../../desk/ui/buttonLook';
import type { ProblemKind } from './problemKind';

const TEXT: Record<ProblemKind, { title: string; body: string; retry: boolean }> = {
  invalid: {
    title: 'This link doesn’t work',
    body: 'A newer link may have replaced it, or part of it is missing. Look for a newer message, or ask the person who sent it for a new link.',
    retry: false,
  },
  expired: {
    title: 'This link has expired',
    body: 'Signing links work for 14 days. Ask the person who sent it for a new one. Nothing has been signed.',
    retry: false,
  },
  used: {
    title: 'This link can’t be used any more',
    body: 'It was already signed, or a newer link has replaced it. Look for a newer message, or ask the person who sent it.',
    retry: false,
  },
  busy: {
    title: 'Too many tries',
    body: 'Wait a minute, then try again. Your link still works.',
    retry: true,
  },
  offline: {
    title: 'Can’t reach Handover',
    body: 'Check your internet connection. The page opens by itself once you’re back online.',
    retry: true,
  },
  failed: {
    title: 'That didn’t work',
    body: 'The problem is on our side. Your link still works, so please try again in a moment.',
    retry: true,
  },
};

export function Problem({ kind, onRetry }: { kind: ProblemKind; onRetry: () => void }) {
  const text = TEXT[kind];
  const heading = useRef<HTMLHeadingElement>(null);

  useEffect(() => heading.current?.focus(), [kind]);
  useEffect(() => {
    if (kind !== 'offline') return;
    window.addEventListener('online', onRetry);
    return () => window.removeEventListener('online', onRetry);
  }, [kind, onRetry]);

  return (
    <div className="mx-auto flex w-full max-w-md flex-1 flex-col justify-center gap-4 px-6 pt-8 pb-24 text-center">
      {/* The thread of a handover, cut. */}
      <svg viewBox="0 0 320 110" className="mx-auto mb-4 w-full max-w-80" aria-hidden="true">
        <circle cx="36" cy="58" r="30" fill="#E0A100" />
        <circle cx="284" cy="58" r="30" fill="#1F4BFF" />
        <path
          d="M72 58c26 0 32-22 56-26M248 58c-26 0-30 20-56 26"
          fill="none"
          stroke="#1F4BFF"
          strokeWidth="5"
          strokeLinecap="round"
        />
        <path
          d="M142 22l7 12M163 14v14M178 88l-7-12M157 96V82"
          fill="none"
          stroke="#FF6B3D"
          strokeWidth="5"
          strokeLinecap="round"
        />
      </svg>
      <h1
        ref={heading}
        tabIndex={-1}
        className="text-[32px] leading-[1.08] font-extrabold tracking-tight text-balance outline-none"
      >
        {text.title}
      </h1>
      <p className="text-lg text-pretty text-ink-soft">{text.body}</p>
      {text.retry && (
        <button
          type="button"
          onClick={onRetry}
          className={buttonLook('blue', 'lg', 'mt-3 w-full sm:mx-auto sm:w-auto sm:min-w-56')}
        >
          Try again
        </button>
      )}
    </div>
  );
}
