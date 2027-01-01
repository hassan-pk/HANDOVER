import { describe, expect, it } from 'vitest';
import { render, screen } from '@testing-library/react';
import { Table } from './Table';

const table = (rows: string[]) => (
  <Table
    caption="Items"
    head={
      <>
        <th scope="col">Name</th>
        <th scope="col">Status</th>
        <th scope="col">
          <span className="sr-only">Actions</span>
        </th>
      </>
    }
  >
    {rows.map((name) => (
      <tr key={name}>
        <td>{name}</td>
        <td>In stock</td>
        <td>Open</td>
      </tr>
    ))}
  </Table>
);

describe('Table', () => {
  it('names each value for the narrow layout, also in rows that come later', () => {
    const { rerender } = render(table(['Drill']));
    rerender(table(['Drill', 'Ladder']));
    const cells = screen.getAllByRole('cell').slice(3);
    expect(cells.map((c) => c.dataset.label)).toEqual(['Name', 'Status', '']);
  });
});
