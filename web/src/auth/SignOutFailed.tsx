import { useState } from 'react';
import { Alert } from '../components/Alert';
import { Button } from '../components/Button';
import { friendly } from '../lib/errors';

/**
 * Signing out ends the session on the server. When that fails the person is still signed in, which
 * matters on a shared computer: say so, and offer to forget the session on this device anyway.
 */
export function SignOutFailed({
  error,
  onRetry,
  onLocal,
  onClose,
}: {
  error: unknown;
  onRetry: () => Promise<void>;
  onLocal: () => Promise<void>;
  onClose: () => void;
}) {
  const [busy, setBusy] = useState(false);
  const run = (action: () => Promise<void>) => {
    setBusy(true);
    void action().finally(() => setBusy(false));
  };
  const reason = friendly(error);
  return (
    <div className="fixed inset-x-4 bottom-4 z-50 mx-auto max-w-lg shadow-lg">
      <Alert tone="error" title="You’re still signed in">
        <p>
          {reason.title} {reason.description}
        </p>
        <div className="mt-3 flex flex-wrap gap-2">
          <Button size="sm" loading={busy} onClick={() => run(onRetry)}>
            Try again
          </Button>
          <Button size="sm" variant="secondary" disabled={busy} onClick={() => run(onLocal)}>
            Sign out on this device only
          </Button>
          <Button size="sm" variant="ghost" onClick={onClose}>
            Stay signed in
          </Button>
        </div>
      </Alert>
    </div>
  );
}
