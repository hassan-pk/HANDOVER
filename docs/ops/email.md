# Email setup (invitations and sign-up confirmations)

Handover sends two kinds of email:

| Email | Sent by | Needs |
|---|---|---|
| **Invitations** ("Sam invited you to join Acme") | the `send-invitation-email` Edge Function, through the **Resend HTTP API** | a Resend API key and a verified sending domain, four function secrets, two Vault secrets |
| **Sign-up confirmation, password reset** | **Supabase Auth** | custom SMTP (Resend SMTP) — the built-in mailer does not deliver to real users |

People who open the link **in the invitation email** need no confirmation email: that link exists
nowhere else, so it proves they own the address, and `accept-invitation-signup` creates their account
already confirmed. Everybody else needs Auth's emails: people who open a link that was **copied and
shared** (the inviter has it too, so it proves nothing about the inbox), people who sign up on their
own, and anyone resetting a password. **While invitation emails are not set up, every invitation is a
shared link**, so sign-up confirmation (section 6) has to work for new people to join.

> **Keep "Confirm email" switched on** (Supabase › Authentication › Sign In / Providers › Email), and
> leave "Allow unverified email sign-ins" off. With confirmation off, Supabase Auth accepts any address
> anybody types, with or without an invitation, and a shared link would be enough to join in someone
> else's name.

Nothing here is configured by the code: until these steps are done, invitations are still created
(and can be shared as a link from the app or the dashboard), and each pending invitation shows
**Email not set up** (`email_status = 'not_configured'`).

## 1. Resend account and sending domain

1. Create an account at <https://resend.com>.
2. **Domains › Add domain**: use a domain you control, preferably a subdomain such as
   `mail.example.com` (it keeps your main domain's reputation separate).
3. Add the DNS records Resend shows at your DNS provider, exactly as listed:
   - **MX** record on `send.<your domain>` (bounce handling),
   - **TXT** SPF record on `send.<your domain>` (`v=spf1 include:amazonses.com ~all`),
   - **TXT** DKIM record `resend._domainkey.<your domain>`,
   - recommended: a **DMARC** TXT record on `_dmarc.<your domain>`, e.g. `v=DMARC1; p=none;`.
4. Wait until Resend shows the domain as **Verified** (minutes to a few hours).
5. **API Keys › Create API key** with permission **Sending access**, restricted to that domain.
   Copy it once; it starts with `re_`.

Without a verified domain Resend only delivers to the account owner's own address
(`onboarding@resend.dev` sender), which is not enough for invitations.

## 2. Function secrets (Supabase › Edge Functions › Secrets, or the CLI)

```bash
supabase secrets set --project-ref <project-ref> \
  RESEND_API_KEY='re_…' \
  INVITE_FROM_EMAIL='Handover <invites@mail.example.com>' \
  INVITE_LINK_BASE='https://handover-web-brown.vercel.app' \
  INVITE_WEBHOOK_SECRET="$(openssl rand -hex 32)"
```

| Secret | Value |
|---|---|
| `RESEND_API_KEY` | the Resend API key. Unset → invitations are recorded as `not_configured` / `RESEND_NOT_CONFIGURED`. |
| `INVITE_FROM_EMAIL` | the sender, an address on the verified domain, optionally with a name: `Handover <invites@mail.example.com>`. Unset or malformed → `INVITE_FROM_NOT_CONFIGURED`. |
| `INVITE_LINK_BASE` | the web app that serves `/invite/<token>` (no trailing path). Defaults to `https://handover-web-brown.vercel.app`; must be `https`. |
| `INVITE_WEBHOOK_SECRET` | a random string (≥ 16 characters); the database sends it in `x-webhook-secret`. Keep the value for step 3. |

Never paste these values into code, issues or chat.

## 3. Vault secrets (database → function)

`create_invitation` and `resend_invitation` hand the new invitation to `send-invitation-email`
through `pg_net`, reading two Vault secrets (SQL editor, as `postgres`):

```sql
-- Shared with the receipt trigger; skip if it already exists.
select vault.create_secret('https://<project-ref>.supabase.co/functions/v1', 'handover_functions_url');
-- Same value as the function secret INVITE_WEBHOOK_SECRET.
select vault.create_secret('<the INVITE_WEBHOOK_SECRET value>', 'invite_webhook_secret');
```

To rotate: `update vault.secrets set secret = '<new>' where name = 'invite_webhook_secret';` and set
the same value with `supabase secrets set INVITE_WEBHOOK_SECRET=…`.

Without these two secrets invitations are recorded as `not_configured` /
`EMAIL_WEBHOOK_NOT_CONFIGURED` and no request is made.

## 4. Deploy the functions

When updating a project from before migration `20270101000001_invitation_security.sql`, apply the
migration first and deploy `accept-invitation-signup` right after. In between nothing is open: the old
function works for emailed links and answers "This invitation is not valid" for shared ones. The new
function needs the migration. `accept-invitation-signup` also uses `SUPABASE_ANON_KEY`, which Supabase
provides to every function.

```bash
supabase functions deploy send-invitation-email --no-verify-jwt --project-ref <project-ref>
supabase functions deploy accept-invitation-signup --no-verify-jwt --project-ref <project-ref>
```

Both authenticate callers themselves (`verify_jwt = false` in `supabase/config.toml`):
`send-invitation-email` accepts only the webhook secret or the service-role key;
`accept-invitation-signup` is called by people who have no session yet and is guarded by the
invitation token (checked by the database, at most 10 attempts an hour per invitation). Only the token
from the invitation email makes it create a confirmed account.

## 5. Check it

1. Invite yourself (another address you can read) from the dashboard's Team page or the app.
2. Within seconds the pending invitation shows **Email sent**. If it shows **Email failed** or
   **Email not set up**, the reason code is next to it (dashboard tooltip, `email_error` column):

| `email_error` | Meaning |
|---|---|
| `EMAIL_WEBHOOK_NOT_CONFIGURED` | Vault secrets of step 3 missing (or pg_net unavailable) |
| `EMAIL_QUEUE_FAILED` | pg_net refused the request; see the database logs |
| `RESEND_NOT_CONFIGURED`, `INVITE_FROM_NOT_CONFIGURED`, `INVITE_LINK_BASE_INVALID` | function secrets of step 2 |
| `RESEND_HTTP_401` / `403` | wrong or restricted API key |
| `RESEND_HTTP_422` | sender not on a verified domain, or a malformed address |
| `RESEND_HTTP_429` | Resend rate limit; resend the invitation a little later |
| `RESEND_TIMEOUT`, `RESEND_NETWORK` | Resend unreachable; resend later |

3. `send-invitation-email`'s logs (Supabase › Edge Functions › Logs) show one line per email with
   the invitation id and the outcome — never the token or the address.
4. `select id, status_code, left(content, 200) from net._http_response order by id desc limit 5;`
   shows the function's answers to the database.

## 6. Supabase Auth: custom SMTP (sign-up confirmation and password reset)

The default Supabase mailer only delivers to members of the Supabase project's team and is limited
to a couple of emails per hour, so **real users never receive sign-up confirmation or password
reset emails** until custom SMTP is set. Use Resend's SMTP relay with the same domain:

Supabase Dashboard › **Authentication › Emails › SMTP Settings** › *Enable custom SMTP*:

| Field | Value |
|---|---|
| Sender email | e.g. `no-reply@mail.example.com` (on the verified domain) |
| Sender name | `Handover` |
| Host | `smtp.resend.com` |
| Port | `465` |
| Username | `resend` |
| Password | a Resend API key (you may create a separate one for SMTP) |

Then raise **Authentication › Rate Limits › Rate limit for sending emails** from its default to
what you expect (e.g. 30–100 per hour). Send yourself a password reset to check.

## Android App Links (the invitation link opens the app directly)

The email links to `https://<web>/invite/<token>`. Android opens such links in the app without
asking only when the app's signing certificate is listed in
`https://<web>/.well-known/assetlinks.json`. That file is generated at build time from
`web/config/android-app-links.json`:

```json
{ "apps": [
  { "package": "com.handover.app", "sha256_cert_fingerprints": ["AA:BB:…"] },
  { "package": "com.handover.app.debug", "sha256_cert_fingerprints": ["59:B4:…"] }
] }
```

- **Release key fingerprints must be added** before App Links work for released builds:
  - the upload/signing key: `keytool -list -v -keystore <release.keystore> -alias <alias>` (SHA256 line),
  - when the app is on Google Play with Play App Signing: Play Console › *Test and release ›
    App integrity › App signing* › **App signing key certificate** SHA-256 (users' installs are
    signed with this key, not the upload key). List both.
- The committed debug fingerprint is that of one developer machine's `~/.android/debug.keystore`.
  Every machine (and every CI runner) has its own debug key; add yours to test App Links locally.
- An app without fingerprints is left out of the file (it could not be verified anyway).
- The web app serves the file as `application/json`, outside the SPA rewrite (`web/vercel.json`).
  After deploying, check: <https://developers.google.com/digital-asset-links/tools/generator> or
  `adb shell pm get-app-links com.handover.app`.
- The Android build's host is the Gradle property `handover.inviteLinkHost`
  (`android/gradle.properties`); change it together with `INVITE_LINK_BASE` if the web app moves.

Without a verified App Link, the link opens the web page, which offers **Open in Handover app**
(an `intent://` link) and, when the app is missing, **Download the app** + **Accept invitation**.
The download link is the web app's `VITE_ANDROID_DOWNLOAD_URL` (default: the latest GitHub release's
`handover.apk`, attached by `.github/workflows/release.yml`). Set it to the Play Store listing once
the app is published there: the page then adds `referrer=invite%3D<token>` and the freshly installed
app opens the invitation by itself (Play Install Referrer).
