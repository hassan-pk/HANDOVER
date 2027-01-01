// Opens every page of dist/ in a real browser and fails on what should never be published:
// accessibility problems axe can find, sideways scrolling, script errors, dead links, or a page
// without a title, a description or exactly one <h1>.
// CHROMIUM_PATH points at an installed browser; without it Playwright's own one is used.
import { existsSync, readFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { extname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright-core';

const dist = fileURLToPath(new URL('../dist', import.meta.url));
const axe = readFileSync(
  fileURLToPath(new URL('../node_modules/axe-core/axe.min.js', import.meta.url)),
  'utf8',
);
const paths = [
  '/',
  '/it-teams',
  '/pricing',
  '/trust',
  '/early-access',
  '/privacy',
  '/terms',
  '/404',
];
const widths = [360, 768, 1440];
const types = { '.html': 'text/html', '.js': 'text/javascript', '.svg': 'image/svg+xml' };

// Serves the folder like Vercel does with "cleanUrls".
const fileFor = (path) => {
  const file = join(dist, path === '/' ? 'index.html' : extname(path) ? path : `${path}.html`);
  return existsSync(file) ? file : null;
};
const server = createServer((req, res) => {
  const file = fileFor(decodeURIComponent(new URL(req.url, 'http://x').pathname));
  res.writeHead(file ? 200 : 404, { 'Content-Type': types[extname(file ?? '')] ?? '' });
  res.end(file ? readFileSync(file) : '');
});
await new Promise((ready) => server.listen(0, '127.0.0.1', ready));
const origin = `http://127.0.0.1:${server.address().port}`;

const problems = [];
// The CSS minifier can fold a scroll timeline into the shorthand, which switches the animation off.
for (const path of paths) {
  if (/animation:[^;}]*(view\(|--printer)/.test(readFileSync(fileFor(path), 'utf8'))) {
    problems.push(`${path}: a scroll timeline ended up in the animation shorthand`);
  }
}
const browser = await chromium.launch({ executablePath: process.env.CHROMIUM_PATH || undefined });
for (const width of widths) {
  const context = await browser.newContext({
    viewport: { width, height: 800 },
    reducedMotion: 'reduce',
  });
  const page = await context.newPage();
  let at = '';
  const report = (what) => problems.push(`${at} (${width} px): ${what}`);
  page.on('pageerror', (e) => report(`script error: ${e.message}`));
  page.on('console', (m) => m.type() === 'error' && report(`console: ${m.text()}`));

  for (const path of paths) {
    at = path;
    await page.goto(origin + path);
    const states = ['closed'];
    if (width < 920) states.push('menu open');
    if (path === '/early-access') states.push('form with mistakes');
    for (const state of states) {
      if (state === 'menu open') await page.click('[data-menu] summary');
      if (state === 'form with mistakes') {
        await page.reload();
        await page.click('[data-send]');
      }
      await page.evaluate(axe);
      const { violations } = await page.evaluate(() =>
        window.axe.run(document, {
          runOnly: ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa', 'best-practice'],
        }),
      );
      for (const v of violations) {
        report(`${state}: ${v.id}: ${v.help} at ${v.nodes.map((n) => n.target).join(', ')}`);
      }
    }
    const facts = await page.evaluate(() => ({
      sideways: document.documentElement.scrollWidth - innerWidth,
      h1: document.querySelectorAll('h1').length,
      title: document.title,
      description: document.querySelector('meta[name=description]')?.content ?? '',
      links: [...document.querySelectorAll('a[href^="/"], a[href^="#"]')].map(
        (a) => new URL(a.href).pathname + new URL(a.href).hash,
      ),
    }));
    if (facts.sideways > 0) report(`scrolls sideways by ${facts.sideways} px`);
    if (facts.h1 !== 1) report(`${facts.h1} <h1> elements`);
    if (!facts.title || !facts.description) report('no title or description');
    for (const link of width === widths[0] ? new Set(facts.links) : []) {
      const [to, hash] = link.split('#');
      const file = fileFor(to);
      if (!file) report(`dead link ${link}`);
      else if (hash && !readFileSync(file, 'utf8').includes(`id="${hash}"`)) {
        report(`link to a missing place ${link}`);
      }
    }
  }
  await context.close();
}
await browser.close();
server.close();

if (problems.length) {
  console.error(problems.join('\n'));
  process.exit(1);
}
console.log(`${paths.length} pages at ${widths.join(', ')} px: no problems found.`);
