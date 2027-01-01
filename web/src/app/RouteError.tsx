import { isRouteErrorResponse, useRouteError } from 'react-router';
import { FullPageError } from '../components/FullPage';
import { ErrorNotice } from '../desk/ui';

const reload = () => window.location.reload();

/** `inside` the shell only the page is replaced, so the person can go somewhere else. */
export function RouteError({ inside = false }: { inside?: boolean }) {
  const cause = useRouteError();
  const error = isRouteErrorResponse(cause)
    ? { message: `${cause.status} ${cause.statusText}` }
    : cause;
  // A failed lazy chunk (e.g. after a deploy) is fixed by reloading.
  return inside ? (
    <ErrorNotice error={error} onRetry={reload} />
  ) : (
    <FullPageError error={error} onRetry={reload} />
  );
}
