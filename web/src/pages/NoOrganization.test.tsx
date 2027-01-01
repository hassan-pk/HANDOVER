import { expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router';
import { AuthProvider } from '../auth/AuthProvider';
import { NoOrganization } from './NoOrganization';

const signOut = vi.fn();
vi.mock('../lib/supabase', () => {
  const session = { user: { id: 'u', email: 'sam@example.com' } };
  return {
    getSupabase: () => ({
      auth: {
        getSession: () => Promise.resolve({ data: { session } }),
        onAuthStateChange: () => ({ data: { subscription: { unsubscribe: () => undefined } } }),
        signOut: (...args: unknown[]) => signOut(...args) as unknown,
      },
      rpc: () =>
        Promise.resolve({
          data: {
            can_delete: true,
            blockers: [],
            organizations_to_archive: [],
            pending_handovers: { to_cancel: 0, to_reject: 0 },
          },
          error: null,
        }),
    }),
  };
});

function setup() {
  render(
    <QueryClientProvider client={new QueryClient()}>
      <MemoryRouter>
        <AuthProvider>
          <NoOrganization />
        </AuthProvider>
      </MemoryRouter>
    </QueryClientProvider>,
  );
  return userEvent.setup();
}

it('lets someone without an organization delete their account', async () => {
  const user = setup();
  await user.click(screen.getByRole('button', { name: 'Delete your account' }));
  expect(await screen.findByLabelText('Type DELETE to confirm')).toBeInTheDocument();
});

it('says so when signing out fails, and can forget the session on this device', async () => {
  const user = setup();
  signOut.mockResolvedValue({ error: { name: 'AuthRetryableFetchError', message: 'x' } });
  await user.click(screen.getByRole('button', { name: 'Sign out' }));
  expect(await screen.findByRole('alert')).toHaveTextContent('You’re still signed in');
  signOut.mockResolvedValue({ error: null });
  await user.click(screen.getByRole('button', { name: 'Sign out on this device only' }));
  expect(signOut).toHaveBeenLastCalledWith({ scope: 'local' });
});
