import type { InvitationEmailStatus } from './database.types';
import type { Tone } from '../components/tones';

export type EmailStatusView = { label: string; tone: Tone; hint: string };

/** How the delivery of an invitation email is shown to owners and admins. */
export function emailStatusView(
  status: InvitationEmailStatus | null | undefined,
  error?: string | null,
): EmailStatusView {
  switch (status) {
    case 'sent':
      return { label: 'Email sent', tone: 'success', hint: 'The invitation email was delivered.' };
    case 'queued':
      return { label: 'Sending email…', tone: 'info', hint: 'The invitation email is on its way.' };
    case 'failed':
      return {
        label: 'Email failed',
        tone: 'error',
        hint: `The email could not be sent${error ? ` (${error})` : ''}. Resend it, or share the link yourself.`,
      };
    case 'not_configured':
      return {
        label: 'Email not set up',
        tone: 'warning',
        hint: 'Invitation emails aren’t set up for Handover yet. Share the link yourself.',
      };
    default:
      return { label: 'Link only', tone: 'neutral', hint: 'This invitation was shared as a link.' };
  }
}

/** Resend is allowed once a minute per invitation (resend_invitation enforces it too). */
export function canResendAt(queuedAt: string | null | undefined): number {
  if (!queuedAt) return 0;
  const t = new Date(queuedAt).getTime();
  return Number.isNaN(t) ? 0 : t + 60_000;
}
