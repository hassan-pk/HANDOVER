# Testing

Handover has five layers of automated tests:

| Layer | Where | Runs in CI |
|---|---|---|
| Database (pgTAP) | `supabase/tests/database` | `Database` workflow (`supabase test db`) |
| Edge Functions (Deno unit tests) | `supabase/functions/**/*_test.ts` | locally: `cd supabase/functions && deno task check && deno task test` |
| Android unit / Robolectric tests | `android/**/src/test` | `Android` workflow (`testDebugUnitTest`) |
| Android screen drawings | `android/**/*ScreensRobolectricTest` (`ScreenTest`) | same task; every screen in light, dark and double-size text (some also on a 320 dp phone or with motion), written to `build/outputs/screens/`. Fails when a control has no name or is smaller than 48 dp |
| Desk and website end-to-end | `web/e2e/` ([README](../web/e2e/README.md)) | locally: real browsers against a local Supabase stack |
| **Android end-to-end** (this document) | `.maestro/`, `android/**/src/androidTest`, `scripts/e2e/` | `Android E2E` workflow, on an emulator |

Rules for reporting results (they apply to every layer):

- A feature is never "tested" because the project compiles. It is tested when a test that exercises
  it ran and passed, and the report says so.
- Every result is one of **PASSED**, **FAILED** or **NOT RUN** (with the reason). The E2E job
  summary is built from the JUnit reports only; anything expected but missing from a report is
  NOT RUN, never PASSED.
- Failures keep their evidence: screenshots, logcat, Supabase and Edge Function logs, test reports.

## The E2E pipeline (`.github/workflows/android-e2e.yml`)

Runs on pushes to `main` and `claude/**`, on pull requests (when `android/`, `supabase/`,
`.maestro/`, `scripts/e2e/` or the workflow change), and on demand. It is **hermetic**: it starts its
own Supabase stack and never needs a production secret.

```
ubuntu-latest (KVM enabled)
├─ supabase start                      local Postgres + Auth + Storage + Kong; all migrations applied
├─ scripts/e2e/serve-functions.sh      supabase functions serve (generate-receipt, delete-account,
│                                      send-invitation-email, accept-invitation-signup, …)
│                                      + Vault secrets for the receipt and invitation-email pg_net calls
├─ scripts/e2e/seed.sh                 test users and data through the Auth admin API and the RPCs
├─ scripts/e2e/verify-backend.sh       receipts, delete-account and invitations, end to end (no device)
├─ ./gradlew assembleDebug assembleDebugAndroidTest :app:lintDebug
│      SUPABASE_URL=http://10.0.2.2:54321, SUPABASE_ANON_KEY=<local anon key>
├─ reactivecircus/android-emulator-runner (API 34, google_apis, x86_64, pixel_6, animations off)
│   └─ scripts/e2e/run-on-emulator.sh
│        1. ./gradlew connectedDebugAndroidTest     Room migration + DAO tests (core:database)
│        2. adb install app-debug.apk
│        3. scripts/e2e/run-maestro.sh               all Maestro flows, on the preview (R8) APK
│        4. adb logcat (streamed + final `logcat -d`)
├─ scripts/e2e/summarize.py           job summary: PASSED / FAILED / NOT RUN per test and flow
└─ artifacts (always uploaded)
     e2e-instrumented-reports   android/**/build/reports/androidTests, outputs/androidTest-results
     e2e-maestro                build/maestro: report.xml, screenshots, per-flow debug output
     e2e-logs                   build/e2e: logcat, Supabase container logs, functions-serve.log,
                                pg_net responses, stage logs, receipt PDF, summary.md
```

The job fails if the backend checks or any emulator stage (instrumented tests, install, Maestro)
failed. Each stage still runs when an earlier one failed, so one failure does not hide the others.

### How the app reaches the local stack

- `core:network` reads `SUPABASE_URL` / `SUPABASE_ANON_KEY` from the environment when
  `local.properties` does not set them. CI builds with `http://10.0.2.2:54321` (the emulator's alias
  for the host's loopback) and the local anon key.
- Android blocks cleartext HTTP by default. **Debug builds only** add
  `android/app/src/debug/res/xml/network_security_config_debug.xml`, which allows cleartext to
  `10.0.2.2` and `localhost` and nothing else. Release builds are unchanged (HTTPS only).

### Receipts on the local stack

The push migration (`20261220000001_push.sql`) installs a `pg_net` trigger,
`handovers_request_receipt`, that calls `generate-receipt` when a handover becomes `completed` or
`rejected`. It reads two Vault secrets and does nothing until they exist. `serve-functions.sh`:

1. generates a throw-away `RECEIPT_WEBHOOK_SECRET` (in `build/e2e/functions.env`, never uploaded);
2. starts `supabase functions serve --no-verify-jwt` with it (the functions authenticate callers
   themselves, as in production);
3. creates the Vault secrets `handover_functions_url = http://supabase_kong_handover:8000/functions/v1`
   (Kong's address **inside** the Docker network, which the database container can reach; the host's
   `localhost` would point at the DB container itself) and `receipt_webhook_secret`.

`push_webhook_secret` is deliberately not set: `send-push` needs Firebase credentials, so the push
trigger stays a no-op.

### Invitation emails on the local stack

`serve-functions.sh` also generates `INVITE_WEBHOOK_SECRET` and creates the Vault secret
`invite_webhook_secret`, so `create_invitation` / `resend_invitation` really call
`send-invitation-email` through pg_net. `RESEND_API_KEY` is deliberately **not** set: CI never sends
email. The function then records `email_status = 'not_configured'`, `email_error =
'RESEND_NOT_CONFIGURED'`, which `verify-backend.sh` asserts (that proves pg_net → function →
database). Sending through Resend itself is covered by the Deno tests with a fake `fetch`
(`supabase/functions/send-invitation-email/*_test.ts`); a real delivery is a manual check after
deployment (docs/ops/email.md §5).

**The mailbox.** An invitation has two tokens: one for the inviter to share and one that only the email
carries ([api/team.md](api/team.md)). No API returns the second one, and CI sends no email, so `seed.sh`
installs `public.e2e_mailbox`: a trigger on pg_net's queue records the token on its way to
`send-invitation-email`. Only the local service-role key can read it. Reading it stands for opening the
invited inbox. It exists in the local stack only and is not a migration; it stays empty unless
`serve-functions.sh` has run.

Backend checks added for invitations (`build/e2e/backend-junit.xml`):

| Check | Proves |
|---|---|
| `invitation_email_not_configured` | `create_invitation` returns `email_status: queued`; the function records `not_configured` / `RESEND_NOT_CONFIGURED`; the emailed token differs from the inviter's, and no row of `net._http_response` or `audit_logs` contains either |
| `invitation_public_preview_anon` | the anon key previews the invitation: organization, masked address, no `email` key; only the emailed link answers `email_confirmation_required: false` |
| `invitation_resend_rate_limited` | resending right after creating is refused with `RATE_LIMITED` |
| `accept_invitation_signup` | with the **emailed** token, `accept-invitation-signup` creates a confirmed account for a new address (sign-in works at once, no confirmation email) and joins it; for an address with an account both links answer `409 ACCOUNT_EXISTS` |
| `invitation_inviter_token_proves_nothing` | with the token the **inviter** received: `409 EMAIL_CONFIRMATION_REQUIRED`, the account is unconfirmed, sign-in is refused, nobody joined and the invitation is still pending |
| `invitation_shared_link_join` | the same link joins after the real confirmation email (read from Mailpit) was opened; a second attempt with another password did not change the waiting account's password |

For receipts, `verify-backend.sh` proves the wiring: it completes and rejects handovers
through the RPCs and waits for `receipt_path` / `receipt_sha256` to appear, with no manual call to
the function, then checks the stored PDF's SHA-256. If it fails, `pg_net-responses.txt` (last
`net._http_response` rows) and `functions-serve.log` in `e2e-logs` show why.

### Seeded data (`scripts/e2e/seed.sh`)

Every run uses fresh addresses (`e2e-<role>-<RUN_ID>@example.com`, password in `seed.env`), so the
script can run again on the same stack. Everything goes through public interfaces, so seeded state
passes every business rule:

| Account | Created by | State |
|---|---|---|
| owner | Auth admin API (confirmed) | owner of `E2E Org <RUN_ID>` (created with `create_organization`, departments IT, Operations) |
| member, member2 | Auth admin API | members, joined with `create_invitation` + `accept_invitation` |
| founder | Auth admin API | no organization (flow 02 creates one) |
| joiner | Auth admin API | no organization (flow 03 joins by link) |
| tz | Auth admin API | no organization (flow 16) |
| new | **the app** (flow 01) | signs up in the app, confirmed by the flow |
| signup | **the app** (flow 17) | invited by the owner; signs up from the emailed link in the app (no account before) |
| shared | **the app** (flow 17) | the same with a shared link; confirmed by the flow |
| existing | Auth admin API | no organization; invited by `verify-backend.sh`, which expects `ACCOUNT_EXISTS` |

The seeded organization gets a manual `business` plan grant (service role, as sales would do), so the
free plan's 3-member limit does not interfere. The owner also creates `QR Laptop <RUN_ID>` with
`create_asset`; its `qr_token` drives flow 05.

## Maestro flows (`.maestro/`)

```
.maestro/
├─ config.yaml          workspace config: flows/*, fixed order
├─ flows/               one file per scenario (the JUnit test name is the file name)
├─ subflows/            fresh_start, login, login_no_org, sign_in, fill_asset_form, open_add_asset
└─ scripts/             JavaScript backend assertions (Maestro `runScript` + `http`)
```

- `appId: com.handover.app.debug` (the debug build's application id).
- Elements are selected by the **exact visible text or content description** from the app's
  `strings.xml` (e.g. "Welcome back", "Add asset", "Add department"). Typographic apostrophes are
  matched with a regex dot ("You.re invited").
- The signed-in main shell is detected by the bottom navigation's "Profile" tab (M4 replaces the
  Home screen's texts).
- The app follows the emulator's animator scale 0 as reduced motion ([android/motion.md](android/motion.md)):
  springs snap, the slide to accept is a button, fades last 150 ms.
- `fresh_start` leaves the introduction with "Skip", which leads to "Welcome back"; "Get started" on its last
  page opens "Create your account".
- Bottom-navigation tabs are selected by their label; "Assets" with `rightOf: "Home"`, because
  M4's Home screen has an "Assets" section header too.
- `subflows/fresh_start.yaml` retries the clear-data launch once: on a busy CI emulator Android
  sometimes kills the freshly started process ("start not valid") and leaves the splash up.
- Each flow starts from a cleared app (`fresh_start`) and signs in through the UI; it does not
  depend on another flow's state, only on the seed.
- Backend assertions run in Maestro's JavaScript, which executes **on the host**, so the scripts
  call `API_URL` = `http://localhost:54321` (the app on the emulator uses `10.0.2.2`).
- `takeScreenshot` at every key step; Maestro also saves a screenshot and the view hierarchy when a
  step fails (`build/maestro/artifacts`, `build/maestro/debug`).
- CI emulators are slow: waits use `extendedWaitUntil` with generous timeouts.

| Flow | What it proves | Backend assertion |
|---|---|---|
| `01_registration` | sign up → "Check your email"; an unconfirmed account is refused; after confirmation (admin API, same effect as the e-mailed link) sign-in reaches organization setup | user exists and was unconfirmed |
| `02_organization_setup` | create organization with two departments (time zone left at the pre-filled device zone) → "Invite your team" → Done → main shell | org, departments, owner membership, time zone set |
| `03_invite_join` | owner creates an invitation in Profile › Invite people → "Couldn’t email …", since the test server has no mail key, then the **Share link** fallback (share sheet dismissed); a signed-in user without an org opens `handover://invite/<token>` for their own address and is joined without a tap | pending invitation; new active member |
| `04_asset_creation` | add asset with fields → recorded (server tag `AST-…`, QR label) → in list | exactly one row, tag, QR token, serial |
| `05_qr_deep_link` | `handover://a/<qr_token>` resolves to Asset details; an unknown token shows "Not in your organization" | (seeded asset) |
| `06`–`10`, `14` | handover initiation, acceptance, rejection, return, receipt, conflicting handovers (see below) | handover status, receipt |
| `11_offline_asset` | airplane mode → asset saved on the phone as "Not sent yet" and absent from the server → network back → recorded | 0 rows offline, 1 row after |
| `12_duplicate_submission` | "Save asset" tapped twice quickly → one asset | exactly one row |
| `13_member_permissions` | a member sees assets but no "Add asset", no Edit / More actions, no "Invite people" | member `create_asset`, direct insert and `create_invitation` are refused |
| `15_accessibility_labels` | the main actions expose their label to accessibility services ("Add asset") | — |
| `16_timezone_default` | an organization can be created with the time zone the form pre-fills | — |
| `17_invite_signup` | fresh install state, signed out. Emailed link: "You’re invited to join <org>" with the masked invited address; name + password → "Join <org>" → main shell, with no confirmation email. Shared link: also asks for the address and refuses another one → "Create account" → "Check your email"; sign-in is refused until the address is confirmed (admin API), then the waiting invitation is accepted → main shell | both are active members with the invited role; the second account was unconfirmed |

**QR scanning with the camera** cannot be automated on an emulator (its camera cannot see a printed
label). It is reported as NOT RUN; flow 05 covers everything after the decode (the QR content is the
same `handover://a/<token>` link).

**Handover flows** (`06_handover_initiation`, `07_receiver_acceptance`, `08_rejection`, `09_return`,
`10_receipt_generation`, `14_conflicting_handovers`) use the texts of
`feature/handover` ([android/handover-flows.md](android/handover-flows.md)): Asset details ›
Hand over / Return → wizard (Receiver › Inspection › Review › "Confirm handover") → "Handover sent",
which appears only once the server has confirmed;
Handovers tab → handover › "Inspect and respond" → Continue → "Accept", or "Reject and say why"
with a reason → "Your answer is part of the record.";
`handover://h/<id>` → receipt card ("Receipt <number>", "Open PDF"). State they need (a pending or
completed handover) is prepared through the M3 RPCs as the seeded users
(`m4_handover_via_api.js`), and results are checked on the server (`m4_assert_handover.js`).

The email's link is the App Link `https://<web>/invite/<token>`; it opens the same screen as
`handover://invite/<token>`. The emulator cannot verify the App Link (the CI debug key is not in
`assetlinks.json`, and the emulator has no route to the web app), so the flows use the app's scheme;
the https parsing and host check are covered by `DeepLinksTest` and `InviteLinksTest`.

## Running locally

Prerequisites: Docker, the Supabase CLI, JDK 21, the Android SDK with an emulator (or a device),
`jq`, and Maestro 2.13.0 (`curl -fsSL https://get.maestro.mobile.dev | MAESTRO_VERSION=2.13.0 bash`).

```bash
supabase start                                  # from the repository root
scripts/e2e/serve-functions.sh                  # needed by receipts, delete-account, invitations (flow 17)
scripts/e2e/seed.sh                             # writes build/e2e/seed.env
scripts/e2e/verify-backend.sh                   # optional: receipts, delete-account, invitation checks

# Build against the local stack (an emulator reaches the host as 10.0.2.2)
cd android
SUPABASE_URL=http://10.0.2.2:54321 \
SUPABASE_ANON_KEY="$(sed -n 's/^ANON_KEY=//p' ../build/e2e/seed.env)" \
  ./gradlew installDebug
cd ..

scripts/e2e/run-maestro.sh                      # all flows, results in build/maestro
scripts/e2e/run-maestro.sh --include-tags assets            # a subset
MAESTRO_TARGET=.maestro/flows/04_asset_creation.yaml scripts/e2e/run-maestro.sh   # one flow
```

`local.properties` wins over the environment variables: comment out `supabase.url` / `supabase.anonKey`
there (or point them at the local stack) before building. On a physical device use
`adb reverse tcp:54321 tcp:54321` and `SUPABASE_URL=http://localhost:54321` (also allowed in debug).

`scripts/e2e/run-on-emulator.sh` runs the whole device part (instrumented tests, install, Maestro,
logcat) against whatever device `adb` sees, exactly as CI does.

## Adding a flow

1. Create `.maestro/flows/NN_name.yaml` with `appId: com.handover.app.debug` and `tags:`.
2. Start with `runFlow: ../subflows/login.yaml` (env `EMAIL`) or `login_no_org.yaml`, or
   `launchApp: clearState: true` for signed-out scenarios.
3. Select elements by the exact text in `strings.xml` (check the module's `res/values/strings.xml`),
   or by content description for icon buttons. Prefer `extendedWaitUntil` over `assertVisible`
   right after navigation or network calls.
4. Assert on the server, not only on the screen: add a script in `.maestro/scripts/` (copy the
   `call` / `must` / `signIn` helpers at the top of an existing one) and call it with `runScript`.
5. `takeScreenshot` at the key states.
6. Add the file name to `flowsOrder` in `.maestro/config.yaml`; seed new data in `scripts/e2e/seed.sh`
   (through the RPCs, as a real user) and export it in `seed.env`.
7. Check the syntax: `maestro check-syntax .maestro/flows/*.yaml .maestro/subflows/*.yaml`.

## Maestro MCP (AI-assisted exploration)

Maestro ships an MCP server: `maestro mcp` exposes device and automation commands (view hierarchy,
tap, input, screenshots, run a flow) over STDIO to MCP clients such as Claude Code:

```bash
claude mcp add maestro -- maestro mcp
```

With an emulator running and the app installed (as above), an agent can inspect the live hierarchy
to find the exact texts to select, try steps interactively, and then write them down as a flow in
`.maestro/flows`. The flow file in the repository, run by CI, remains the test of record.

## Status on 2026-12-26

Run [51889659017](https://github.com/hassan-pk/HANDOVER/actions/runs/51889659017) on `main` (commit `1345355`), with the
preview (R8) build: 37 passed, 0 failed, 1 not run.

| Suite | Result |
|---|---|
| Maestro | 18 of 18 flows PASSED |
| Instrumented (`core:database`) | 11 of 11 PASSED |
| Backend checks (receipts, account deletion) | 8 of 8 PASSED |
| QR scan with the real camera | NOT RUN: the emulator camera cannot see a label |

Not covered by any automated run on a device: a login that expires while offline, a second person signing in
on the same phone, updating an installed older version, and the release workflow. The first two have unit
tests with the real login library.

## App issues found by the E2E suite

1. **"Add asset" button has no accessibility label.** Fixed: the button was replaced in the redesign and
   the flow finds it by name. As found: Assets tab, signed in as a manager: the
   extended FAB draws "Add asset", but its node in the accessibility hierarchy (what TalkBack and
   UI automation read) is a clickable element with no text and no content description.
   Expected: the node is labelled "Add asset". Actual: unlabelled; selecting it by text fails.
   Evidence: flow `15_accessibility_labels`, artifact `e2e-<variant>-maestro`
   (`debug/15_accessibility_labels/screen-hierarchy/*.json`). Code:
   `feature/assets/.../list/AssetsListScreen.kt` (`ExtendedFloatingActionButton` with
   `text = { Text(stringResource(R.string.assets_add)) }`). Observed on API 34 with animations
   disabled.
2. **Organization form pre-fills a time zone it then rejects.** Fixed; flow 16 passes. As found: Organization setup › Create an
   organization on a device whose zone is `Etc/UTC` (the CI emulator): the Time zone field is
   pre-filled with `Etc/UTC` (`ZoneId.systemDefault()`), and "Create organization" fails with
   "Choose a time zone from the list." because `TimeZones.all` drops every `Etc/*` id.
   Expected: the pre-filled zone is accepted (or a valid equivalent such as `UTC` is pre-filled).
   Actual: the user must edit the field before they can continue. Evidence: flow
   `16_timezone_default`, screenshot `debug/16_timezone_default/screenshots/*`. Code:
   `feature/organization/.../create/CreateOrganizationViewModel.kt` (`TextFieldState(ZoneId.systemDefault().id)`
   and `TimeZones.all`).

Not app bugs, handled in the harness: system "isn't responding" dialogs and a process killed right
after a data clear on the busy emulator (`fresh_start.yaml` retries), and the `assembleDebugAndroidTest`
of all ~15 modules running D8 out of heap (only modules with `src/androidTest` are built).
