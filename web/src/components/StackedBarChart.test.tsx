import { describe, expect, it } from 'vitest';
import { render, screen } from '@testing-library/react';
import { StackedBarChart } from './StackedBarChart';
import { shapeSeries } from '../lib/analytics';

describe('StackedBarChart', () => {
  it('labels every period for keyboard and screen-reader users', () => {
    const shaped = shapeSeries(
      [
        {
          bucket_start: '2026-11-01',
          issued: 2,
          transferred: 1,
          returned: 0,
          rejected: 0,
          cancelled: 0,
          expired: 0,
        },
        {
          bucket_start: '2026-12-01',
          issued: 0,
          transferred: 0,
          returned: 3,
          rejected: 1,
          cancelled: 0,
          expired: 0,
        },
      ],
      'month',
    );
    render(<StackedBarChart {...shaped} title="Completed handovers per month" />);
    expect(
      screen.getByRole('group', { name: 'Completed handovers per month' }),
    ).toBeInTheDocument();
    const bars = screen.getAllByRole('img');
    expect(bars).toHaveLength(2);
    expect(bars[0]).toHaveAccessibleName(/2 issued, 1 transferred, 0 returned/);
    expect(bars[0]).toHaveAttribute('tabindex', '0');
    expect(screen.getByRole('list', { name: 'Legend' })).toHaveTextContent(
      'IssuedTransferredReturned',
    );
  });
});
