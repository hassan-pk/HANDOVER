// Copies docs/legal into the site, without the notes for the maintainer. The site is deployed from
// its own folder, so it cannot read ../docs while it is built. `--check` (part of `npm run lint`)
// fails when the copies are out of date, so there is only ever one text to edit: docs/legal.
import { readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const files = { 'PRIVACY_POLICY.md': 'privacy.md', 'TERMS_OF_SERVICE.md': 'terms.md' };
const at = (path) => fileURLToPath(new URL(path, import.meta.url));
let stale = false;

for (const [source, target] of Object.entries(files)) {
  const text = readFileSync(at(`../../docs/legal/${source}`), 'utf8')
    .split('\n')
    // Every quoted line in these documents is a note to the maintainer.
    .filter((line) => !line.startsWith('>'))
    .join('\n')
    .replace(/\n{3,}/g, '\n\n');
  const path = at(`../src/legal/${target}`);
  if (!process.argv.includes('--check')) {
    writeFileSync(path, text);
    continue;
  }
  if (readFileSync(path, 'utf8') !== text) {
    stale = true;
    console.error(`src/legal/${target} differs from docs/legal/${source}. Run: npm run legal:sync`);
  }
}
if (stale) process.exit(1);
