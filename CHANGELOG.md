# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project aims to follow [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

Work in progress towards 0.1.0. Milestones M0 to M5 and the Phase 2 and Phase 3 features are
merged; the app is in device testing with optimized preview builds.

### Security

- **An inviter could create an account in someone else's name.** The link shown to the inviter was the
  emailed one, and it was taken as proof of the invited inbox. Now they are two links. The emailed one still
  joins in one step; with a shared one the person confirms their address first. Invitations that are
  already out keep working, with that confirmation.
- Only the owner can invite someone as an admin, or resend such an invitation. An admin could do it before.
- Pending invitations end when their inviter is suspended, removed, demoted or leaves. Those that are already in
  that state are revoked by the migration.
- Joining an organization needs a confirmed email address.
- Someone who was removed at the very moment they accepted a handover could end up holding the asset.
- The time zone of an organization is checked by the database; a wrong one stopped every handover from
  completing. Unusable ones become UTC.
- Joining and inviting the same person again at the same time could fail with a deadlock.
- A tag without signing keys no longer publishes an unsigned `handover.apk`; the release fails.

### Changed

- **New design for the whole Android app:** cobalt, ink and coral colours, the Onest typeface, drawn
  pictures for each kind of asset, and one recurring image: two people joined by a thread, with the item
  on its way. Every screen was rebuilt on it, in light and dark.
- **New bottom bar:** Home, Assets, Scan, Handovers, Profile. Activity moved behind the bell on Home.
- Home greets you and puts the first handover waiting for you on top.
- Accepting is a slide, or a tap and a second tap to confirm, so it cannot happen by accident; it stays a button
  for screen readers and when animations are off. Rejecting asks for the reason in one step.
- A finished handover prints its receipt; until the server has recorded it, the page says so.
- Asset details show who has had the item, and scanning offers "Details" and "Hand over" at once.
- Profile: totals, and a choice between light, dark and following the phone.
- One word for each state everywhere: "Not sent yet" until the server has a record, "Refused" when it did not accept it,
  "Could not be sent" with Retry when it failed for another reason.
- One record that never gets through no longer keeps other records from being sent; only later work on the same asset
  waits for it.
- "Get started" at the end of the introduction opens "Create your account"; "Skip" still opens sign-in.
- After sign-up the app no longer claims that an email was sent when the address may already have an account.
- Dependencies: Kotlin 2.5.0, KSP 2.3.16, Ktor 3.6.3, ZXing 3.6.0, AndroidX Core 1.20.0 and new major versions of
  the GitHub Actions, with the open-source Gradle cache.
- The push notification status is corrected: only the server side exists; the Android app does not receive push yet.

### Added

- **Assets:** answer a handover from the scanner or the asset, open a receipt from the list of who has had it, see how
  many assets a filter shows, and whom to ask for an item.
- **Handovers:** search over asset, tag, serial number, person and receipt number; deadlines, receipt numbers and open
  problems in the list; a strip of times on the receipt.
- **Signature:** type your full name instead of drawing. The receipt PDF labels both "Signature".
- A condition worse than the sender recorded is reported as a problem automatically.
- A signature is removed, and the page says so, when something it stood for changes after signing.
- **Cancel handover** also works before it is sent.
- **Handovers:** a filter for completed handovers with open problems.
- An unfinished handover is offered again when you start a new one.
- **Home:** unsent and refused records with a way to each, and "Add your first asset" for managers of an empty
  organization.
- **Sign-in:** send the confirmation link again, and open an invitation by pasting its link, its code
  or the whole message. An
  invitation for another address offers to sign out and use that one.
- **Profile:** change your name.
- **M1, authentication and organizations:** email sign-up and sign-in, onboarding, create
  organization with departments, invitations by link, join, roles.
- **M2, assets:** asset register with photos, QR labels (share and print), in-app QR scanner,
  `handover://a/<token>` links, offline creation through the outbox, pull sync.
- **M3, handover engine:** `submit_handover` / `respond_to_handover` RPCs for issue, transfer and
  return, two-party confirmation, conflict rules, pending-handover expiry (pg_cron).
- **M4, handover flows in the app:** create, inspect, accept or reject, return, history, success
  screen; Room schema v4 and v5.
- **M5, receipts and dashboard:** server-generated PDF receipts with SHA-256 hash (pg_net trigger,
  `generate-receipt` Edge Function); React web dashboard on Vercel.
- **Phase 2:** team management, push notifications (`send-push`), reports.
- **Phase 3:** CSV import and export, organization branding, Google Play Billing
  (`verify-play-purchase`, `play-rtdn`).
- **Account deletion:** soft delete that anonymizes the person and keeps the ledger; blocked while
  the person holds assets or is the sole owner of an organization with other members.
- **Email invitations:** server-side invitation email (`send-invitation-email`, Resend), public
  `/invite/<token>` landing page, one-step join for new users from the emailed link
  (`accept-invitation-signup`, no confirmation email), resend with a fresh token, App Links and Play Install Referrer support.
- **Motion system:** spring tokens derived from damping ratio and stiffness, shared transitions,
  press feedback; reduced-motion support.
- **Testing:** Robolectric suite; Android E2E workflow running instrumented tests and 18 Maestro
  flows on an emulator against a local Supabase stack, with PASSED / FAILED / NOT RUN reporting;
  Edge Function checks in CI.
- **Preview build type:** release-optimized (R8, not debuggable), debug-signed tester APK;
  `androidx.profileinstaller`.

### Fixed

- After inviting someone, the app says so when the email could not be sent, instead of leaving "Invitation sent".
- Handovers says that it is loading, or that nothing could be loaded, instead of "Nothing needs your action".
- The scanner gives no reason against a handover before the server has answered.
- Members saw "Not assigned" on an asset whose holder they may not see.
- The asset form asks before it drops unsaved input, and the scanner and the list say when their data is old.
- Being offline when the login expires no longer signs you out, and nothing is sent without a valid login. Records that
  an earlier version wrongly marked as refused for that reason are sent again automatically.
- Another account's unsent records on this phone are never shown, changed or sent by the next person who signs in. One
  page says how many are left: sign in with the other account to send them, or delete them after a second question.
- An answer that is made again has its own signature file.
- Saving an asset form changes only what you changed, not what someone else changed in the meantime.
- Offline work is never stuck: editing a refused change corrects and resends it, changes that do not build on
  a refused one are sent, and discarding drops nothing until the server's version has been read.
- Signing out and deleting the account warn when records on the phone never reached the server.
- Unfinished handovers and answers are no longer deleted without a question when someone else signs in on the phone,
  and signing out or deleting the account says how many there are.
- Unsent and refused handovers were called "Waiting for response".
- The handover wizard crashed when there was nobody to hand to.
- "Handover sent" and "on record" appear only after the server has confirmed; before, the page says "Saved on this
  phone". The app says "problems" everywhere instead of "discrepancies".
- A double tap could open a screen twice or close Home and leave an empty page.
- Accessibility: contrast, visible keyboard focus, headings, announcements, and layouts at double-size text and in
  landscape.
- A field's validation error (for example "This field is required.") stayed red while the user
  typed the fix, until the next submit. Every form now hides a field's error as soon as that
  field is edited: forgot and set-new password, invitation sign-up, create organization, join,
  invite members and the asset form (sign-in and sign-up already did).
- QR scanner crashed on open in optimized builds: R8 stripped ML Kit's component registrars.
- The release build failed at R8 minification (missing `j2objc` annotation class).
- "Add asset" button exposed no accessibility label.
- Organization form pre-filled a time zone (e.g. `Etc/UTC`) that it then rejected.
- `plan_limit` returned unlimited for a lapsed subscription.
- SQL lint: volatility of report and billing helpers, typed jsonb defaults, static SQL for asset
  holdings; `service_role` grants revoked where intended.

### Foundations

- Repository documentation: README, contributing guide, code of conduct, security policy,
  changelog, architecture overview and documentation index.
- GitHub issue forms, pull request template, CODEOWNERS and Dependabot configuration.
- Technical design document ([docs/HANDOVER_PROPOSAL.md](docs/HANDOVER_PROPOSAL.md)).

#### Milestone M0: foundations

**Android**

- Gradle multi-module project with a version catalog and convention plugins in `build-logic`
  (application, library, Compose, feature, Hilt, Room, JVM library).
- Modules `app`, `core:model`, `core:common`, `core:designsystem`, `core:database`,
  `core:network` and `core:testing`.
- `app`: Hilt application, single activity and a bottom-navigation shell with five top-level
  destinations (Home, Assets, Handovers, Activity, Profile). The destinations have no screens yet.
- `core:model`: domain enums that mirror the database enums, with wire-value mapping and tests.
- `core:common`: `Outcome`, `AppError` and `RuleCode` (server error codes), injectable
  dispatchers, `Clock` and `IdGenerator` for client-side `client_id` values.
- `core:designsystem`: Material 3 theme (colours, typography, spacing, status colours, light and
  dark) and shared components (buttons, text field, status chip, surfaces, loading/empty/error
  states).
- `core:database`: Room database with an outbox for unsent writes and per-table sync cursors,
  exported schema, and an instrumented DAO test.
- `core:network`: Supabase client configuration (Auth, PostgREST, Storage, Functions) and mapping
  of server errors to `AppError`, with tests.
- `core:testing`: main-dispatcher rule and time fakes.

**Supabase**

- Enum types for roles, statuses, conditions, handover types and plans.
- `private` schema helpers: random tokens, SHA-256, `updated_at` maintenance and a trigger that
  forbids mutation of append-only tables.
- Tenancy tables: `profiles`, `organizations`, `departments`, `organization_members`,
  `organization_invitations`, `locations`, `subscriptions`; profiles are created and kept in sync
  from `auth.users`.
- Row-level security on every table, membership and role helper functions, and column-level
  grants.
- Append-only `audit_logs` written by a generic trigger on business tables, with redaction of
  sensitive columns.
- pgTAP tests for the schema, cross-tenant isolation, audit trail and triggers.

**CI**

- GitHub Actions workflow for the Android build, unit tests and lint.
- GitHub Actions workflow for database lint and pgTAP tests.

[Unreleased]: https://github.com/hassan-pk/handover/commits/main
