import { friendly } from '../lib/errors';
import { Button } from './Button';
import { Spinner } from './Spinner';
import { Logo } from './Logo';

export function FullPageSpinner({ label = 'Loading' }: { label?: string }) {
  return (
    <div className="flex min-h-screen items-center justify-center text-brand-600">
      <Spinner size="lg" label={label} />
    </div>
  );
}

export function FullPageError({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  const f = friendly(error);
  return (
    <div className="flex min-h-screen flex-col items-center justify-center gap-4 px-6 text-center">
      <Logo />
      <div role="alert">
        <p className="text-lg font-semibold text-ink">{f.title}</p>
        {f.description && <p className="mt-1 text-sm text-ink-muted">{f.description}</p>}
      </div>
      {onRetry && (
        <Button variant="secondary" onClick={onRetry}>
          Try again
        </Button>
      )}
    </div>
  );
}
