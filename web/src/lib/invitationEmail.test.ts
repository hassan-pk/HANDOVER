import { describe, expect, it } from 'vitest';
import { canResendAt, emailStatusView } from './invitationEmail';

describe('emailStatusView', () => {
  it.each([
    ['sent', 'Email sent', 'success'],
    ['queued', 'Sending email…', 'info'],
    ['failed', 'Email failed', 'error'],
    ['not_configured', 'Email not set up', 'warning'],
    [null, 'Link only', 'neutral'],
  ] as const)('%s → %s', (status, label, tone) => {
    expect(emailStatusView(status)).toMatchObject({ label, tone });
  });

  it('explains failures with their code', () => {
    expect(emailStatusView('failed', 'RESEND_HTTP_422').hint).toContain('(RESEND_HTTP_422)');
  });
});

describe('canResendAt', () => {
  it('allows a resend one minute after the last send', () => {
    expect(canResendAt('2026-12-12T10:00:00Z')).toBe(Date.parse('2026-12-12T10:01:00Z'));
    expect(canResendAt(null)).toBe(0);
    expect(canResendAt('garbage')).toBe(0);
  });
});
