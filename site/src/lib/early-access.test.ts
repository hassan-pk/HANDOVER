import { describe, expect, it, vi } from 'vitest';
import { check, send, type Answers } from './early-access';

const good: Answers = {
  name: ' Sara Haddad ',
  email: 'sara@example.com ',
  company: 'Nordbau GmbH',
  handsOver: ['Tools'],
  teamSize: '4-10',
  website: '',
};
const api = { url: 'https://x.supabase.co/rest/v1/rpc/request_early_access', key: 'anon' };
const answer = (status: number, body: unknown) =>
  vi.fn<typeof fetch>(() =>
    Promise.resolve(new Response(body === null ? null : JSON.stringify(body), { status })),
  );

const containing = (text: string): unknown => expect.stringContaining(text);

describe('check', () => {
  it('accepts complete answers', () => {
    expect(check(good)).toEqual({});
  });
  it('names every missing answer', () => {
    const empty = { name: ' ', email: '', company: '', handsOver: [], teamSize: '', website: '' };
    expect(Object.keys(check(empty))).toEqual([
      'name',
      'email',
      'company',
      'handsOver',
      'teamSize',
    ]);
  });
  it.each(['sara', 'sara@', 'sara@example', 'sara@example.', 'a b@example.com'])(
    'refuses the address %s',
    (email) => {
      expect(check({ ...good, email }).email).toContain('incomplete');
    },
  );
});

describe('send', () => {
  it('sends trimmed answers in the shape of the database function', async () => {
    const fetcher = answer(200, { ok: true });
    expect(await send(api, good, fetcher)).toEqual({ ok: true });
    const [url, init] = fetcher.mock.calls[0] ?? [];
    expect(url).toBe(api.url);
    expect(JSON.parse(init?.body as string)).toEqual({
      p: {
        name: 'Sara Haddad',
        email: 'sara@example.com',
        company: 'Nordbau GmbH',
        hands_over: ['Tools'],
        team_size: '4-10',
        website: '',
      },
    });
  });
  it('explains each kind of failure and never claims success', async () => {
    const limited = await send(api, good, answer(400, { message: 'RATE_LIMITED' }));
    expect(limited).toMatchObject({ ok: false, message: containing('Too many') });
    const refused = await send(
      api,
      good,
      answer(400, { message: 'VALIDATION_FAILED', details: 'Please enter your company.' }),
    );
    expect(refused).toMatchObject({ message: containing('enter your company') });
    const broken = await send(api, good, answer(500, 'not json we know'));
    expect(broken).toMatchObject({ ok: false, message: containing('our side') });
    const offline = await send(api, good, () => Promise.reject(new TypeError('offline')));
    expect(offline).toMatchObject({ ok: false, message: containing('connection') });
  });
});
