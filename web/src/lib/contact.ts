/**
 * Plans can't be changed on the web or in the app yet, so the texts say how to reach us. The website
 * has a contact form; its address is a build setting because it is hosted separately.
 */
export const PLAN_CHANGE_TEXT =
  'To change your plan, write to us through the form on the Handover website.';

/** VITE_SITE_URL when it is an https address, else null (the text then stands without a link). */
export function readSiteUrl(env: Record<string, unknown>): string | null {
  const raw = typeof env.VITE_SITE_URL === 'string' ? env.VITE_SITE_URL.trim() : '';
  try {
    const url = new URL(raw);
    return url.protocol === 'https:' ? url.href : null;
  } catch {
    return null;
  }
}

export const siteUrl = readSiteUrl(import.meta.env);
