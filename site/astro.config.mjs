import { defineConfig } from 'astro/config';
import { loadEnv } from 'vite';

const env = { ...loadEnv('production', import.meta.dirname, ''), ...process.env };

export default defineConfig({
  // Without an address there is nothing true to put into canonical links, so they are left out.
  site: env.SITE_URL || undefined,
  trailingSlash: 'never',
  build: {
    // /pricing.html, served as /pricing by "cleanUrls" in vercel.json.
    format: 'file',
    // One small style sheet inside each page is faster on a phone than a second request.
    inlineStylesheets: 'always',
  },
  vite: {
    // Scripts stay in files of their own, so the content security policy can forbid inline scripts.
    build: { assetsInlineLimit: 0 },
  },
});
