# Security Policy

Handover stores records that people rely on as evidence of who holds what. Security reports are
taken seriously and are very welcome.

## Supported versions

Handover is in pre-release development and has not published a release yet. Security fixes are
applied to the `main` branch only.

| Version | Supported |
|---|---|
| `main` (pre-release, 0.x) | Yes |
| Anything else | No |

Once versioned releases exist, this table will list which ones receive security fixes.

## Reporting a vulnerability

**Please do not report security vulnerabilities through public issues, discussions or pull
requests.**

Report them privately through GitHub Security Advisories:

1. Go to the repository's **Security** tab.
2. Click **Report a vulnerability**.
3. Describe the issue, the affected component (Android app, database, storage, Edge Function),
   steps to reproduce, and the impact you expect.

Direct link: <https://github.com/hassan-pk/handover/security/advisories/new>

What to expect:

- An acknowledgement of your report, normally within a few days.
- An assessment and, if confirmed, a fix developed privately in the advisory.
- Credit in the published advisory, unless you prefer to remain anonymous.

Please give a reasonable amount of time to fix the issue before any public disclosure, and do not
access or modify data that is not yours while investigating.

## Scope

Areas of particular interest:

- **Tenant isolation and row-level security.** Any way for a user of one organization to read or
  write another organization's data, or for an anonymous user to read anything, through PostgREST,
  RPC functions, Storage or Realtime.
- **Ledger integrity.** Any way for a client to change transfer state, asset holders, history or
  audit rows other than through the server functions, or to modify or delete append-only records.
- **QR tokens and deep links.** QR codes carry only a random, rotatable token (not the asset ID).
  Resolving a token must require an authenticated member of the owning organization. Reports of
  token prediction, enumeration or information leaks on resolution are in scope.
- **Storage.** Buckets are private and paths are scoped by organization. Unauthorized access to
  photos, signatures or receipts, or overwriting insert-only objects, is in scope.
- **Invitations and accounts.** Only the link in the invitation email proves that someone reads the
  invited inbox. Any way for an inviter, or anyone else who was given a copied link, to get a confirmed
  account for an address that is not theirs, to join with an unconfirmed one, or to grant a role they may
  not grant ([docs/api/team.md](docs/api/team.md)).
- **Secrets.** The app must ship only the Supabase anon key. Any exposure of service-role keys or
  other server secrets is in scope.

- **Handover Desk.** Signing links for people without an account (single use, 14 days, only their hash is
  stored), and any way to end or fake custody without the record saying so
  ([docs/desk.md](docs/desk.md)).

All of these are built, except that the Android app does not receive push yet (see the
[roadmap](README.md#roadmap)). The rules live in [supabase/migrations](supabase/migrations) and their
tests in [supabase/tests](supabase/tests).

Known limit: as with every email sign-up, anybody can register an address that is not theirs. The account
stays unusable until the confirmation email is opened, so a person who confirms an account they did not
create should set a new password with "Forgot password".

Out of scope: vulnerabilities in third-party services themselves (Supabase, Google, GitHub) that
should be reported to those vendors, denial-of-service through volume, and findings that require a
rooted or already compromised device.
