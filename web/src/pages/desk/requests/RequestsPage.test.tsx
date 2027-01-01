import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { demoData } from '../../../desk/demoData';
import { renderDesk } from '../../../test/renderDesk';
import RequestsPage from './RequestsPage';

// jsdom does not lay anything out.
Element.prototype.scrollIntoView = () => undefined;

const loanFor = (data: ReturnType<typeof demoData>, memberId: string) =>
  data.loans.find((l) => l.status === 'asked' && l.memberId === memberId)!;

describe('RequestsPage', () => {
  it('approves a free request, and takes the answer back', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(<RequestsPage />);
    expect(await screen.findByRole('heading', { level: 1 })).toHaveTextContent(
      '2 requests to answer',
    );
    await user.click(screen.getByRole('button', { name: 'Approve' }));
    expect(await screen.findByText(/is booked for Daniel Meyer/)).toBeVisible();
    const id = loanFor(demoData(), 'daniel').id;
    expect((await load()).loans.find((l) => l.id === id)?.status).toBe('approved');

    await user.click(screen.getByRole('button', { name: 'Undo' }));
    await waitFor(async () =>
      expect((await load()).loans.find((l) => l.id === id)?.status).toBe('asked'),
    );
  });

  it('warns about a clash and books the similar item instead', async () => {
    const user = userEvent.setup();
    const { id } = loanFor(demoData(), 'omar');
    const { load } = renderDesk(<RequestsPage />, { path: `/requests?request=${id}` });
    expect(
      await screen.findByText('The Canon EOS R6 is taken. Offer Omar the Sony A7 IV?'),
    ).toBeVisible();
    expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Approve with the Sony A7 IV' }));
    await screen.findByText(/Sony A7 IV is booked for Omar Said/);
    const data = await load();
    const loan = data.loans.find((l) => l.id === id);
    expect(data.items.find((i) => i.id === loan?.assetId)?.name).toBe('Sony A7 IV');
  });

  it('says no with a reason, after asking', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(<RequestsPage />);
    await user.click(await screen.findByRole('button', { name: 'Say no' }));
    const dialog = screen.getByRole('dialog');
    await user.type(within(dialog).getByLabelText(/Why/), 'We need it.');
    await user.click(within(dialog).getByRole('button', { name: 'Say no' }));
    await screen.findByText('You said no to Daniel Meyer.');
    expect((await load()).loans.find((l) => l.note === 'We need it.')?.status).toBe('declined');
  });

  it('never marks a colleague’s loan as out itself: it points to the app', async () => {
    const user = userEvent.setup();
    const data = demoData();
    const loan = data.loans.find((l) => l.status === 'approved' && l.memberId === 'lena')!;
    loan.status = 'ready';
    renderDesk(<RequestsPage />, { data });
    await user.click(
      await screen.findByRole('button', { name: 'Hand over: Canon EOS R6 for Lena Fischer' }),
    );
    expect(screen.getByRole('dialog')).toHaveTextContent('with the app');
    expect(loan.status).toBe('ready');
  });

  it('shows a member only their own requests, without the decisions', async () => {
    renderDesk(<RequestsPage />, { data: demoData('member') });
    expect(await screen.findByRole('heading', { level: 1 })).toHaveTextContent('Your requests');
    expect(
      screen.queryByRole('button', { name: /decide|^Approve$|Say no/ }),
    ).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Ask for an item' })).toBeVisible();
  });

  it('lets a member cancel a request, but not what is booked', async () => {
    const user = userEvent.setup();
    const data = demoData('member');
    const loan = data.loans.find((l) => l.status === 'asked')!;
    const { unmount } = renderDesk(<RequestsPage />, { data });
    await user.click((await screen.findAllByRole('button', { name: /^Details: / }))[0]!);
    expect(screen.getByRole('button', { name: 'Cancel the request' })).toBeVisible();
    unmount();
    data.loans = [{ ...loan, status: 'approved' }];
    renderDesk(<RequestsPage />, { data });
    await user.click(await screen.findByRole('button', { name: /^Details: / }));
    expect(screen.queryByRole('button', { name: /^Cancel the/ })).not.toBeInTheDocument();
  });

  it('adds a request from the form', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(<RequestsPage />, { path: '/requests?new=1' });
    const before = (await load()).loans.length;
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: 'Add the request' }));
    expect(within(dialog).getByText('Choose an item.')).toBeVisible();
    await user.type(within(dialog).getByLabelText('Search: Item'), 'gopro');
    await user.click(within(dialog).getByRole('radio', { name: /GoPro/ }));
    await user.type(within(dialog).getByLabelText('Search: Who gets it'), 'petra');
    await user.click(within(dialog).getByRole('radio', { name: /Petra/ }));
    await user.click(within(dialog).getByRole('button', { name: 'Add the request' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    const { loans } = await load();
    expect(loans).toHaveLength(before + 1);
    expect(loans.at(-1)).toMatchObject({ status: 'asked', contactId: 'petra' });
  });
});
