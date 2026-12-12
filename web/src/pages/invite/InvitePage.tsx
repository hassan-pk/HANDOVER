import { useParams, useSearchParams } from 'react-router';
import { appLinkConfig } from '../../lib/invite';
import { InviteView } from './InviteView';

/**
 * Public landing page of an invitation email: `/invite/:token` (no sign-in). Shows who invited
 * whom, then gets the invitee into the Android app: open it, or install it and come back.
 */
export default function InvitePage() {
  const { token } = useParams();
  const [params] = useSearchParams();
  return (
    <InviteView
      token={token}
      installRequested={params.get('install') === '1'}
      userAgent={typeof navigator === 'undefined' ? '' : navigator.userAgent}
      origin={window.location.origin}
      config={appLinkConfig}
    />
  );
}
