import { beforeEach, describe, expect, it, vi } from 'vitest';
import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { InviteForm } from './InviteForm';
import { renderWithOrg } from '../../test/renderWithOrg';

const rpc = vi.fn();
vi.mock('../../lib/supabase', () => ({ getSupabase: () => ({ rpc }) }));

const TOKEN = 'AbC_dEf-0123456789xyzXYZ01234567';

async function invite(emailStatus: string) {
  rpc.mockResolvedValue({
    data: {
      invitation_id: 'i1',
      token: TOKEN,
      expires_at: '2026-12-19T10:00:00Z',
      email_status: emailStatus,
    },
    error: null,
  });
  renderWithOrg(<InviteForm departments={[]} onClose={vi.fn()} />);
  await userEvent.type(screen.getByRole('textbox', { name: /Email/ }), 'Ivy@Example.com');
  await userEvent.click(screen.getByRole('button', { name: 'Create invitation' }));
}

beforeEach(() => rpc.mockReset());

describe('InviteForm', () => {
  it('tells the admin the invitation is being emailed and keeps the link as a fallback', async () => {
    await invite('queued');
    expect(
      await screen.findByText('We’re emailing the invitation to ivy@example.com'),
    ).toBeInTheDocument();
    expect(rpc).toHaveBeenCalledWith('create_invitation', {
      p_organization_id: 'org-1',
      p_email: 'Ivy@Example.com',
      p_role: 'member',
      p_department_id: null,
    });
    expect(
      screen.getByRole('textbox', { name: 'Or share the invitation link with ivy@example.com' }),
    ).toHaveValue(`${window.location.origin}/invite/${TOKEN}`);
  });

  it('says so when email is not set up, and offers the link', async () => {
    await invite('not_configured');
    expect(await screen.findByText('The invitation couldn’t be emailed')).toBeInTheDocument();
    expect(screen.getByText(/Invitation emails aren’t set up/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Copy/ })).toBeInTheDocument();
  });
});
