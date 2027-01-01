import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { demoData } from '../../../desk/demoData';
import { renderDesk } from '../../../test/renderDesk';
import { evidence, spentText, warrantyText } from './evidence';
import RepairsPage from './RepairsPage';

// The photos come from the server; they are not what is tested here.
vi.mock('./CasePhotos', () => ({ CasePhotos: () => null }));

describe('RepairsPage', () => {
  it('records a decision with its cost and keeps showing the case', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(<RepairsPage />);
    expect(await screen.findByRole('heading', { level: 1 })).toHaveTextContent(
      '1 thing needs a decision',
    );
    const save = screen.getByRole('button', { name: 'Decide and record' });
    await user.click(save);
    expect(
      screen.getByText('Choose what happens now.', { selector: '[role=alert]' }),
    ).toBeVisible();
    await user.click(screen.getByRole('radio', { name: /Replace it/ }));
    await user.type(screen.getByLabelText(/Cost/), '39,50');
    await user.selectOptions(screen.getByLabelText('Currency'), 'CHF');
    // Another case must not flash up between the fresh data and the end of the saving.
    const missing: string[] = [];
    const watch = new MutationObserver(() => {
      if (!screen.queryByRole('heading', { name: 'The iPad arrived without its sleeve' })) {
        missing.push(document.querySelector('article h2')?.textContent ?? 'nothing');
      }
    });
    watch.observe(document.body, { childList: true, subtree: true });
    await user.click(save);
    expect(await screen.findByText('Nothing is waiting for a decision')).toBeVisible();
    expect(await screen.findByText('What happens now?')).toBeVisible();
    await screen.findByText('Decided and added to the record');
    watch.disconnect();
    expect(missing).toEqual([]);
    expect((await load()).cases.find((c) => c.id === 'case-sleeve')).toMatchObject({
      status: 'decided',
      decision: 'replace',
      costCents: 3950,
      currency: 'CHF',
    });
  });

  it('closes a case only with the condition, and the item is in stock again', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(<RepairsPage />, { path: '/repairs?case=case-van' });
    await user.click(await screen.findByRole('button', { name: 'Close the case' }));
    const dialog = screen.getByRole('dialog');
    const close = within(dialog).getByRole('button', { name: 'Close the case' });
    await user.click(close);
    expect(within(dialog).getByText('Choose its condition.')).toBeVisible();
    await user.click(within(dialog).getByRole('radio', { name: 'Good' }));
    await user.click(close);
    expect(await screen.findByText('What was decided')).toBeVisible();
    expect((await load()).items.find((i) => i.tag === 'CAR-0001')?.status).toBe('available');
  });

  it('opens a problem for the item in the address', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(<RepairsPage />, {
      path: '/repairs?new=1&asset=item-lap-0031',
    });
    const dialog = await screen.findByRole('dialog');
    await user.type(within(dialog).getByLabelText('What is wrong'), 'The battery swells');
    await user.click(within(dialog).getByRole('button', { name: 'Save the problem' }));
    expect(await screen.findByRole('heading', { name: 'The battery swells' })).toBeVisible();
    expect((await load()).cases[0]).toMatchObject({ assetId: 'item-lap-0031', status: 'open' });
  });
});

describe('evidence', () => {
  const data = demoData();
  it('tells the last loan before the problem, with its signatures', () => {
    const laser = data.cases.find((c) => c.id === 'case-laser')!;
    expect(evidence(data, laser).map((e) => e.id)).toEqual(['out', 'back', 'opened']);
    expect(evidence(data, laser)[1]?.detail).toContain('signed by Petra Klein');
  });
  it('adds up costs for each currency and words the warranty', () => {
    const [van] = data.cases.filter((c) => c.id === 'case-van');
    expect(spentText([van!, { ...van!, currency: 'USD', costCents: 500 }], van!.assetId)).toBe(
      '€640 and US$5',
    );
    expect(spentText([], van!.assetId)).toBe('Nothing yet');
    expect(warrantyText('2027-06-30', data.today)).toBe('Until 30 June 2027');
    expect(warrantyText('2025-03-31', data.today)).toBe('Ended on 31 March 2025');
  });
});
