import { readFileSync } from 'node:fs';
import { expect, it } from 'vitest';

type Rule = { source: string; headers: { key: string; value: string }[] };
const config = JSON.parse(readFileSync('vercel.json', 'utf8')) as {
  headers: Rule[];
  rewrites: { source: string }[];
};

/** As Vercel does it: every matching rule applies, the last one wins. */
function header(path: string, key: string): string | undefined {
  return config.headers
    .filter((rule) => new RegExp(`^${rule.source}$`).test(path))
    .flatMap((rule) => rule.headers)
    .filter((h) => h.key === key)
    .pop()?.value;
}
const isPage = (path: string) => new RegExp(`^${config.rewrites[0]?.source ?? ''}$`).test(path);

it('caches hashed files for a year, and never a page', () => {
  expect(header('/static/index-abc.js', 'Cache-Control')).toMatch(/immutable/);
  for (const page of ['/assets/123', '/assets/import', '/items/1', '/']) {
    expect(header(page, 'Cache-Control')).toBeUndefined();
    expect(isPage(page)).toBe(true);
  }
  // A file of an older version is missing, not the start page under its name.
  expect(isPage('/static/gone.js')).toBe(false);
  expect(isPage('/.well-known/assetlinks.json')).toBe(false);
});

it('keeps secret links out of referrers, caches and search engines', () => {
  for (const path of ['/s/abc', '/invite/abc']) {
    expect(header(path, 'Referrer-Policy')).toBe('no-referrer');
    expect(header(path, 'Cache-Control')).toBe('no-store');
    expect(header(path, 'Content-Security-Policy')).toMatch(/script-src 'self';/);
  }
});
