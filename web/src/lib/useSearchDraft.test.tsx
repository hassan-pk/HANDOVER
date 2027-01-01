import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { act, renderHook } from '@testing-library/react';
import { useState } from 'react';
import { useSearchDraft } from './useSearchDraft';
import { useNow } from './useNow';

beforeEach(() => vi.useFakeTimers());
afterEach(() => vi.useRealTimers());

function setup() {
  return renderHook(() => {
    const [url, setUrl] = useState('');
    const [draft, setDraft] = useSearchDraft(url, setUrl);
    return { url, setUrl, draft, setDraft };
  }).result;
}

it('applies what was typed after a pause', () => {
  const r = setup();
  act(() => r.current.setDraft('drill '));
  expect(r.current.url).toBe('');
  act(() => void vi.advanceTimersByTime(300));
  expect(r.current.url).toBe('drill');
  expect(r.current.draft).toBe('drill ');
});

it('does not bring the old text back after the sidebar link cleared the address', () => {
  const r = setup();
  act(() => r.current.setDraft('drill'));
  act(() => void vi.advanceTimersByTime(300));
  act(() => r.current.setUrl(''));
  expect(r.current.draft).toBe('');
  act(() => void vi.advanceTimersByTime(1000));
  expect(r.current.url).toBe('');
  // Back: the old search returns, in both places.
  act(() => r.current.setUrl('drill'));
  expect(r.current.draft).toBe('drill');
});

it('useNow moves on when the next moment comes', () => {
  vi.setSystemTime(1000);
  const { result } = renderHook(() => useNow([500, 61_000]));
  expect(result.current).toBe(1000);
  act(() => void vi.advanceTimersByTime(59_999));
  expect(result.current).toBe(1000);
  act(() => void vi.advanceTimersByTime(1));
  expect(result.current).toBe(61_000);
});
