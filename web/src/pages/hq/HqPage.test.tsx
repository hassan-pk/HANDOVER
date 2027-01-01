import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router';
import type { HqApi } from '../../desk/api';
import { createDemoHqApi, demoHqData, HQ_DEMO_NOW as NOW } from '../../desk/hqApi';
import { accountsFor, adviceOf, headline, inviteMail, stepOf, stuckDays } from './accounts';
import HqPage from './HqPage';

function setup(api: HqApi) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <HqPage api={api} now={NOW} demo={false} />
      </MemoryRouter>
    </QueryClientProvider>,
  );
  return userEvent.setup();
}

const data = demoHqData();
const named = (name: string) => data.accounts.find((a) => a.name === name)!;

describe('what the counts say', () => {
  it('finds who is stuck and who is near a limit', () => {
    expect(headline(data, NOW)).toBe('Three companies are stuck in setup');
    expect(accountsFor(data, 'stuck', NOW).map((a) => a.name)).toEqual([
      'Berger Haustechnik',
      'Studio Aalto',
      'Werkhof Pankow',
    ]);
    expect(accountsFor(data, 'near', NOW).map((a) => a.name)).toEqual([
      'Kita Sonnenhof',
      'Filmhaus Lutz',
    ]);
    expect(adviceOf(named('Kita Sonnenhof'), NOW)).toMatch(/^Two more items/);
  });

  it('does not count a company that came today, or one that already hands things over', () => {
    const base = named('Werkhof Pankow');
    expect(stuckDays({ ...base, lastActivityAt: new Date(NOW).toISOString() }, NOW)).toBe(0);
    expect(stepOf({ ...base, handovers: 1 })).toBe(4);
    expect(stepOf({ ...base, items: 12 })).toBe(1);
    expect(headline({ accounts: [], requests: [] }, NOW)).toBe('No customers yet');
  });

  it('writes the invitation in the owner’s mail program', () => {
    expect(inviteMail({ ...data.requests[0]!, email: 'a+b@example.com' })).toMatch(
      /^mailto:a%2Bb@example\.com\?subject=Your%20early/,
    );
  });
});

describe('HqPage', () => {
  it('looks like any unknown page to everyone else, and asks for no data', async () => {
    const load = vi.fn<HqApi['load']>();
    setup({ ...createDemoHqApi(), isAdmin: () => Promise.resolve(false), load });
    expect(await screen.findByText('Page not found')).toBeInTheDocument();
    expect(screen.queryByText(/Handover HQ/)).not.toBeInTheDocument();
    expect(load).not.toHaveBeenCalled();
  });

  it('marks a request as invited, and takes it back', async () => {
    const api = createDemoHqApi();
    const set = vi.spyOn(api, 'setRequestStatus');
    const user = setup(api);
    expect(await screen.findByText('3 waiting for early access')).toBeInTheDocument();
    const link = screen.getByRole('link', { name: 'Write an invitation to Hofladen Ritter' });
    link.addEventListener('click', (e) => e.preventDefault());
    await user.click(link);
    expect(await screen.findByText('2 waiting for early access')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /Put Hofladen Ritter back/ }));
    expect(await screen.findByText('3 waiting for early access')).toBeInTheDocument();
    expect(set).toHaveBeenCalledTimes(2);
  });
});
