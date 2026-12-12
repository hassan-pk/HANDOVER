import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router';
import { InviteView } from './InviteView';
import type { InvitationPublicPreview } from '../../lib/database.types';
import { DEFAULT_ANDROID_DOWNLOAD_URL } from '../../lib/invite';

const rpc = vi.fn();
vi.mock('../../lib/supabase', () => ({ getSupabase: () => ({ rpc }) }));

const TOKEN = 'AbC_dEf-0123456789xyzXYZ01234567';
const ANDROID = 'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/131 Mobile';
const DESKTOP = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131';
const CONFIG = { androidPackage: 'com.handover.app', downloadUrl: DEFAULT_ANDROID_DOWNLOAD_URL };
const PENDING: InvitationPublicPreview = {
  status: 'pending',
  organization_name: 'Acme <Tools>',
  invited_by_name: 'Sam Lee',
  role: 'manager',
  email_masked: 'a•••@example.com',
  expires_at: '2026-12-19T10:00:00Z',
};

function show(
  preview: InvitationPublicPreview | Error,
  opts: { ua?: string; install?: boolean; token?: string } = {},
) {
  if (preview instanceof Error)
    rpc.mockResolvedValue({ data: null, error: { message: preview.message } });
  else rpc.mockResolvedValue({ data: preview, error: null });
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <InviteView
          token={opts.token ?? TOKEN}
          installRequested={opts.install ?? false}
          userAgent={opts.ua ?? ANDROID}
          origin="https://web.example"
          config={CONFIG}
        />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

const intent =
  `intent://invite/${TOKEN}#Intent;scheme=handover;package=com.handover.app;` +
  `S.browser_fallback_url=${encodeURIComponent(`https://web.example/invite/${TOKEN}?install=1`)};end`;

beforeEach(() => rpc.mockReset());

describe('InvitePage', () => {
  it('asks the server with the token only, without signing in', async () => {
    show(PENDING);
    await screen.findByRole('heading', { name: 'You’re invited to join Acme <Tools>' });
    expect(rpc).toHaveBeenCalledWith('invitation_public_preview', { p_token: TOKEN });
    expect(screen.getByText('a•••@example.com')).toBeInTheDocument();
    expect(screen.getByText(/Sam Lee invited/)).toBeInTheDocument();
    expect(screen.getByText('Manager')).toBeInTheDocument();
  });

  it('on Android offers to open the app through an intent link', async () => {
    show(PENDING);
    const open = await screen.findByRole('link', { name: 'Open in Handover app' });
    expect(open).toHaveAttribute('href', intent);
    expect(screen.queryByRole('link', { name: 'Download the app' })).not.toBeInTheDocument();
  });

  it('shows download + accept steps when the app is not installed (fallback ?install=1)', async () => {
    show(PENDING, { install: true });
    const download = await screen.findByRole('link', { name: 'Download the app' });
    expect(download).toHaveAttribute('href', DEFAULT_ANDROID_DOWNLOAD_URL);
    expect(screen.getByRole('link', { name: 'Accept invitation' })).toHaveAttribute('href', intent);
    expect(screen.getByText(/Install unknown apps/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Open it with this link' })).toHaveAttribute(
      'href',
      `handover://invite/${TOKEN}`,
    );
  });

  it('"Install it first" switches to the steps', async () => {
    show(PENDING);
    await userEvent.click(await screen.findByRole('button', { name: 'Install it first' }));
    expect(screen.getByRole('link', { name: 'Download the app' })).toBeInTheDocument();
  });

  it('a Play Store download link carries the invitation as install referrer', async () => {
    rpc.mockResolvedValue({ data: PENDING, error: null });
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <InviteView
          token={TOKEN}
          installRequested
          userAgent={ANDROID}
          origin="https://web.example"
          config={{
            androidPackage: 'com.handover.app',
            downloadUrl: 'https://play.google.com/store/apps/details?id=com.handover.app',
          }}
        />
      </QueryClientProvider>,
    );
    const download = await screen.findByRole('link', { name: 'Download the app' });
    expect(new URL(download.getAttribute('href') ?? '').searchParams.get('referrer')).toBe(
      `invite=${TOKEN}`,
    );
    expect(screen.getByText(/Google Play/)).toBeInTheDocument();
  });

  it('on other devices explains the app is Android-only and shows the link', async () => {
    show(PENDING, { ua: DESKTOP });
    expect(
      await screen.findByText('Open this invitation on your Android phone'),
    ).toBeInTheDocument();
    expect(screen.getByRole('textbox', { name: 'Invitation link' })).toHaveValue(
      `https://web.example/invite/${TOKEN}`,
    );
    expect(screen.getByRole('img', { name: 'QR code of this invitation' })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Open in Handover app' })).not.toBeInTheDocument();
  });

  it.each([
    ['expired', 'This invitation has expired'],
    ['revoked', 'This invitation was withdrawn'],
    ['invalid', 'This invitation link isn’t valid'],
    ['accepted', 'This invitation has already been used'],
  ] as const)('explains a %s invitation', async (status, title) => {
    show({ status });
    expect(await screen.findByRole('heading', { name: title })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Open in Handover app' })).not.toBeInTheDocument();
  });

  it('a used invitation can still open the app on Android', async () => {
    show({ status: 'accepted' });
    expect(await screen.findByRole('link', { name: 'Open Handover' })).toHaveAttribute(
      'href',
      `handover://invite/${TOKEN}`,
    );
  });

  it('a malformed token is rejected without asking the server', () => {
    show(PENDING, { token: 'not a token' });
    expect(
      screen.getByRole('heading', { name: 'This invitation link isn’t valid' }),
    ).toBeInTheDocument();
    expect(rpc).not.toHaveBeenCalled();
  });

  it('a network error can be retried', async () => {
    show(new Error('Failed to fetch'));
    const retry = await screen.findByRole('button', { name: 'Try again' });
    rpc.mockResolvedValue({ data: PENDING, error: null });
    await userEvent.click(retry);
    expect(
      await screen.findByRole('heading', { name: 'You’re invited to join Acme <Tools>' }),
    ).toBeInTheDocument();
  });
});
