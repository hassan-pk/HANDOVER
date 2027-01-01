import { beforeEach, expect, it, vi } from 'vitest';
import { act, fireEvent, screen, waitFor } from '@testing-library/react';
import ReportsPage from './ReportsPage';
import { renderWithOrg } from '../../test/renderWithOrg';

/** report_assets answers when the test says so. */
const answers: ((rows: object[]) => void)[] = [];
vi.mock('../../lib/supabase', () => {
  const none = Promise.resolve({ data: [], error: null });
  const table = { select: () => table, eq: () => table, order: () => none };
  return {
    getSupabase: () => ({
      from: () => table,
      rpc: (name: string) =>
        name === 'report_assets'
          ? {
              range: () =>
                new Promise((resolve) => {
                  answers.push((data) => resolve({ data, error: null }));
                }),
            }
          : none,
    }),
  };
});

beforeEach(() => void answers.splice(0));

const row = { asset_id: 'a', asset_tag: 'A-1', name: 'Old drill', status: 'available' };

it('offers the CSV only for rows that match the filters shown', async () => {
  renderWithOrg(<ReportsPage />);
  const csv = screen.getByRole('button', { name: 'Download CSV' });
  expect(csv).toBeDisabled();
  await waitFor(() => expect(answers).toHaveLength(1));
  act(() => answers[0]!([row]));
  await screen.findByText('Old drill');
  expect(csv).toBeEnabled();

  // Another filter: the old rows stay visible while the new ones load, but can't be exported.
  fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'lost' } });
  await waitFor(() => expect(answers).toHaveLength(2));
  expect(screen.getByText('Old drill')).toBeInTheDocument();
  expect(csv).toBeDisabled();
  act(() => answers[1]!([{ ...row, name: 'Lost saw' }]));
  await screen.findByText('Lost saw');
  expect(csv).toBeEnabled();

  // An impossible date range.
  fireEvent.change(screen.getByLabelText('From'), { target: { value: '2027-02-01' } });
  fireEvent.change(screen.getByLabelText('To'), { target: { value: '2027-01-01' } });
  await screen.findByText('Fix the filters to run the report');
  expect(csv).toBeDisabled();
});
