import { describe, expect, it } from 'vitest';
import { AppError, RULE_MESSAGES, friendly, toFriendlyError, unwrap, unwrapMaybe } from './errors';

describe('toFriendlyError', () => {
  it('maps every P0001 rule code to its headline and keeps the server detail', () => {
    for (const code of Object.keys(RULE_MESSAGES)) {
      const f = toFriendlyError({ code: 'P0001', message: code, details: 'Server says why.' });
      expect(f).toEqual({ title: RULE_MESSAGES[code], description: 'Server says why.', code });
    }
  });

  it('uses a fallback explanation when the server sends no detail', () => {
    const f = toFriendlyError({ code: 'P0001', message: 'ASSET_ASSIGNED', details: null });
    expect(f.title).toBe('Assigned assets can’t be archived.');
    expect(f.description).toMatch(/return/i);
  });

  it('shows the detail of an unknown rule code', () => {
    const f = toFriendlyError({ code: 'P0001', message: 'SOMETHING_NEW', details: 'Explained.' });
    expect(f).toEqual({ title: 'Explained.', code: 'SOMETHING_NEW' });
  });

  it('maps PostgREST permission and uniqueness errors', () => {
    expect(
      toFriendlyError({ code: '42501', message: 'permission denied for table assets' }).title,
    ).toBe('You don’t have permission to do that.');
    expect(toFriendlyError({ code: '23505', message: 'duplicate key' }).code).toBe('23505');
  });

  it('maps Supabase Auth errors by code and by message', () => {
    expect(
      toFriendlyError({
        name: 'AuthApiError',
        code: 'invalid_credentials',
        message: 'Invalid login credentials',
        status: 400,
      }).title,
    ).toBe('Incorrect email or password.');
    expect(
      toFriendlyError({ name: 'AuthApiError', message: 'Invalid login credentials', status: 400 })
        .code,
    ).toBe('invalid_credentials');
    expect(
      toFriendlyError({ name: 'AuthApiError', code: 'over_request_rate_limit', message: 'x' })
        .title,
    ).toBe('Too many attempts.');
    expect(
      toFriendlyError({ name: 'AuthRetryableFetchError', message: 'Failed to fetch' }).code,
    ).toBe('NETWORK');
  });

  it('recognises network failures', () => {
    expect(toFriendlyError(new TypeError('Failed to fetch')).code).toBe('NETWORK');
    expect(
      toFriendlyError({ message: 'TypeError: NetworkError when attempting to fetch resource.' })
        .code,
    ).toBe('NETWORK');
  });

  it('falls back to a generic message', () => {
    expect(toFriendlyError(null).title).toBe('Something went wrong.');
    expect(toFriendlyError(new Error('boom'))).toEqual({
      title: 'Something went wrong.',
      description: 'boom',
      code: undefined,
    });
    expect(toFriendlyError('Plain text')).toEqual({ title: 'Plain text' });
  });
});

describe('unwrap', () => {
  it('returns data or throws an AppError carrying the friendly message', () => {
    expect(unwrap({ data: [1], error: null })).toEqual([1]);
    try {
      unwrap({
        data: null,
        error: { code: 'P0001', message: 'ASSET_TAG_TAKEN', details: 'AST-1 is used.' },
      });
      expect.unreachable();
    } catch (e) {
      expect(e).toBeInstanceOf(AppError);
      expect(friendly(e)).toEqual({
        title: 'That asset tag is already in use.',
        description: 'AST-1 is used.',
        code: 'ASSET_TAG_TAKEN',
      });
    }
  });

  it('unwrapMaybe allows a missing row', () => {
    expect(unwrapMaybe({ data: null, error: null })).toBeNull();
  });
});
