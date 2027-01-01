#!/usr/bin/env node
// Turns an EMPTY Supabase project into a Handover backend: migrations, Vault secrets, function
// secrets, sign-in settings and Edge Functions. See docs/ops/move-to-frankfurt.md.
//
//   SUPABASE_ACCESS_TOKEN=… node scripts/ops/setup-project.mjs --ref <ref> --region eu-central-1 --web https://…
//
// Without --apply it only says what it would do. It refuses a project in another region and one that
// already has Handover data, so it can never be pointed at the live project by mistake. Running it
// again continues where it stopped. With --db <postgres url> only the database steps run, through psql
// (for trying it on a local database). The Supabase CLI asks for a person's consent before it deploys
// functions; where it cannot ask, pass --yes once the owner has agreed.
import { execFileSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { readdirSync, readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { parseArgs } from 'node:util';

const { values: opt } = parseArgs({
  options: {
    ref: { type: 'string' },
    region: { type: 'string' },
    web: { type: 'string' },
    db: { type: 'string' },
    apply: { type: 'boolean', default: false },
    yes: { type: 'boolean', default: false },
  },
});
const root = fileURLToPath(new URL('../../', import.meta.url));
const FUNCTIONS = ['generate-receipt', 'accept-invitation-signup', 'send-invitation-email', 'delete-account'];
const OWN_AUTH = new Set(['generate-receipt', 'accept-invitation-signup', 'send-invitation-email']);
const fail = (message) => {
  console.error(`Stopped: ${message}`);
  process.exit(1);
};
if (!opt.db && !(opt.ref && opt.region && opt.web)) fail('give --ref, --region and --web (or --db to try the database steps).');
if (opt.web && !/^https:\/\/[^/]+$/.test(opt.web)) fail('--web must be an https address without a path.');

async function api(method, path, body) {
  const response = await fetch(`https://api.supabase.com/v1/projects/${opt.ref}${path}`, {
    method,
    headers: {
      authorization: `Bearer ${process.env.SUPABASE_ACCESS_TOKEN ?? ''}`,
      'content-type': 'application/json',
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await response.text();
  // The body of a failed request could repeat a secret that was sent.
  if (!response.ok) throw new Error(`${method} ${path}: ${response.status} ${body?.query ? text.slice(0, 400) : ''}`);
  return text ? JSON.parse(text) : null;
}

/** Runs SQL as the postgres role; returns the rows of a single select. */
async function sql(query, { rows = false } = {}) {
  if (!opt.db) return api('POST', '/database/query', { query });
  const wrapped = rows ? `select coalesce(json_agg(t), '[]') from (${query}) t` : query;
  const out = execFileSync('psql', [opt.db, '-v', 'ON_ERROR_STOP=1', '-qAt', '-f', '-'], { input: wrapped, maxBuffer: 1e8 });
  return rows ? JSON.parse(out.toString()) : null;
}
const select = (query) => sql(query, { rows: true });
const literal = (text) => `'${text.replaceAll("'", "''")}'`;
const step = async (name, run) => {
  if (!opt.apply) return console.log(`would: ${name}`);
  await run();
  console.log(`done:  ${name}`);
};

// ── Is this the right project? ──
if (!opt.db) {
  const project = await api('GET', '');
  if (project.region !== opt.region) fail(`the project is in ${project.region}, not ${opt.region}.`);
  if (project.status !== 'ACTIVE_HEALTHY') fail(`the project is ${project.status}; wait until it is ready.`);
}
const [found] = await select(
  "select to_regclass('public.organizations') is not null as schema, to_regclass('supabase_migrations.schema_migrations') is not null as history",
);
if (found.schema) {
  const [{ used }] = await select('select exists (select 1 from public.organizations) as used');
  if (used) fail('this project already has organizations. It is in use.');
}

// ── Migrations, each with its history entry in one transaction ──
const files = readdirSync(`${root}supabase/migrations`).filter((f) => /^\d{14}_.+\.sql$/.test(f)).sort();
const applied = found.history
  ? new Set((await select('select version from supabase_migrations.schema_migrations')).map((r) => r.version))
  : new Set();
if (!found.history) {
  await step('create the migration history', () =>
    sql(`create schema if not exists supabase_migrations;
         create table if not exists supabase_migrations.schema_migrations (version text primary key, statements text[], name text);`),
  );
}
for (const file of files) {
  const version = file.slice(0, 14);
  if (applied.has(version)) continue;
  await step(`migration ${file}`, () =>
    sql(`begin;\n${readFileSync(`${root}supabase/migrations/${file}`, 'utf8')}\n;
insert into supabase_migrations.schema_migrations (version, name) values (${literal(version)}, ${literal(file.slice(15, -4))});\ncommit;`),
  );
}

// ── Receipts: one new secret, known to the database and to the function only ──
if (!opt.db) {
  await step('receipt secret (new, random) and functions address', async () => {
    const secret = randomBytes(32).toString('hex');
    await api('POST', '/secrets', [{ name: 'RECEIPT_WEBHOOK_SECRET', value: secret }]);
    const values = { handover_functions_url: `https://${opt.ref}.supabase.co/functions/v1`, receipt_webhook_secret: secret };
    await sql(`delete from vault.secrets where name in (${Object.keys(values).map(literal)});
${Object.entries(values).map(([name, value]) => `select vault.create_secret(${literal(value)}, ${literal(name)});`).join('\n')}`);
  });

  // ── Sign-in: as in the old project, and at least 8 characters, which the apps ask for already ──
  await step('sign-in settings', () =>
    api('PATCH', '/config/auth', {
      site_url: opt.web,
      uri_allow_list: `handover://auth-callback,handover://auth-callback/**,${opt.web}/**`,
      external_email_enabled: true,
      mailer_autoconfirm: false,
      disable_signup: false,
      password_min_length: 8,
    }),
  );

  for (const name of FUNCTIONS) {
    await step(`function ${name}`, () => {
      const args = ['functions', 'deploy', name, '--project-ref', opt.ref, '--use-api', '--import-map', 'supabase/functions/deno.json', ...(opt.yes ? ['--yes'] : [])];
      execFileSync('supabase', OWN_AUTH.has(name) ? [...args, '--no-verify-jwt'] : args, { cwd: root, stdio: ['ignore', 'inherit', 'inherit'] });
    });
  }
}

// ── Did it work? ──
if (opt.apply) {
  const [check] = await select(`select
    (select count(*)::int from supabase_migrations.schema_migrations) as migrations,
    (select count(*)::int from pg_class c where c.relnamespace = 'public'::regnamespace and c.relkind = 'r' and not c.relrowsecurity) as tables_without_rls,
    (select count(*)::int from storage.buckets) as buckets,
    (select count(*)::int from storage.buckets where public) as public_buckets`);
  console.log(check);
  if (check.migrations !== files.length) fail('not every migration is recorded.');
  if (check.tables_without_rls) fail('a table has no row-level security.');
  if (check.public_buckets) fail('a storage bucket is public.');
  console.log('The project is ready. Next: docs/ops/move-to-frankfurt.md, step 3.');
} else {
  console.log('Nothing was changed. Add --apply to do it.');
}
