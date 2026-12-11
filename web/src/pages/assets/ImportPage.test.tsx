import { beforeEach, describe, expect, it, vi } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderWithOrg } from '../../test/renderWithOrg';
import type { ImportReport } from '../../lib/database.types';

const runImport =
  vi.fn<(input: { dryRun: boolean; importId: string; rows: unknown[] }) => Promise<ImportReport>>();
vi.mock('../../data/reports', () => ({
  runImport: (input: { dryRun: boolean; importId: string; rows: unknown[] }) => runImport(input),
  fetchAssetExport: vi.fn(),
}));

const { default: ImportPage } = await import('./ImportPage');

function report(dry: boolean, invalid: boolean): ImportReport {
  return {
    dry_run: dry,
    import_id: 'imp',
    summary: {
      total: 2,
      valid: invalid ? 1 : dry ? 2 : 0,
      invalid: invalid ? 1 : 0,
      created: dry ? 0 : 2,
      skipped_duplicates: 0,
      plan_limit_exceeded: false,
      slots_available: 20,
    },
    rows: [
      { index: 0, status: dry ? 'valid' : 'created', errors: [] },
      invalid
        ? {
            index: 1,
            status: 'invalid',
            errors: [
              {
                field: 'location',
                code: 'UNKNOWN_LOCATION',
                message: 'No location named "Warehose".',
              },
            ],
          }
        : { index: 1, status: dry ? 'valid' : 'created', errors: [] },
    ],
  };
}

const csv = 'name,category,location,colour\nLaptop,IT,HQ,red\nChair,Furniture,Warehose,blue\n';

describe('ImportPage', () => {
  beforeEach(() => runImport.mockReset());

  it('parses, dry-runs, shows row errors and blocks the import', async () => {
    const user = userEvent.setup();
    runImport.mockResolvedValueOnce(report(true, true));
    renderWithOrg(<ImportPage />, 'manager');
    await user.upload(
      screen.getByLabelText('CSV file'),
      new File([csv], 'assets.csv', { type: 'text/csv' }),
    );
    expect(await screen.findByText(/“colour” isn’t an import column/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Check rows' }));
    expect(await screen.findByText('No location named "Warehose".')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Import' })).toBeDisabled();
    expect(runImport).toHaveBeenCalledWith(
      expect.objectContaining({
        dryRun: true,
        rows: [
          { name: 'Laptop', category: 'IT', location: 'HQ' },
          { name: 'Chair', category: 'Furniture', location: 'Warehose' },
        ],
      }),
    );
  });

  it('confirms with the same import id after a clean dry run', async () => {
    const user = userEvent.setup();
    runImport
      .mockResolvedValueOnce(report(true, false))
      .mockResolvedValueOnce(report(false, false));
    renderWithOrg(<ImportPage />, 'manager');
    await user.upload(
      screen.getByLabelText('CSV file'),
      new File([csv], 'assets.csv', { type: 'text/csv' }),
    );
    await user.click(await screen.findByRole('button', { name: 'Check rows' }));
    await user.click(await screen.findByRole('button', { name: 'Import 2 assets' }));
    expect(await screen.findByText('2 assets created')).toBeInTheDocument();
    await waitFor(() => expect(runImport).toHaveBeenCalledTimes(2));
    const [first, second] = runImport.mock.calls.map((c) => c[0]);
    expect(second?.dryRun).toBe(false);
    expect(second?.importId).toBe(first?.importId);
  });

  it('explains a file without the required columns', async () => {
    const user = userEvent.setup();
    renderWithOrg(<ImportPage />, 'manager');
    await user.upload(
      screen.getByLabelText('CSV file'),
      new File(['asset_tag\nA-1\n'], 'bad.csv', { type: 'text/csv' }),
    );
    expect(
      await screen.findByText('The header row needs the columns “name” and “category”.'),
    ).toBeInTheDocument();
    expect(runImport).not.toHaveBeenCalled();
  });
});
