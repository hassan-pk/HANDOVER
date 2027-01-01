/**
 * Serves a build the way Vercel does: the rewrites and headers of its vercel.json. The security
 * policy is kept, with the local stack instead of supabase.co, so what it blocks is blocked here too.
 */
import { createServer } from 'node:http';
import { existsSync, readFileSync, statSync } from 'node:fs';
import { extname, join, normalize } from 'node:path';

const TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.json': 'application/json',
  '.woff2': 'font/woff2',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.webp': 'image/webp',
  '.mp4': 'video/mp4',
};

export async function serve(folder, configFile, apiUrl) {
  const config = JSON.parse(readFileSync(configFile, 'utf8'));
  const rules = (config.headers ?? []).map((rule) => ({
    match: new RegExp(`^${rule.source}$`),
    headers: rule.headers,
  }));
  const rewrites = (config.rewrites ?? []).map((rule) => ({
    match: new RegExp(`^${rule.source}$`),
    to: rule.destination,
  }));
  const file = (path) => {
    for (const name of config.cleanUrls ? [path, `${path}.html`, `${path}/index.html`] : [path]) {
      const full = join(folder, normalize(name));
      if (full.startsWith(folder) && existsSync(full) && statSync(full).isFile()) return full;
    }
    return null;
  };
  const server = createServer((request, response) => {
    const path = decodeURIComponent(new URL(request.url ?? '/', 'http://x').pathname);
    const rewrite = rewrites.find((r) => r.match.test(path));
    const found = file(path) ?? (rewrite ? file(rewrite.to) : null);
    for (const rule of rules.filter((r) => r.match.test(path))) {
      for (const { key, value } of rule.headers) {
        // http on this machine: no upgrade, and the local stack is the only API.
        response.setHeader(
          key,
          value
            .replaceAll('https://*.supabase.co', apiUrl)
            .replace(/;? ?upgrade-insecure-requests/, ''),
        );
      }
    }
    if (!found) {
      response.statusCode = 404;
      response.end('Not found');
      return;
    }
    response.setHeader('Content-Type', TYPES[extname(found)] ?? 'application/octet-stream');
    response.end(readFileSync(found));
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  return {
    url: `http://localhost:${server.address().port}`,
    close: () =>
      new Promise((resolve) => {
        server.close(resolve);
        server.closeAllConnections();
      }),
  };
}
