import { act, screen, within, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderDesk } from '../../../test/renderDesk';
import LoansPage from './LoansPage';

Element.prototype.scrollIntoView = () => undefined;

const LATE = /^Hilti TE 30, TL-0007, Klein Elektro, 3 days late/;

describe('LoansPage', () => {
  it('opens on the late loan and says who waits for it', async () => {
    renderDesk(<LoansPage />);
    expect(await screen.findByRole('heading', { level: 1 })).toHaveTextContent('One loan is late');
    expect(screen.getByText('3 days late, and Daniel needs it on Thursday')).toBeVisible();
    expect(screen.getAllByRole('button', { name: LATE })[0]).toHaveAttribute(
      'aria-pressed',
      'true',
    );
  });

  it('has one tab stop, moves with the arrow keys and chooses with Enter', async () => {
    const user = userEvent.setup();
    renderDesk(<LoansPage />);
    const grid = await screen.findByRole('grid');
    const stops = within(grid)
      .getAllByRole('button')
      .filter((b) => b.tabIndex === 0);
    expect(stops).toHaveLength(1);
    stops[0]!.focus();
    await user.keyboard('{ArrowDown}');
    expect(document.activeElement).toHaveAccessibleName(/^Dehumidifier/);
    await user.keyboard('{Enter}');
    expect(await screen.findByText('Comes back today')).toBeVisible();
  });

  it('moves a week at a time and comes back to today', async () => {
    const user = userEvent.setup();
    renderDesk(<LoansPage />);
    await user.click(await screen.findByRole('button', { name: 'A week later' }));
    expect(screen.getByText('6 to 19 January')).toBeVisible();
    expect(screen.queryByRole('button', { name: LATE })).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Today' }));
    expect(screen.getByText('30 December to 12 January')).toBeVisible();
  });

  it('records what an outside borrower returns, with its condition', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(<LoansPage />);
    await user.click(await screen.findByRole('button', { name: 'Record return' }));
    const dialog = screen.getByRole('dialog');
    const save = within(dialog).getByRole('button', { name: 'Record the return' });
    await user.click(save);
    expect(within(dialog).getByText('Choose the condition it came back in.')).toBeVisible();
    await user.click(within(dialog).getByRole('radio', { name: 'Fair' }));
    await user.click(save);
    await screen.findByText('Nothing is late');
    const item = (await load()).items.find((i) => i.tag === 'TL-0007');
    expect(item).toMatchObject({ status: 'available', condition: 'fair', holderContactId: null });
  });

  it('creates a signing link at /s/', async () => {
    const user = userEvent.setup();
    renderDesk(<LoansPage />, { path: '/loans?loan=loan-13' });
    await user.click(await screen.findByRole('button', { name: 'Signing link' }));
    await user.click(screen.getByRole('button', { name: 'Create the link' }));
    const link = await screen.findByLabelText<HTMLInputElement>('Signing link');
    expect(link.value).toMatch(/^http:\/\/localhost(:\d+)?\/s\/.+/);
  });

  it('keeps the signing link on the screen when a phone is turned', async () => {
    let narrow = true;
    const listeners = new Set<() => void>();
    vi.stubGlobal('matchMedia', (query: string) => ({
      get matches() {
        return query.includes('max-width: 639px') && narrow;
      },
      addEventListener: (_: string, f: () => void) => listeners.add(f),
      removeEventListener: (_: string, f: () => void) => listeners.delete(f),
    }));
    try {
      const user = userEvent.setup();
      renderDesk(<LoansPage />, { path: '/loans?loan=loan-13' });
      await user.click(await screen.findByRole('button', { name: 'Signing link' }));
      await user.click(screen.getByRole('button', { name: 'Create the link' }));
      const { value } = await screen.findByLabelText<HTMLInputElement>('Signing link');
      for (const next of [false, true]) {
        narrow = next;
        act(() => listeners.forEach((changed) => changed()));
        expect(screen.getByLabelText('Signing link')).toHaveValue(value);
      }
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it('shows the new booking once it is saved', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(<LoansPage />, { path: '/loans?new=1' });
    const before = (await load()).loans.length;
    const dialog = await screen.findByRole('dialog');
    await user.type(within(dialog).getByLabelText('Search: Item'), 'gopro');
    await user.click(within(dialog).getByRole('radio', { name: /GoPro/ }));
    await user.type(within(dialog).getByLabelText('Search: Who gets it'), 'petra');
    await user.click(within(dialog).getByRole('radio', { name: /Petra/ }));
    await user.click(within(dialog).getByRole('button', { name: 'Book it' }));
    await screen.findByText(/^GoPro .* is booked for/);
    expect((await load()).loans).toHaveLength(before + 1);
    // The message comes first; the dialog closes and the page moves on right after it.
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    await waitFor(() =>
      expect(screen.getByRole('region', { name: 'Chosen loan' })).toHaveTextContent(/GoPro/),
    );
  });

  it('says that a damaged item does not go back into stock', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(<LoansPage />);
    await user.click(await screen.findByRole('button', { name: 'Record return' }));
    const dialog = screen.getByRole('dialog');
    await user.click(within(dialog).getByRole('radio', { name: 'Damaged' }));
    await user.click(within(dialog).getByRole('button', { name: 'Record the return' }));
    await screen.findByText('Hilti TE 30 is back, and out of stock until it is repaired');
    expect((await load()).items.find((i) => i.tag === 'TL-0007')?.status).toBe('maintenance');
  });

  it('gives an endangered booking another item', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(<LoansPage />, { path: '/loans?loan=loan-2' });
    await user.click(await screen.findByRole('button', { name: 'Offer another item' }));
    const dialog = screen.getByRole('dialog');
    await user.type(within(dialog).getByRole('searchbox'), 'makita');
    await user.click(within(dialog).getAllByRole('radio')[0]!);
    await user.click(within(dialog).getByRole('button', { name: 'Change the booking' }));
    await screen.findByText(/is booked for Daniel Meyer instead/);
    const data = await load();
    const loan = data.loans.find((l) => l.id === 'loan-2');
    expect(loan?.status).toBe('approved');
    expect(data.items.find((i) => i.id === loan?.assetId)?.name).toBe('Makita drill');
  });
});
