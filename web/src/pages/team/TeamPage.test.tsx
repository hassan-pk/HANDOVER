import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { act, fireEvent, screen } from '@testing-library/react';
import TeamPage from './TeamPage';
import { renderWithOrg } from '../../test/renderWithOrg';

const NOW = Date.parse('2027-01-04T09:00:00Z');
const invitation = {
  id: 'i1',
  email: 'ivy@example.com',
  role: 'member',
  department_id: null,
  created_at: '2027-01-04T08:59:30Z',
  expires_at: '2027-01-11T09:00:00Z',
  email_status: 'not_configured',
  email_error: null,
  email_queued_at: '2027-01-04T08:59:30Z',
};
vi.mock('../../lib/supabase', () => {
  const table = (name: string) => {
    const self = {
      select: () => self,
      eq: () => self,
      is: () => self,
      order: () =>
        Promise.resolve({
          data: name === 'organization_invitations' ? [invitation] : [],
          error: null,
        }),
    };
    return self;
  };
  return {
    getSupabase: () => ({
      from: table,
      rpc: (name: string) =>
        Promise.resolve({
          data:
            name === 'resend_invitation'
              ? { token: 't'.repeat(32), email_status: 'not_configured' }
              : {
                  members: [],
                  counts_by_role: {},
                  plan: { members_active: 1, members_limit: 3, invitations_pending: 1 },
                },
          error: null,
        }),
    }),
  };
});

beforeEach(() => vi.useFakeTimers({ now: NOW }));
afterEach(() => vi.useRealTimers());
const pass = (ms: number) => act(() => vi.advanceTimersByTimeAsync(ms));

it('opens Resend after a minute, and does not claim that an email was sent', async () => {
  renderWithOrg(<TeamPage />);
  await pass(50);
  const resend = screen.getByRole('button', { name: 'Resend' });
  expect(resend).toBeDisabled();
  await pass(30_000);
  expect(resend).toBeEnabled();
  fireEvent.click(resend);
  await pass(50);
  expect(
    screen.getByText('New link for ivy@example.com, but no email was sent'),
  ).toBeInTheDocument();
  expect(screen.getByText(/has to confirm the address ivy@example.com/)).toBeInTheDocument();
});
