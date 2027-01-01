/** Runs steps one after the other, keeps going after a failure and says what each one showed. */
import { mkdirSync } from 'node:fs';
import { createRequire } from 'node:module';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { API_URL, PASSWORD } from './stack.mjs';
import { serve } from './server.mjs';

// Installed on its own (see README): the Desk itself does not need a browser.
const { chromium } = createRequire(import.meta.url)('playwright');

const here = dirname(fileURLToPath(import.meta.url));
const shots = process.env.E2E_SHOTS ?? join(here, '../screenshots/e2e');
mkdirSync(shots, { recursive: true });

export const serveDesk = () =>
  serve(process.env.DESK_DIST ?? join(here, '../dist'), join(here, '../vercel.json'), API_URL);
export const serveSite = () =>
  serve(
    process.env.SITE_DIST ?? join(here, '../../site/dist'),
    join(here, '../../site/vercel.json'),
    API_URL,
  );

export async function suite(name, work) {
  const results = [];
  const browser = await chromium.launch();
  const closers = [() => browser.close()];
  let page = null;

  const tools = {
    browser,
    closing: (close) => closers.push(close),
    /** A fresh browser without a session. */
    async open(url, { phone = false, timezoneId = 'Europe/Berlin' } = {}) {
      const context = await browser.newContext({
        timezoneId,
        locale: 'en-GB',
        viewport: phone ? { width: 390, height: 844 } : { width: 1440, height: 1000 },
        hasTouch: phone,
        isMobile: phone,
        permissions: ['clipboard-read', 'clipboard-write'],
      });
      context.setDefaultTimeout(8000);
      page = await context.newPage();
      const problems = [];
      page.problems = problems;
      page.on('pageerror', (e) => problems.push(String(e)));
      page.on('console', (m) => {
        if (m.type() === 'error') problems.push(m.text());
      });
      await page.goto(url);
      return page;
    },
    async signIn(url, person, options) {
      const opened = await tools.open(`${url}/login`, options);
      await opened.getByLabel('Email').fill(person.email);
      await opened.getByLabel('Password').fill(PASSWORD);
      await opened.getByRole('button', { name: 'Sign in' }).click();
      await opened.waitForURL((u) => u.pathname !== '/login');
      await opened.getByRole('heading', { level: 1 }).waitFor();
      return opened;
    },
    /** Screenshots and failures are about this page from now on. */
    look: (on) => {
      page = on;
      return on;
    },
    async shot(label) {
      await page.screenshot({ path: join(shots, `${name}-${label}.png`), fullPage: true });
    },
    async step(title, check) {
      try {
        const evidence = await check();
        results.push(true);
        console.log(`PASSED  ${name}: ${title}${evidence ? `  (${evidence})` : ''}`);
      } catch (error) {
        results.push(false);
        console.log(`FAILED  ${name}: ${title}\n        ${String(error.message).slice(0, 900)}`);
        await tools.shot(`failed-${results.length}`).catch(() => undefined);
        // A dialog that stayed open would fail every later step as well.
        if (page) await page.keyboard.press('Escape').catch(() => undefined);
      }
    },
  };
  try {
    await work(tools);
  } catch (error) {
    results.push(false);
    console.log(`FAILED  ${name}: stopped early\n        ${error.stack}`);
  }
  for (const close of closers.reverse()) await close();
  const failed = results.filter((ok) => !ok).length;
  console.log(`${name}: ${results.length - failed} passed, ${failed} failed`);
  process.exitCode = failed ? 1 : 0;
}

/** What the browser logged as an error. An answer with an error status that the page handles is not one. */
export function noProblems(page) {
  const real = page.problems.filter((p) => !/Failed to load resource/.test(p));
  page.problems.length = 0;
  if (real.length) throw new Error(`The browser logged: ${real.join(' | ')}`);
}

export function equal(actual, expected, what) {
  const [a, b] = [JSON.stringify(actual), JSON.stringify(expected)];
  if (a !== b) throw new Error(`${what}: expected ${b}, got ${a}`);
  return `${what} ${a}`;
}

/** The call must be refused with one of these codes. */
export async function refused(promise, ...codes) {
  let answer;
  try {
    answer = await promise;
  } catch (error) {
    const code = [error.body?.message, error.body?.code].find((c) => codes.includes(c));
    if (code) return code;
    throw new Error(`expected ${codes.join(' or ')}, got ${error.status} ${error.message}`);
  }
  throw new Error(`expected ${codes.join(' or ')}, but it worked: ${JSON.stringify(answer)}`);
}
