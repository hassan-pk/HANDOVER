import { act, screen, within } from '@testing-library/react';
import { useDesk } from '../../../desk/deskContext';
import userEvent from '@testing-library/user-event';
import { demoData } from '../../../desk/demoData';
import { renderDesk } from '../../../test/renderDesk';
import JourneysPage from './JourneysPage';

beforeEach(() => sessionStorage.clear());

/** What the page does on its own while it waits for the app. */
function Reload() {
  const { reload } = useDesk();
  return <button onClick={() => void reload()}>reload</button>;
}

describe('JourneysPage', () => {
  it('takes an item back without the holder only after note and confirmation', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(<JourneysPage />);
    expect(await screen.findByRole('heading', { level: 1 })).toHaveTextContent(
      'Get 4 items back from Jonas',
    );
    await user.click(screen.getByRole('button', { name: 'Office key can’t be returned' }));
    await user.click(screen.getByRole('button', { name: 'Take it back' }));
    expect(screen.getByText(/Write a few words/)).toBeVisible();
    await user.type(screen.getByLabelText('What happened'), 'Called twice.');
    expect(screen.getByText(/Jonas Weber did not sign\. Note: Called twice\./)).toBeVisible();
    await user.click(screen.getByRole('button', { name: 'Take it back' }));
    expect((await load()).takeBacks).toHaveLength(0);
    await user.click(screen.getByRole('button', { name: 'Yes, take it back' }));
    expect(await screen.findByText('Taken back without Jonas’s signature.')).toBeVisible();
    expect((await load()).takeBacks[0]).toMatchObject({ reason: 'left', note: 'Called twice.' });
  });

  it('plans a joiner once when the connection breaks while the kit is saved', async () => {
    const user = userEvent.setup();
    const { api, load } = renderDesk(<JourneysPage />, { path: '/journeys?new=joiner' });
    const save = api.saveKitItem.bind(api);
    vi.spyOn(api, 'saveKitItem')
      .mockImplementationOnce(save)
      .mockRejectedValueOnce(new TypeError('Failed to fetch'))
      .mockImplementation(save);
    const dialog = within(await screen.findByRole('dialog'));
    await user.type(dialog.getByLabelText('Name'), 'Nora Neu');
    await user.click(dialog.getByRole('button', { name: 'Plan it' }));
    await screen.findByText(/Can’t reach Handover/);
    await user.click(dialog.getByRole('button', { name: 'Plan it' }));
    await screen.findByText('Nora Neu is planned');
    const planned = (await load()).journeys.filter((j) => j.personName === 'Nora Neu');
    expect(planned.map((j) => j.kit.map((k) => k.label))).toEqual([
      ['Laptop', 'Phone', 'Access card'],
    ]);
  });

  it('explains the check-in, and notices when the return arrives from the app', async () => {
    const user = userEvent.setup();
    const data = demoData();
    renderDesk(
      <>
        <JourneysPage />
        <Reload />
      </>,
      { data },
    );
    await user.click(await screen.findByRole('button', { name: 'Check in ThinkPad T14' }));
    const dialog = screen.getByRole('dialog');
    expect(dialog).toHaveTextContent('In the Handover app they choose “Return”');
    expect(await within(dialog).findByAltText('QR code of ThinkPad T14, LAP-0019')).toBeVisible();

    // The handover completes on the phones: the record simply has no holder any more.
    const laptop = data.items.find((i) => i.tag === 'LAP-0019')!;
    Object.assign(laptop, { status: 'available', holderMemberId: null, heldSince: null });
    act(() => screen.getByText('reload').click());
    expect(await screen.findByText('ThinkPad T14 is back')).toBeVisible();
    expect(screen.getByText('Returned. Both signed in the app.')).toBeInTheDocument();
  });

  it('sets a meeting in the time zone of the organization', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(<JourneysPage />);
    await user.click(await screen.findByRole('button', { name: 'Set Friday at 10:00' }));
    expect(await screen.findByRole('button', { name: 'Add to calendar' })).toBeVisible();
    const jonas = (await load()).journeys.find((j) => j.memberId === 'jonas');
    expect(jonas?.meetingAt).toBe('2027-01-08T09:00:00.000Z');
  });

  it('completes a kit with an item from stock', async () => {
    const user = userEvent.setup();
    renderDesk(<JourneysPage />, { path: '/journeys?journey=journey-mia' });
    expect(await screen.findByText('Mia’s kit needs a phone')).toBeVisible();
    await user.click(screen.getByRole('button', { name: /Pixel 9.*Add/ }));
    expect(await screen.findByText('Mia’s kit is ready')).toBeVisible();
  });

  it('plans a joiner with a starter kit', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(<JourneysPage />, { path: '/journeys?new=joiner' });
    const dialog = await screen.findByRole('dialog');
    await user.type(within(dialog).getByLabelText('Name'), 'Ali Demir');
    await user.click(within(dialog).getByRole('checkbox', { name: 'Phone' }));
    await user.click(within(dialog).getByRole('button', { name: 'Plan it' }));
    expect(await screen.findByText('Ali’s kit needs 2 things')).toBeVisible();
    const ali = (await load()).journeys.find((j) => j.personName === 'Ali Demir');
    expect(ali?.kit.map((k) => k.label)).toEqual(['Laptop', 'Access card']);
  });
});
