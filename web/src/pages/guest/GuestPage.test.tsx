import { beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { GuestApi } from '../../desk/api';
import type { GuestView } from '../../desk/types';
import { AppError } from '../../lib/errors';
import GuestPage from './GuestPage';

const view: GuestView = {
  kind: 'out',
  organizationName: 'Nordbau GmbH',
  itemName: 'Hilti TE 30',
  itemTag: 'TL-0007',
  category: 'Tools',
  condition: 'good',
  lenderName: 'Daniel Meyer',
  borrowerName: 'Petra Klein',
  dueOn: '2027-01-08',
  signedAt: null,
};
const rule = (message: string) => new AppError({ code: 'P0001', message });
const lost = () => new AppError(new TypeError('Failed to fetch'));

function setup(api: Partial<GuestApi> = {}) {
  const sign = vi.fn<GuestApi['sign']>(() => Promise.resolve());
  const load = vi.fn<GuestApi['view']>(() => Promise.resolve(view));
  const full: GuestApi = { view: load, sign, ...api };
  render(<GuestPage api={full} path="/s/AbC_dEf-0123456789xyz" />);
  return { user: userEvent.setup(), sign, load };
}

beforeEach(() => {
  sessionStorage.clear();
  window.scrollTo = vi.fn();
  Element.prototype.scrollIntoView = vi.fn();
  // jsdom can't draw; the page then sends no picture, which the server judges.
  HTMLCanvasElement.prototype.getContext = vi.fn(() => null) as never;
});

const accept = () => screen.findByRole('button', { name: 'Accept without sliding' });

describe('signing', () => {
  it('needs a signature, accepts a typed one, and shows the receipt', async () => {
    const { user, sign } = setup();
    await user.click(await accept());
    expect(screen.getByRole('alert')).toHaveTextContent('Sign in the field, or type your name');
    expect(sign).not.toHaveBeenCalled();

    await user.click(screen.getByRole('button', { name: 'Type your name instead' }));
    const typed = screen.getByLabelText('Type your full name');
    // Typing is the act of signing, so nothing is filled in for them.
    expect(typed).toHaveValue('');
    await user.type(typed, 'Petra Klein');
    fireEvent.change(screen.getByRole('slider'), { target: { value: '3' } });
    await user.type(screen.getByLabelText(/Scratches/), 'Crack');
    await user.click(await accept());

    expect(await screen.findByRole('heading', { name: 'It’s with you, on record' })).toHaveFocus();
    expect(sign).toHaveBeenCalledWith('AbC_dEf-0123456789xyz', {
      name: 'Petra Klein',
      signature: null,
      condition: 'fair',
      note: 'Crack',
    });
    expect(screen.getByText('Friday 8 January')).toBeInTheDocument();
    expect(sessionStorage.length).toBe(0);
  });

  it('keeps everything when the connection drops, and does not sign twice', async () => {
    const sign = vi
      .fn<GuestApi['sign']>()
      .mockRejectedValueOnce(lost())
      // The first try had arrived; only its answer was lost.
      .mockRejectedValueOnce(rule('LINK_USED'));
    const load = vi
      .fn<GuestApi['view']>()
      .mockResolvedValueOnce(view)
      .mockResolvedValue({ ...view, signedAt: '2027-01-04T08:12:00Z' });
    const { user } = setup({ sign, view: load });
    await user.click(await screen.findByRole('button', { name: 'Type your name instead' }));
    await user.type(screen.getByLabelText('Type your full name'), 'Petra Klein');
    await user.click(await accept());
    expect(await screen.findByRole('alert')).toHaveTextContent('The connection was lost');
    expect(screen.getByLabelText('Type your full name')).toHaveValue('Petra Klein');
    await user.click(await accept());
    expect(await screen.findByText('It’s with you, on record')).toBeInTheDocument();
  });

  it('shows the record when someone else signed it in the meantime', async () => {
    const load = vi
      .fn<GuestApi['view']>()
      .mockResolvedValueOnce(view)
      .mockResolvedValue({ ...view, signedAt: '2027-01-04T08:12:00Z' });
    const { user } = setup({ view: load, sign: () => Promise.reject(rule('LINK_USED')) });
    await user.click(await screen.findByRole('button', { name: 'Type your name instead' }));
    await user.type(screen.getByLabelText('Type your full name'), 'Petra Klein');
    await user.click(await accept());
    expect(await screen.findByRole('heading', { name: 'Already signed' })).toBeInTheDocument();
  });
});

describe('links that can’t be signed', () => {
  it.each([
    ['LINK_INVALID', 'This link doesn’t work'],
    ['LINK_EXPIRED', 'This link has expired'],
    ['RATE_LIMITED', 'Too many tries'],
  ])('%s', async (code, title) => {
    setup({ view: () => Promise.reject(rule(code)) });
    expect(await screen.findByRole('heading', { name: title })).toBeInTheDocument();
  });

  it('opens by itself once the phone is online again', async () => {
    const load = vi.fn<GuestApi['view']>().mockRejectedValueOnce(lost()).mockResolvedValue(view);
    setup({ view: load });
    await screen.findByRole('heading', { name: 'Can’t reach Handover' });
    fireEvent(window, new Event('online'));
    await waitFor(() => expect(screen.getByText('Take over Hilti TE 30?')).toBeInTheDocument());
  });
});
