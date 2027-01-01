# End-to-end checks of the Desk

Real browsers against a real local Supabase: the built Desk and website, real accounts, real functions. They
find what unit tests with sample data cannot: a name that differs between page and database, a rule only the
server knows, a security policy that blocks a request.

They create accounts and data and refuse to run against anything but `localhost`.

| Script      | What it does                                                                                                                                                                                            |
| ----------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `loans`     | empty organization, company and contact, request, approval, clash, booking, a guest who signs out and back on a phone, used, expired and replaced links, a colleague's loan through the app's functions |
| `office`    | starter kit, leaver, an item taken back without its holder, removing the member, repairs, erasing a contact                                                                                             |
| `isolation` | another organization, a plain member and a visitor try every function and every table with real ids                                                                                                     |
| `hq`        | the early access form on the website, then the owner console, as its owner and as anyone else                                                                                                           |
| `zones`     | organizations 14 hours ahead of and 11 hours behind UTC, opened at the other end of the world; the minutes around midnight                                                                              |
| `pages`     | sign-in, items, photos, handovers, labels, team, settings, reports; no page wider than a phone of 360 pixels                                                                                            |
| `upgrade`   | a customer from before the Desk gets its migrations                                                                                                                                                     |

## Run them

You need Docker, the Supabase CLI, `psql` and Playwright (`npm install --no-save playwright && npx playwright install chromium`; the
Desk itself does not depend on it).

```bash
supabase start -x studio,imgproxy,realtime,logflare,vector,postgres-meta,edge-runtime,supavisor
eval "$(supabase status -o env | sed 's/^/export /')"    # API_URL, ANON_KEY, SERVICE_ROLE_KEY, DB_URL

cd web
VITE_SUPABASE_URL=$API_URL VITE_SUPABASE_ANON_KEY=$ANON_KEY npm run build
(cd ../site && PUBLIC_SUPABASE_URL=$API_URL PUBLIC_SUPABASE_ANON_KEY=$ANON_KEY npm run build)
npm run e2e                 # all but `upgrade`, two at a time
npm run e2e -- loans hq     # only these
```

`DESK_DIST` and `SITE_DIST` name other build folders. Screenshots, also of each failure, go to `web/screenshots/e2e`
(`E2E_SHOTS`). The builds are served with the rewrites and headers of their `vercel.json`.

The upgrade path needs a database that is still at the last migration from before the Desk:

```bash
export E2E_STATE=/tmp/old-customer.json
supabase db reset --version 20270101000002
node e2e/upgrade.mjs before
supabase migration up
node e2e/upgrade.mjs after
```

The pgTAP tests count rows in whole tables, so run `supabase db reset` before `supabase test db` when these scripts have run.

Not covered: the app itself (`.maestro/`), and everything an edge function does (emails, receipts, deleting an account; see
`scripts/e2e/verify-backend.sh`).
