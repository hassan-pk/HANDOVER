/**
 * Everything about the site that depends on where it is built. Read at build time only; the
 * browser gets these values through the pages.
 */
function read(name: string): string {
  // Vercel and CI set real variables; `astro dev` reads them from .env files.
  const fromFile = (import.meta.env as Record<string, unknown>)[name];
  const value = process.env[name] ?? (typeof fromFile === 'string' ? fromFile : '');
  return value.trim();
}

const trimSlash = (url: string) => url.replace(/\/+$/, '');

/** '' while the site has no address of its own yet. */
export const siteUrl = trimSlash(read('SITE_URL'));
export const siteIndex = read('SITE_INDEX') === '1';
if (siteIndex && !siteUrl) {
  throw new Error('SITE_INDEX=1 needs SITE_URL: search engines must be given the real address.');
}

export const deskUrl =
  trimSlash(read('PUBLIC_DESK_URL')) || 'https://handover-web-brown.vercel.app';
export const legalReady = read('LEGAL_READY') === '1';

const supabaseUrl = trimSlash(read('PUBLIC_SUPABASE_URL'));
const supabaseKey = read('PUBLIC_SUPABASE_ANON_KEY');
/** null = nobody can receive a request yet, and the form says so. */
export const earlyAccessApi =
  supabaseUrl && supabaseKey
    ? { url: `${supabaseUrl}/rest/v1/rpc/request_early_access`, key: supabaseKey }
    : null;

/** '' = there is no mailbox yet, so "Contact" leads to the early access form. */
export const contactEmail = read('PUBLIC_CONTACT_EMAIL');
export const contactHref = contactEmail ? `mailto:${contactEmail}` : '/early-access';

export const siteName = 'Handover';
export const siteDescription =
  'Handover records every item that changes hands: who gave what to whom, when, and in what condition. Both people confirm it.';
