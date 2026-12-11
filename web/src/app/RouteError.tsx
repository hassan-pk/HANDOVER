import { isRouteErrorResponse, useRouteError } from 'react-router';
import { FullPageError } from '../components/FullPage';

export function RouteError() {
  const error = useRouteError();
  if (isRouteErrorResponse(error)) {
    return (
      <FullPageError
        error={{ message: `${error.status} ${error.statusText}` }}
        onRetry={() => window.location.reload()}
      />
    );
  }
  // A failed lazy chunk (e.g. after a deploy) is fixed by reloading.
  return <FullPageError error={error} onRetry={() => window.location.reload()} />;
}
