import { expect, it } from 'vitest';
import { isSigned, strokePath } from './signature';

it('does not take a tap for a signature', () => {
  expect(isSigned([])).toBe(false);
  expect(isSigned([[[0.5, 0.2]], [[0.5, 0.2]]])).toBe(false);
  expect(
    isSigned([
      [
        [0.1, 0.2],
        [0.3, 0.1],
      ],
    ]),
  ).toBe(true);
});

it('draws a dot, a line and a curve', () => {
  expect(strokePath([[0.5, 0.5]], 100)).toBe('M50 50l.01 0');
  expect(
    strokePath(
      [
        [0, 0],
        [0.1, 0.1],
      ],
      100,
    ),
  ).toBe('M0 0L10 10');
  expect(
    strokePath(
      [
        [0, 0],
        [0.1, 0.1],
        [0.2, 0],
      ],
      100,
    ),
  ).toBe('M0 0Q10 10 15 5L20 0');
});
