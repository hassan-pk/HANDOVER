# Web dashboard (Phase 3)

The web dashboard is for owners, admins and managers who work at a desk. They can browse assets,
print QR labels, follow handovers and receipts, resolve discrepancies, run reports and analytics,
import and export assets, manage the team and change organization settings and branding. It is a static single-page app in
[`web/`](../web). It uses the same Supabase backend as the Android app, under the same
row-level security (RLS). It never uses the service-role key.

> *Nothing changes hands without a record.* The dashboard reads and edits the same records as the
> app. Every rule (roles, plan limits, the "assigned" status, append-only history) is enforced by
> the database, not by the browser.

## Stack

| Concern | Choice |
|---|---|
| Build | Vite 8, TypeScript 6 (strict, `noUncheckedIndexedAccess`) |
| UI | React 19, React Router 8 (one lazy chunk per route), Tailwind CSS 4 |
| Data | `@supabase/supabase-js` 2 with a hand-written `Database` type, TanStack Query 5 |
| QR | `qrcode` (SVG for print, canvas for PNG export) |
| CSV import | `papaparse` 5.7.1 (parser only, loaded with the import page) |
| Charts | Hand-rolled SVG (no chart library), with a data table fallback |
| Quality | Vitest 5 and Testing Library (jsdom), ESLint 10 with `typescript-eslint` strict type-checked rules, Prettier |

Exact versions are pinned in [`web/package.json`](../web/package.json).

## Run locally

Requirements: Node.js 22.22 or later (CI uses the current LTS) and a Supabase project with the
migrations in `supabase/migrations` applied.

```bash
cd web
cp .env.example .env.local   # then fill in the two values
npm ci
npm run dev                  # http://localhost:5173
```

If either value is missing, the app shows a setup screen that explains what to add. It does not
start without them.

| Script | What it does |
|---|---|
| `npm run dev` | Dev server with hot reload |
| `npm run lint` | ESLint (no warnings allowed) and a Prettier check |
| `npm run typecheck` | `tsc -b` for the app and the Vite config |
| `npm test` | Unit and component tests (Vitest) |
| `npm run build` | Type check, then a production build into `web/dist` |
| `npm run preview` | Serves the production build locally |

### Environment variables

Both are read at build time and embedded in the JavaScript bundle. Both are public by design.

| Variable | Example | Notes |
|---|---|---|
| `VITE_SUPABASE_URL` | `https://abcd.supabase.co` | Project URL (Project Settings → API) |
| `VITE_SUPABASE_ANON_KEY` | `eyJ…` / `sb_publishable_…` | The **anon / publishable** key only |
| `VITE_SITE_URL` | `https://example.com` | Optional. The public website with the contact form; texts about changing the plan link to it. Without it they name the website without a link |
| `VITE_DEMO` | `1` | Optional. Builds the Desk with sample data, without sign-in and network (docs/desk.md) |

`.env.local` is git-ignored. Never commit real values. The app refuses to start if the key is a
service-role JWT or an `sb_secret_…` key.

### Supabase Auth settings

- Add the dashboard's origin (for example `https://dashboard.example.com` and
  `http://localhost:5173`) to **Authentication → URL Configuration → Redirect URLs**. Password-reset
  emails link back to `/reset-password/update`.
- There is no sign-up on the web. Accounts are created in the Android app or by accepting an
  invitation.

## Deploy

`npm run build` writes a static site to `web/dist`. Any static host works, for example Netlify,
Cloudflare Pages, Vercel, S3 with CloudFront, or nginx.

- **SPA fallback:** serve `index.html` for every path that is not a file (so that, for example,
  `/assets/123` works on reload). `public/_redirects` already does this on Netlify and Cloudflare
  Pages. On nginx, use `try_files $uri /index.html;`.
- **Caching:** files under `/static/` have content hashes in their names and can be cached forever.
  Do not cache `index.html`, and answer a missing `/static/` file with 404, not with `index.html`.
- **HTTPS is required.** The app uses `crypto.randomUUID()` and the clipboard API, which browsers
  only allow in secure contexts (`localhost` counts as secure).
- Set the two `VITE_…` variables in the host's build settings and rebuild whenever they change.
- **Headers:** [`web/vercel.json`](../web/vercel.json) is the reference, checked by
  `src/lib/hosting.test.ts`. Its `Content-Security-Policy` allows scripts, styles and fonts from the
  site itself only, pictures also as `data:` and `blob:` (QR codes, signatures, previews), and
  requests and signed photo URLs at `*.supabase.co`. With your own domain for Supabase, add it to
  `connect-src` (also as `wss:`) and `img-src`. Signing and invitation links (`/s/…`, `/invite/…`)
  are secrets in the address, so they get `Referrer-Policy: no-referrer`, `no-store` and `noindex`.

## Security notes

- **Anon key only.** The browser holds the public anon key and the user's own session (persisted in
  `localStorage` under `handover.web.auth`). Every query runs as the `authenticated` role, so the
  same RLS policies that protect the app apply. Hiding a button in the UI is only a convenience.
- **Writes are limited to what the database grants.** Assets are created through the `create_asset`
  RPC with a fresh `client_id` per form visit, so a double submit cannot create two assets. Edits
  PATCH exactly the client-writable columns. The `Database` type only allows those columns, and
  `status` is never sent for assets in the handover-managed `assigned` state.
- **Updates that RLS blocks** return 0 rows instead of an error. The dashboard treats that as
  "not authorized" instead of reporting success.
- **Invitation tokens** come back from `create_invitation` once and are shown once with a copy button.
  Only their hash is stored. The dashboard never selects `organization_invitations.token_hash`, which
  app users have no privilege to read anyway.
- **Photos** live in the private `asset-photos` bucket and are shown through signed URLs that last
  one hour. The URLs are refreshed every 45 minutes. Uploads are re-encoded in the browser (JPEG,
  at most 1600 px, quality 0.8), which also drops EXIF data such as GPS location, then stored at
  `{org}/{asset}/{uuid}.jpg` before the `asset_photos` row is inserted (the file is removed again if
  the insert is refused).
- **Handover evidence** (`handover-photos`, `signatures`) and **receipts** (`receipts`) are only read
  through short-lived signed URLs (one hour for evidence, five minutes for receipt PDFs). Storage
  RLS decides who may sign them: Manager+ or the handover's parties.
- **Receipt verification:** "Download and verify" fetches the PDF, computes its SHA-256 in the
  browser (Web Crypto) and compares it with `handovers.receipt_sha256`. Any local PDF can be checked
  the same way. The hash is shown with `sha256sum` instructions.
- **CSV files the dashboard writes** are UTF-8 with a BOM, RFC 4180 quoted, and text cells that
  start with `=`, `+`, `-`, `@`, tab or CR are prefixed with `'` so spreadsheets never run them as
  formulas.
- **Branding:** logos are validated in the browser (PNG, JPEG or WebP, at most 1 MB; SVG refused)
  and uploaded with `upsert` to the fixed name `{org}/logo.<ext>`; the old file is removed when the
  extension changes. The database and storage policies enforce the Pro-plan rule
  (`PLAN_FEATURE_UNAVAILABLE`); the UI explains it up front.
- **Account deletion** calls the `delete-account` Edge Function with the user's own session after
  the preflight and a typed `DELETE`; on success the dashboard signs out.
- **QR codes** encode `handover://a/<qr_token>`, an opaque random token. "Replace QR code" calls
  `rotate_qr_token` after a confirmation that explains old labels stop working.
- **Errors:** business-rule violations (`P0001` with a code such as `ASSET_TAG_TAKEN`) are mapped to
  plain-language messages in `src/lib/errors.ts`. The server's detail text is shown as the
  explanation. Raw SQL errors are never shown on their own.

## Guest signing (`/s/<token>`)

Someone without an account checks an item and signs for it, mostly on a phone
([docs/desk.md](desk.md)). `main.tsx` renders `src/pages/guest/GuestPage` without the router, the
sign-in and supabase-js; `src/desk/guestApi.ts` calls the two RPCs with `fetch`.

- Sign by drawing, or by typing the full name. A typed name is sent as a picture that says "Typed
  name", as the app does, so it also works where an organization requires a signature.
- Slide to accept, or use the button below it (keyboard, screen readers, anyone who can't slide).
- What was filled in survives a lost connection and a reload (`sessionStorage`, this tab only). When
  an answer got lost and the link turns out to be used on the next try, the page shows the record
  instead of an error.
- The receipt can be saved as a picture (share sheet on a phone, download elsewhere) or printed.
- In a `VITE_DEMO=1` build: `/s/demo-loan-to-sign`, `demo-return-to-sign`, `demo-already-signed`,
  `demo-link-expired`, `demo-link-was-used`, `demo-link-invalid`, `demo-not-reachable`,
  `demo-fails-at-first`.

## Handover HQ (`/hq`)

The product owner's console: counts per account, early-access requests, who pays. Only rows in
`platform_admins` see it; everyone else gets the ordinary "not found" page, and `hq_data` refuses them
anyway. "Invite" opens the owner's own mail program and remembers the status; the console sends
nothing. Support has no data source yet, and the page says so.

## Answers from the server

`src/desk/decoders.ts` checks every answer of the Desk's RPCs and translates snake_case. A missing or
wrong value stops with a clear message (`BAD_RESPONSE`, the place is in the error, the value is not).
The tests read `supabase/tests/fixtures/desk_contract.json`, which the database tests write from a
real answer.

## Features (foundation)

| Area | What works |
|---|---|
| Auth | Email and password sign-in, password reset (request and set a new password), sign-out, persistent sessions, route guards that return you to the page you asked for |
| Organizations | Loads your active memberships. Switcher when you belong to more than one, and the last choice is remembered. Your role is shown in the top bar. Members get a read-only notice, and manager-only pages explain why they are hidden |
| Overview | Active asset counts by status (linked to filtered lists), archived count, and the 20 most recent asset history events |
| Assets | Search across name, tag, serial, brand and model. Filter by status, category, location and active/archived. Sort and paginate (PostgREST `Range`, 25/50/100 per page). Filters live in the URL |
| Asset detail | All fields, photos (signed URLs), full history timeline with actor names, QR code, archive and restore, replace QR code |
| Create / edit | Manager+ form with client-side validation that matches the database limits, a category autocomplete (`asset_categories`) and friendly server errors |
| QR labels | Select assets in the list, then print an A4 sheet of 3 × 8 labels (70 × 37 mm) with QR code, name, tag and organization. Choose the starting position to reuse a partly printed sheet. Download a 300 dpi PNG of a single label |
| Team | Members with role, department, status and join date. Owners and admins also see pending invitations (with revoke) and can create invitations (role and department; only the owner can invite an admin). A copied link asks the person to confirm their email address, the emailed one does not |
| Settings | Organization name, time zone, receipt prefix, peer transfers, signature requirement, pending-handover expiry (owner/admin). Current plan. Create and rename departments (owner/admin) and locations (manager+) |

Layout: a left sidebar (a drawer below 1024 px), a top bar with the organization switcher and user
menu, a skip link, visible focus rings, labelled controls, and text plus colour for every status.
Colours follow the Android theme (`android/core/designsystem/.../Color.kt`). Filled buttons use
`#2A62B8` for AA contrast with white text.

## Features (M3–M5: handovers, reports, team, import, branding)

| Area | What works |
|---|---|
| Overview | `dashboard_summary`: asset counts by status, pending handovers, *waiting for you*, *assets you hold*, and the 20 most recent events with asset names (handover events link to the handover). Managers also see last-30-day tiles from `analytics_overview` (completed, median time to confirm, rejection rate, utilisation) and the open discrepancy count |
| Handovers | List with type, status, person, asset and date filters (dates are in the organization's time zone), receipt-number search and pagination, all in the URL. Managers see every handover; members see only theirs (RLS). Creating handovers stays in the app, and the UI says so |
| Handover detail | Parties, both inspections (decision, condition, notes, signatures), accessories sent vs received, discrepancies with **Resolve** for managers, evidence photos, a timeline built from the history events, acknowledgements and resolutions, and **Cancel** for the initiator or a manager while pending. Banners for pending, cancelled, expired, rejected, accepted-with-discrepancies and *rejected automatically* (no receiver acknowledgement: the receiver's account was deleted) |
| Receipts | Open the PDF, download and verify its SHA-256, copy the fingerprint, check any local file. While a finished handover has no `receipt_path` the card says it is being generated and re-checks every 5 seconds for up to 10 minutes |
| Discrepancies | The `open_discrepancies` queue, oldest first, with age, evidence photo and resolve (note of 1–1000 characters) |
| Reports | Assets, members, departments and handovers reports with exactly the filters each RPC supports (unsupported keys are never sent), validated before the call, filters in the URL, a table view and **CSV download** |
| Analytics | `analytics_overview` with date range (at most 366 days), bucket (day/week/month) and presets: completed, median and p90 time to confirm, rejection and discrepancy rates, a stacked bar chart of issued / transferred / returned per period (focusable bars, tooltip, legend, data table), top categories, idle assets and utilisation |
| Team | `team_overview`: seats used against the plan limit, pending invitations, counts by role, assets held, removed members on request. A *Manage* dialog follows the role matrix in [team.md](api/team.md): owners and admins edit department, job title and employee code; roles (admins: manager ↔ member only; owners: also admin); suspend, remove and reactivate (with a warning when the person holds assets); owner-only **transfer ownership** confirmed by typing the person's name. Actions the caller may not take are hidden and the reason is shown |
| Departments and locations | Archive and restore (`archive_*` / `restore_*` RPCs), with a *show archived* toggle |
| Import / export | Choose a CSV → parsed in the browser (strict UTF-8, BOM stripped, separated by commas, semicolons or tabs, header names matched case-insensitively, unknown columns dropped with a notice, empty lines skipped, at most 1000 rows) → `import_assets` dry run → summary and per-row error table → **Import** with the same `import_id` → result. A new file gets a new `import_id`; re-checking the same file keeps it, so a retry never creates duplicates. Template download. Export via `export_assets`, optionally with archived assets |
| Settings | Plan and usage from `billing_status` (tier, status, members and assets against the limits) and a Branding card (logo upload/replace/remove, brand colour with preview and contrast hint). On a free plan the card explains that branding needs Pro and keeps stored values |
| Asset photos | Add (up to 10), remove and set the main photo on the asset detail page (managers) |
| Account | Profile summary and **Delete account**: `account_deletion_preflight` blockers (with links to fix them), organizations that will be archived and pending handovers that will be cancelled or rejected, typed `DELETE`, then the `delete-account` function and sign-out |

### CSV downloads

Report and export CSVs are written **in the browser from the JSON rows** rather than requested from
PostgREST with `Accept: text/csv`. The rows are already loaded for the table, the header row uses the
documented column order (`REPORT_COLUMNS` / `EXPORT_COLUMNS` in `src/lib/reportFilters.ts`), and
writing it ourselves lets us add the formula-injection guard. Table RPCs are read in pages of 1000
rows (`Range`) so PostgREST's `max-rows` cap never truncates a report or an export.

### Role gating

Manager-only pages (Discrepancies, Reports, Analytics, Import) are hidden from the navigation for
members and guarded by `RequireRole`; the RPCs refuse them anyway. Members still see Handovers (their
own, by RLS), handover details and receipts they are party to, Team (emails hidden by
`team_overview`), Settings read-only and their Account.

### Tests



`npm test` runs unit tests for the error mapping, the asset and handover query builders (including
PostgREST escaping and organization-time-zone date ranges), report filter building and validation,
CSV writing and import parsing, the import flow states, analytics range validation and chart data
shaping, the team role matrix, navigation gating, upload validation, receipt states, label layout
and pagination, config validation, and form and settings validation. Component tests cover the
login form, the asset form, the role guard, the member dialog's role gating, the import flow
(dry run, row errors, confirm with the same import id) and the chart's accessible labels.

## Planned

- Creating, accepting and returning handovers stays in the Android app (it needs a physical
  inspection, photos and signatures on the spot). There are no plans to add it to the web.
- Notifications inbox and realtime updates (`notifications`, `mark_notifications_read`).
- Export for plain members (the RPC allows it; the import/export page is manager-only for now).
- Profile editing (name, phone, avatar) on the web.
- Dark theme (tokens already exist in the Android theme).
- `https://<domain>/a/<token>` deep-link resolution page once the domain is chosen.
