# Web dashboard (Phase 3)

The web dashboard is for owners, admins and managers who work at a desk. They can browse assets,
print QR labels, see the team and change organization settings. It is a static single-page app in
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
- **Caching:** files under `/assets/` have content hashes in their names and can be cached forever.
  Do not cache `index.html`.
- **HTTPS is required.** The app uses `crypto.randomUUID()` and the clipboard API, which browsers
  only allow in secure contexts (`localhost` counts as secure).
- Set the two `VITE_…` variables in the host's build settings and rebuild whenever they change.
- Recommended headers: `Content-Security-Policy` with `connect-src 'self' https://<project>.supabase.co`
  and `img-src 'self' data: https://<project>.supabase.co` (data URLs are needed for QR codes, the
  Supabase URL for signed photo URLs), `frame-ancestors 'none'`, and
  `Referrer-Policy: strict-origin-when-cross-origin`.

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
  one hour. The URLs are refreshed every 45 minutes.
- **QR codes** encode `handover://a/<qr_token>`, an opaque random token. "Replace QR code" calls
  `rotate_qr_token` after a confirmation that explains old labels stop working.
- **Errors:** business-rule violations (`P0001` with a code such as `ASSET_TAG_TAKEN`) are mapped to
  plain-language messages in `src/lib/errors.ts`. The server's detail text is shown as the
  explanation. Raw SQL errors are never shown on their own.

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
| Team | Members with role, department, status and join date. Owners and admins also see pending invitations (with revoke) and can create invitations (role and department) |
| Settings | Organization name, time zone, receipt prefix, peer transfers, signature requirement, pending-handover expiry (owner/admin). Current plan. Create and rename departments (owner/admin) and locations (manager+) |

Layout: a left sidebar (a drawer below 1024 px), a top bar with the organization switcher and user
menu, a skip link, visible focus rings, labelled controls, and text plus colour for every status.
Colours follow the Android theme (`android/core/designsystem/.../Color.kt`). Filled buttons use
`#2A62B8` for AA contrast with white text.

### Tests

`npm test` runs unit tests for the error mapping, the search and filter query builder (including
PostgREST escaping), label layout and pagination, role gating, config validation, and form and
settings validation. It also runs component tests for the login form, the asset form and the
role guard.

## Planned

- Handover history, pending handovers and receipts (needs M3 to M5 on the backend). The Overview
  will gain a handover section then.
- Photo upload and removal from the web.
- Member management: role changes, department assignment, suspension (`update_member` RPC).
- Archiving departments and locations.
- CSV import and export of assets, and reports.
- Dark theme (tokens already exist in the Android theme).
- `https://<domain>/a/<token>` deep-link resolution page once the domain is chosen.
