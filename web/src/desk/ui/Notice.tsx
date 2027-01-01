import type { ReactNode } from 'react';
import { friendly } from '../../lib/errors';
import { Button } from './Button';
import { Glyph } from './Glyph';
import { cx } from './cx';

/** A line of information inside a page: offline, could not load, and so on. */
export function Notice({
  tone = 'info',
  title,
  children,
  action,
}: {
  tone?: 'info' | 'error';
  title: ReactNode;
  children?: ReactNode;
  action?: ReactNode;
}) {
  return (
    <div
      role={tone === 'error' ? 'alert' : 'status'}
      className={cx(
        'flex flex-wrap items-center gap-x-4 gap-y-3 rounded-[20px] px-5 py-3.5 text-ink',
        tone === 'error' ? 'bg-orange-50' : 'bg-yellow-100',
      )}
    >
      <Glyph name={tone === 'error' ? 'alert' : 'offline'} />
      <div className="min-w-0 flex-[1_1_220px]">
        <strong className="font-semibold">{title}</strong>
        {children && <div className="text-[15px]">{children}</div>}
      </div>
      {action}
    </div>
  );
}

export function ErrorNotice({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  const f = friendly(error);
  return (
    <Notice
      tone="error"
      title={f.title}
      action={
        onRetry && (
          <Button look="dark" size="sm" onClick={onRetry}>
            Try again
          </Button>
        )
      }
    >
      {f.description}
    </Notice>
  );
}
