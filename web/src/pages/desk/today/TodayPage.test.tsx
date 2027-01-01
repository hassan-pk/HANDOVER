import { describe, expect, it } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { demoData } from '../../../desk/demoData';
import { renderDesk } from '../../../test/renderDesk';
import TodayPage from './TodayPage';

describe('Today', () => {
  it('approves a request, says so and can take it back', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(<TodayPage />);
    await screen.findByRole('heading', { name: 'Five things need you' });
    await user.click(screen.getByRole('button', { name: /Daniel Meyer asks/ }));
    await user.click(screen.getByRole('button', { name: 'Approve' }));
    await screen.findByText('Approved for Daniel');
    const status = async () =>
      (await load()).loans.find((l) => l.memberId === 'daniel' && l.startsOn === '2027-01-05')
        ?.status;
    expect(await status()).toBe('approved');
    await user.click(screen.getByRole('button', { name: 'Undo' }));
    await screen.findByText('Undone');
    expect(await status()).toBe('asked');
  });

  it('prepares a reminder and notes it without claiming it was sent', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(<TodayPage />);
    await user.click(await screen.findByRole('button', { name: 'Send a reminder' }));
    const dialog = within(screen.getByRole('dialog', { name: 'Remind Petra' }));
    const link = dialog.getByRole('link', { name: 'Open in mail' });
    expect(link).toHaveAttribute('href', expect.stringMatching(/^mailto:petra@example\.com\?/));
    link.addEventListener('click', (e) => e.preventDefault());
    await user.click(link);
    await waitFor(async () => {
      expect((await load()).entries[0]?.title).toBe('Reminder prepared for Petra Klein');
    });
  });

  it('welcomes an empty organization with the first steps', async () => {
    renderDesk(<TodayPage />, { data: demoData('empty') });
    await screen.findByRole('heading', { name: 'Welcome, Sara' });
    expect(screen.getByRole('link', { name: /Add your first item/ })).toBeInTheDocument();
  });

  it('shows a member only their own items and requests', async () => {
    const user = userEvent.setup();
    renderDesk(<TodayPage />, { data: demoData('member') });
    await screen.findByRole('heading', { name: 'You have three items' });
    expect(screen.queryByText(/Klein Elektro/)).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /Withdraw the request/ }));
    await screen.findByText('Nothing asked for');
  });
});
