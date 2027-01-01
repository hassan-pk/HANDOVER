/** Runs the scripts at the same time, each in its own organizations. `npm run e2e -- loans hq` runs only those. */
import { spawn } from 'node:child_process';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const wanted = process.argv.slice(2);
const suites = wanted.length ? wanted : ['loans', 'office', 'isolation', 'hq', 'zones', 'pages'];

const run = (name) =>
  new Promise((resolve) => {
    let output = '';
    const child = spawn(process.execPath, [join(here, `${name}.mjs`)]);
    child.stdout.on('data', (data) => (output += data));
    child.stderr.on('data', (data) => (output += data));
    child.on('close', (code) => {
      process.stdout.write(`${output}\n`);
      resolve(code === 0);
    });
  });

// Two at a time: more browsers on a small machine only make each other late.
const results = [];
const queue = [...suites];
await Promise.all(
  [0, 1].map(async () => {
    for (let name = queue.shift(); name; name = queue.shift()) results.push(await run(name));
  }),
);
process.exitCode = results.every(Boolean) ? 0 : 1;
