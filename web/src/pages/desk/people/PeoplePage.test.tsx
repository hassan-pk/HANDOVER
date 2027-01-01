import { describe, expect, it, vi } from 'vitest';
import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Route, Routes } from 'react-router';
import { renderDesk } from '../../../test/renderDesk';
import ProfilePage from '../profile/ProfilePage';
import PeoplePage from './PeoplePage';

const pages = (
  <Routes>
    <Route path="/people" element={<PeoplePage />} />
    <Route path="/people/:kind/:id" element={<ProfilePage />} />
  </Routes>
);

describe('People and companies', () => {
  it('searches by item and opens what someone holds', async () => {
    const user = userEvent.setup();
    renderDesk(pages, { path: '/people' });
    await user.type(await screen.findByRole('searchbox'), 'TL-0007');
    const row = screen.getByRole('button', { name: /Klein Elektro/ });
    expect(screen.queryByRole('button', { name: /Jonas Weber/ })).not.toBeInTheDocument();
    await user.click(row);
    expect(row).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByRole('link', { name: 'Open company' })).toHaveAttribute(
      'href',
      '/people/company/klein-elektro',
    );
  });

  it('adds the company once when saving its contact fails at first', async () => {
    const user = userEvent.setup();
    const { api, load } = renderDesk(pages, { path: '/people?new=company' });
    vi.spyOn(api, 'saveContact').mockRejectedValueOnce(new TypeError('Failed to fetch'));
    const dialog = within(await screen.findByRole('dialog', { name: 'Add a company' }));
    await user.type(dialog.getByLabelText('Company name'), 'Dach & Co');
    await user.type(dialog.getByLabelText(/^Name/), 'Ada Dach');
    await user.click(dialog.getByRole('button', { name: 'Add company' }));
    await dialog.findByText(/Can’t reach Handover/);
    await user.click(dialog.getByRole('button', { name: 'Add company' }));
    await screen.findByText('Dach & Co added');
    const data = await load();
    expect(data.companies.filter((c) => c.name === 'Dach & Co')).toHaveLength(1);
    expect(data.contacts.filter((c) => c.name === 'Ada Dach')).toHaveLength(1);
  });

  it('adds a company with its contact, after asking for what is missing', async () => {
    const user = userEvent.setup();
    const { load } = renderDesk(pages, { path: '/people?new=company' });
    const dialog = within(await screen.findByRole('dialog', { name: 'Add a company' }));
    await user.type(dialog.getByLabelText(/^Email/), 'not-an-address');
    await user.click(dialog.getByRole('button', { name: 'Add company' }));
    expect(dialog.getByText('Enter the name of the company.')).toBeInTheDocument();
    expect(dialog.getByText(/The address is not complete/)).toBeInTheDocument();
    await user.type(dialog.getByLabelText('Company name'), 'Dach & Co');
    await user.type(dialog.getByLabelText(/^Name/), 'Ada Dach');
    await user.clear(dialog.getByLabelText(/^Email/));
    await user.click(dialog.getByRole('button', { name: 'Add company' }));
    await screen.findByText('Dach & Co added');
    const data = await load();
    const company = data.companies.find((c) => c.name === 'Dach & Co');
    expect(data.contacts.find((c) => c.name === 'Ada Dach')?.companyId).toBe(company?.id);
  });

  it('keeps notes in the history of a company', async () => {
    const user = userEvent.setup();
    renderDesk(pages, { path: '/people/company/klein-elektro' });
    await screen.findByRole('heading', { level: 1, name: 'Klein Elektro' });
    await user.type(screen.getByLabelText('New note'), 'Tim has the spare key');
    await user.click(screen.getByRole('button', { name: 'Save note' }));
    expect(
      await screen.findByRole('heading', { level: 3, name: 'Tim has the spare key' }),
    ).toBeInTheDocument();
  });

  it('offers to erase a person only when nothing is with them', async () => {
    const user = userEvent.setup();
    renderDesk(pages, { path: '/people/contact/ralf' });
    await user.click(await screen.findByRole('button', { name: 'Erase personal details' }));
    await user.click(screen.getByRole('button', { name: 'Erase for good' }));
    await screen.findByText('Personal details erased');
    await screen.findByRole('heading', { level: 1, name: 'Bär Werkzeugservice' });
    expect(screen.queryByText('Ralf Bär')).not.toBeInTheDocument();
  });

  it('says so when the address leads nowhere', async () => {
    renderDesk(pages, { path: '/people/company/nobody' });
    await screen.findByText('This person or company is not here');
  });
});
