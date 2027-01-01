import { siteIndex, siteUrl } from '../config/site';

/**
 * A preview is not blocked here: a search engine that may not read a page never finds the "noindex"
 * in it, and can still list its address.
 */
export const GET = () =>
  new Response(
    `User-agent: *\nAllow: /\n${siteIndex ? `\nSitemap: ${siteUrl}/sitemap.xml\n` : ''}`,
  );
