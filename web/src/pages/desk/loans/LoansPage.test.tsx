import { screen, within } from '@testing-library/react';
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
