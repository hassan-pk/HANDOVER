import type { InvitationEmailStatus } from './database.types';
import type { Tone } from '../components/tones';

export type EmailStatusView = { label: string; tone: Tone; hint: string };

/**
 * How an invitation email is shown to owners and admins. "Sent" means the mail service accepted it;
 * nobody tells us whether it arrived, so the text never says so.
 */
export function emailStatusView(
  status: InvitationEmailStatus | null | undefined,
  error?: string | null,
): EmailStatusView {
  switch (status) {
    case 'sent':
      return {
        label: 'Email sent',
        tone: 'success',
        hint: 'We sent the email. If it doesn’t arrive, check the address and the spam folder.',
      };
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

/** What happened after "Resend": a new link always exists, the email only if sending is set up. */
export function resentView(
  email: string,
  status: InvitationEmailStatus | null | undefined,
): { tone: 'success' | 'warning'; title: string; text: string } {
  if (status === 'queued' || status === 'sent') {
    return {
      tone: 'success',
      title: `We’re emailing a new link to ${email}`,
      text: 'The previous link no longer works. You can also share the new link yourself.',
    };
  }
  return {
    tone: 'warning',
    title: `New link for ${email}, but no email was sent`,
    text:
      (status === 'failed'
        ? 'Sending the email failed.'
        : 'Invitation emails aren’t set up for Handover yet.') +
      ' Copy the link and send it yourself. The previous link no longer works.',
  };
}

/** A copied link can reach anyone, so the person who opens it proves that the address is theirs. */
export function copiedLinkHint(email: string): string {
  return `Whoever uses this link has to confirm the address ${email} before they join.`;
}
