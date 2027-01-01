import { legalReady, siteIndex, siteUrl } from '../config/site';

/** Lists what search engines may show: nothing in a preview, no legal drafts. */
export const GET = () => {
  const paths = siteIndex
    ? ['/', '/it-teams', '/pricing', '/trust', '/early-access'].concat(
        legalReady ? ['/privacy', '/terms'] : [],
      )
    : [];
  const urls = paths.map((p) => `  <url><loc>${siteUrl}${p}</loc></url>\n`).join('');
  return new Response(
    `<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n${urls}</urlset>\n`,
    { headers: { 'Content-Type': 'application/xml' } },
  );
};
