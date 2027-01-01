import type { ReactNode } from 'react';
import { useDeskStatus } from './deskContext';
import { Button } from './ui/Button';
import { EmptyState } from './ui/EmptyState';
import { ErrorNotice, Notice } from './ui/Notice';
import { useOnline } from './useOnline';

/** Shows a page once the Desk data is there; before that, a quiet outline or what went wrong. */
export function DeskGate({
  manager = false,
  children,
}: {
  /** The page is for managers and above. */
  manager?: boolean;
  children: ReactNode;
}) {
  const { desk, error, stale, reload } = useDeskStatus();
  const online = useOnline();

  if (!desk) {
    return error ? (
      <div className="flex flex-col gap-4">
        <h1 className="text-[30px] leading-tight font-extrabold tracking-[-0.025em]">
          The Desk could not be loaded
        </h1>
        <ErrorNotice error={error} onRetry={() => void reload()} />
      </div>
    ) : (
      <DeskSkeleton />
    );
  }
  if (manager && !desk.canManage) {
    return (
      <EmptyState title="This page is for managers and above">
        You can see your items on Today and ask for others under Requests.
      </EmptyState>
    );
  }
  return (
    <div className="flex flex-col gap-4 lg:gap-6">
      {(stale || !online) && (
        <Notice
          title={online ? 'This may be out of date' : 'You are offline'}
          action={
            online && (
              <Button look="dark" size="sm" onClick={() => void reload()}>
                Try again
              </Button>
            )
          }
        >
          {online
            ? 'The newest changes could not be loaded.'
            : 'You see what was loaded last. Changes can be saved when you are back online.'}
        </Notice>
      )}
      {children}
    </div>
  );
}

function DeskSkeleton() {
  return (
    <div role="status" className="flex animate-pulse flex-col gap-6">
      <span className="sr-only">Loading</span>
      <span className="h-10 w-3/5 max-w-[420px] rounded-2xl bg-mist" />
      <div className="grid gap-5 xl:grid-cols-2">
        <div className="flex flex-col gap-1 rounded-panel bg-white p-2.5">
          {[0, 1, 2, 3].map((i) => (
            <span key={i} className="flex items-center gap-4 p-4">
              <span className="size-[52px] rounded-full bg-mist" />
              <span className="flex flex-1 flex-col gap-2">
                <span className="h-4 w-2/3 rounded bg-mist" />
                <span className="h-3 w-1/2 rounded bg-canvas" />
              </span>
            </span>
          ))}
        </div>
        <div className="hidden min-h-[380px] rounded-panel bg-mist xl:block" />
      </div>
    </div>
  );
}
