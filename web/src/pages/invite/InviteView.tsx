import { useEffect, useState, type ReactNode } from 'react';
import { useInvitationPreview } from '../../data/invitations';
import { ROLE_LABEL } from '../../lib/roles';
import { formatDateTime } from '../../lib/format';
import {
  androidIntentUrl,
  appSchemeLink,
  downloadLink,
  invitePageUrl,
  isAndroid,
  isPlayStoreLink,
  isValidInviteToken,
  type AppLinkConfig,
} from '../../lib/invite';
import { Logo } from '../../components/Logo';
import { Spinner } from '../../components/Spinner';
import { Button } from '../../components/Button';
import { ErrorAlert } from '../../components/Alert';
import { QrImage } from '../../components/QrImage';

/**
 * The invitation landing page's content: who invited whom, then how to get into the Android app
 * (open it, or install it and come back). Device and configuration are passed in for testing.
 */
export function InviteView({
  token,
  installRequested,
  userAgent,
  origin,
  config,
}: {
  token: string | undefined;
  installRequested: boolean;
  userAgent: string;
  origin: string;
  config: AppLinkConfig;
}) {
  const preview = useInvitationPreview(token);
  const [showInstall, setShowInstall] = useState(installRequested);
  useNoIndex();

  if (!isValidInviteToken(token)) return <Problem status="invalid" />;
  if (preview.isPending) {
    return (
      <Shell>
        <div className="flex justify-center py-16 text-brand-600">
          <Spinner size="lg" label="Loading your invitation" />
        </div>
      </Shell>
    );
  }
  if (preview.isError) {
    return (
      <Shell>
        <div className="space-y-4">
          <ErrorAlert error={preview.error} />
          <Button variant="secondary" onClick={() => void preview.refetch()}>
            Try again
          </Button>
        </div>
      </Shell>
    );
  }

  const data = preview.data;
  if (data.status !== 'pending') {
    return <Problem status={data.status} android={isAndroid(userAgent)} token={token} />;
  }

  const android = isAndroid(userAgent);
  const pageUrl = invitePageUrl(origin, token);
  const intent = androidIntentUrl(token, config.androidPackage, `${pageUrl}?install=1`);
  const role = ROLE_LABEL[data.role];

  return (
    <Shell>
      <p className="text-sm font-medium text-brand-700">Invitation</p>
      <h1 className="mt-1 text-2xl font-semibold tracking-tight text-ink">
        You’re invited to join {data.organization_name}
      </h1>
      <p className="mt-3 text-base text-ink">
        {data.invited_by_name ? (
          <>
            {data.invited_by_name} invited{' '}
            {data.email_masked ? <strong>{data.email_masked}</strong> : 'you'} to join as{' '}
          </>
        ) : (
          'You’ve been invited to join as '
        )}
        {articleFor(role)} <strong>{role}</strong>.
      </p>
      <p className="mt-1 text-sm text-ink-muted">
        The invitation expires {formatDateTime(data.expires_at)}.
      </p>
      {data.email_confirmation_required && (
        <p className="mt-3 rounded-lg bg-brand-50 px-4 py-3 text-sm text-ink">
          Because this link was shared with you directly, the app asks you to confirm{' '}
          {data.email_masked ? <strong>{data.email_masked}</strong> : 'your email address'} before
          you join. Keep that inbox at hand.
        </p>
      )}

      <div className="mt-8">
        {android ? (
          showInstall ? (
            <InstallSteps token={token} intent={intent} config={config} />
          ) : (
            <div className="space-y-4">
              <a href={intent} className={bigButton}>
                Open in Handover app
              </a>
              <p className="text-center text-sm text-ink-muted">
                Don’t have the app yet?{' '}
                <button
                  type="button"
                  className="font-medium text-brand-700 underline underline-offset-2"
                  onClick={() => setShowInstall(true)}
                >
                  Install it first
                </button>
              </p>
            </div>
          )
        ) : (
          <OtherDevice pageUrl={pageUrl} />
        )}
      </div>
    </Shell>
  );
}

const bigButton =
  'flex h-14 w-full items-center justify-center rounded-xl bg-brand-700 px-6 text-lg font-semibold text-white shadow-sm hover:bg-[#22549f] focus-visible:outline-2 focus-visible:outline-offset-2';

function InstallSteps({
  token,
  intent,
  config,
}: {
  token: string;
  intent: string;
  config: AppLinkConfig;
}) {
  const play = isPlayStoreLink(config.downloadUrl);
  return (
    <ol className="space-y-6">
      <Step n={1} title="Download the app">
        <a
          href={downloadLink(config.downloadUrl, token)}
          className={bigButton}
          {...(play ? {} : { download: true })}
        >
          Download the app
        </a>
        <p className="mt-2 text-sm text-ink-muted">
          {play
            ? 'Install Handover from Google Play, then come back to this page.'
            : 'Open the downloaded file to install it. If your phone asks, allow your browser to install apps (Settings › Install unknown apps), then come back to this page.'}
        </p>
      </Step>
      <Step n={2} title="Accept the invitation">
        <a href={intent} className={bigButton}>
          Accept invitation
        </a>
        <p className="mt-2 text-sm text-ink-muted">
          The app opens with your invitation and takes you through the rest.
        </p>
        <p className="mt-2 text-xs text-ink-muted">
          Using a test build of the app?{' '}
          <a className="text-brand-700 underline" href={appSchemeLink(token)}>
            Open it with this link
          </a>
          .
        </p>
      </Step>
    </ol>
  );
}

function Step({ n, title, children }: { n: number; title: string; children: ReactNode }) {
  return (
    <li className="rounded-xl border border-outline-variant bg-surface p-4">
      <p className="mb-3 flex items-center gap-2 text-base font-semibold text-ink">
        <span className="flex size-7 items-center justify-center rounded-full bg-brand-50 text-sm text-brand-700">
          {n}
        </span>
        {title}
      </p>
      {children}
    </li>
  );
}

function OtherDevice({ pageUrl }: { pageUrl: string }) {
  const [copied, setCopied] = useState(false);
  return (
    <div className="rounded-xl border border-outline-variant bg-surface p-5">
      <p className="font-semibold text-ink">Open this invitation on your Android phone</p>
      <p className="mt-1 text-sm text-ink-muted">
        Handover is an Android app for now. Scan the code with your phone’s camera, or open the link
        from the email on your phone.
      </p>
      <div className="mt-4 flex justify-center">
        <QrImage payload={pageUrl} alt="QR code of this invitation" className="size-44" />
      </div>
      <div className="mt-4 flex gap-2">
        <input
          readOnly
          aria-label="Invitation link"
          value={pageUrl}
          onFocus={(e) => e.target.select()}
          className="h-10 min-w-0 flex-1 rounded-lg border border-outline bg-surface-variant px-3 font-mono text-xs text-ink"
        />
        <Button
          variant="secondary"
          onClick={() => {
            navigator.clipboard.writeText(pageUrl).then(
              () => setCopied(true),
              () => setCopied(false),
            );
          }}
        >
          {copied ? 'Copied' : 'Copy'}
        </Button>
      </div>
    </div>
  );
}

const PROBLEMS: Record<
  'invalid' | 'expired' | 'accepted' | 'revoked',
  { title: string; message: string }
> = {
  invalid: {
    title: 'This invitation link isn’t valid',
    message:
      'Check that you opened the whole link from the email, or ask the person who invited you to send a new invitation.',
  },
  expired: {
    title: 'This invitation has expired',
    message: 'Invitations are valid for 7 days. Ask the person who invited you to send it again.',
  },
  accepted: {
    title: 'This invitation has already been used',
    message: 'If it was you, open the Handover app and sign in with your email and password.',
  },
  revoked: {
    title: 'This invitation was withdrawn',
    message: 'Ask the person who invited you if you should still join.',
  },
};

function Problem({
  status,
  android = false,
  token,
}: {
  status: keyof typeof PROBLEMS;
  android?: boolean;
  token?: string;
}) {
  const p = PROBLEMS[status];
  return (
    <Shell>
      <h1 className="text-2xl font-semibold tracking-tight text-ink">{p.title}</h1>
      <p className="mt-3 text-base text-ink-muted">{p.message}</p>
      {status === 'accepted' && android && token && (
        <a href={appSchemeLink(token)} className={`${bigButton} mt-8`}>
          Open Handover
        </a>
      )}
    </Shell>
  );
}

function Shell({ children }: { children: ReactNode }) {
  return (
    <div className="min-h-screen bg-canvas">
      <main className="mx-auto flex w-full max-w-md flex-col px-5 py-8 sm:py-14">
        <div className="mb-8">
          <Logo />
        </div>
        {children}
      </main>
    </div>
  );
}

function articleFor(word: string): string {
  return /^[AEIOU]/i.test(word) ? 'an' : 'a';
}

/** Invitation pages are personal: keep them out of search engines. */
function useNoIndex() {
  useEffect(() => {
    const meta = document.createElement('meta');
    meta.name = 'robots';
    meta.content = 'noindex, nofollow';
    document.head.appendChild(meta);
    return () => meta.remove();
  }, []);
}
