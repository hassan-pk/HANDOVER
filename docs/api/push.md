# Push notifications (`send-push`, Phase 2)

Every row inserted into `notifications` (see [handovers.md](handovers.md#notification-types)) is
also delivered as a push notification to the recipient's devices through Firebase Cloud Messaging
(FCM HTTP v1). The in-app notification list stays the source of truth: a push is only a wake-up.

- Migration: `supabase/migrations/20261220000001_push.sql` (`device_tokens`, the two RPCs, the
  optional pg_net wiring). pgTAP tests: `supabase/tests/database/12_push.test.sql`.
- Function: [`supabase/functions/send-push`](../../supabase/functions/send-push).

## How it works

```
private.notify(...)  ──► INSERT notifications
                              │  Database Webhook (INSERT on notifications) or the pg_net trigger
                              ▼
                POST /functions/v1/send-push
   1. authenticate: x-webhook-secret (PUSH_WEBHOOK_SECRET) or service-role bearer token, else 401
   2. take the notification id from the payload, then re-load the row (the payload is never trusted)
   3. pushed_at already set                        → 200 {"result":"skipped","reason":"already_pushed"}
   4. recipient member not active in that org      → 200 {"result":"skipped","reason":"recipient_inactive"}
   5. load the recipient user's device_tokens; none → 200 {"result":"no_devices"} (pushed_at stays null)
   6. one FCM v1 message per token (parallel); a 401 from FCM refreshes the access token once
   7. delete tokens FCM reports as dead (UNREGISTERED, or INVALID_ARGUMENT about the token)
   8. at least one accepted → UPDATE notifications SET pushed_at = now() WHERE id = … AND pushed_at IS NULL
                              ▼
                200 {"result":"sent","sent":n,"removed":n,"failed":n}
```

### Decisions

- **`pushed_at` means "accepted by FCM for at least one device".** It is set once (the M3 trigger
  allows exactly one write, by the service role). When the user has no devices, or every token
  turned out to be dead, `pushed_at` stays `null`: nothing was delivered. A later sweep may retry
  recent rows with `pushed_at is null`; the function is safe to call again.
- **Idempotent.** A notification whose `pushed_at` is set is never sent again. Two concurrent calls
  for the same new row could both send; the Android notification `tag` is the notification id, so
  the second copy replaces the first on the device instead of showing twice.
- **Dead tokens.** Only FCM's own error codes delete a token: `UNREGISTERED`, or `INVALID_ARGUMENT`
  whose message is about the registration token. A bare 404, `SENDER_ID_MISMATCH` (usually a wrong
  `FIREBASE_PROJECT_ID`), quota (429) and outages (5xx) keep the token, so a misconfiguration cannot
  silently wipe every device.
- **Removed or suspended members** get no push (the notification row still exists).
- **Access token**: a service-account JWT signed with RS256 through WebCrypto is exchanged at
  Google's token endpoint (scope `firebase.messaging`), using the shared
  `ServiceAccountTokenSource` in `supabase/functions/_shared/google.ts` (also used by billing). The
  access token is cached in memory per function instance until five minutes before it expires; a
  401 from FCM drops it and fetches a new one once.

### Responses

| Status | Body | Meaning |
|---|---|---|
| 200 | `{"result":"sent","sent","removed","failed"}` | Accepted for ≥ 1 device; `pushed_at` set |
| 200 | `{"result":"no_devices","sent":0,"removed","failed":0}` | No (live) device; `pushed_at` stays null |
| 200 | `{"result":"skipped","reason":"already_pushed" \| "recipient_inactive"}` | Nothing to do |
| 400 | `INVALID_JSON`, `INVALID_NOTIFICATION_ID` | Bad request body |
| 401 | `UNAUTHORIZED` | Missing or wrong secret/key |
| 404 | `NOTIFICATION_NOT_FOUND` | Unknown id |
| 405 | `METHOD_NOT_ALLOWED` | Only `POST` (and `OPTIONS`) |
| 500 | `PUSH_NOT_CONFIGURED` | `FIREBASE_SERVICE_ACCOUNT_JSON` / project id missing or invalid |
| 502 | `PUSH_FAILED` | FCM accepted the message for no device (transient or permanent errors); tokens kept |
| 500 | `INTERNAL` | Unexpected failure; details only in the function logs |

Errors use `{"error":{"code","message"}}`; messages never contain secrets. Logs are one JSON object
per line (`level`, `fn`, `msg`, `notification_id`, …); FCM tokens are never logged (only the
`device_tokens.id`).

## Firebase setup

1. In the [Firebase console](https://console.firebase.google.com), create (or open) the project and
   add the Android app with application id `com.handover.app` (and `com.handover.app.debug` for debug builds). Download
   `google-services.json` into the Android app module.
2. **Project settings → Cloud Messaging**: make sure *Firebase Cloud Messaging API (V1)* is enabled.
   The legacy server-key API is not used.
3. **Project settings → Service accounts → Generate new private key.** This downloads the service
   account JSON. It needs the *Firebase Cloud Messaging API Admin* role (the default
   `firebase-adminsdk` account has it). Treat the file as a secret: never commit it.

## Secrets and deploy

| Secret | Purpose |
|---|---|
| `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY` | Set automatically in hosted Edge Functions |
| `FIREBASE_SERVICE_ACCOUNT_JSON` | The whole service-account JSON file (one line is fine) |
| `FIREBASE_PROJECT_ID` | Optional; defaults to the service account's `project_id` |
| `PUSH_WEBHOOK_SECRET` | Shared secret sent in `x-webhook-secret`; at least 16 characters |

```bash
supabase secrets set FIREBASE_SERVICE_ACCOUNT_JSON="$(cat firebase-service-account.json)"
supabase secrets set PUSH_WEBHOOK_SECRET="$(openssl rand -hex 32)"
supabase functions deploy send-push --no-verify-jwt --import-map supabase/functions/deno.json
```

`--no-verify-jwt` is required: the caller is the database, not a signed-in user, and the function
authenticates the request itself. Equivalent `supabase/config.toml` entry:

```toml
[functions.send-push]
verify_jwt = false
import_map = "./functions/deno.json"
```

## Wiring (pick one)

### Option A: Dashboard Database Webhook

Dashboard → **Integrations → Database Webhooks** (older dashboards: **Database → Webhooks**) →
**Create a new hook**:

- Table: `public.notifications`, Events: **Insert**
- Type: **Supabase Edge Functions** (or HTTP Request), Method: **POST**, function `send-push`
  (URL `https://<project-ref>.supabase.co/functions/v1/send-push`)
- HTTP headers: `Content-Type: application/json`, `x-webhook-secret: <PUSH_WEBHOOK_SECRET>`
- Timeout: 10000 ms

The secret is stored in the webhook's trigger definition in the database.

### Option B: the migration's pg_net trigger (no secret in SQL)

Where `pg_net` and Supabase Vault are available (hosted projects), the migration creates
`private.call_edge_function()` and two triggers, `notifications_request_push` (after insert on
`notifications`) and `handovers_request_receipt` (after a status change to `completed`/`rejected`).
They read their configuration from Vault when they fire and **do nothing until these secrets exist**:

```sql
select vault.create_secret('https://<project-ref>.supabase.co/functions/v1', 'handover_functions_url');
select vault.create_secret('<PUSH_WEBHOOK_SECRET>', 'push_webhook_secret');
select vault.create_secret('<RECEIPT_WEBHOOK_SECRET>', 'receipt_webhook_secret');
```

Requests are queued by pg_net and sent after the transaction commits; a rolled-back insert sends
nothing. A failure inside the trigger is logged as a warning and never fails the insert. Do not also
create the Dashboard webhook for the same table, or each row is sent twice (harmless for receipts,
which are idempotent, but it doubles push work). Local test databases have neither extension, so the
triggers are not created there.

### Manual call (backfill, testing)

```bash
curl -X POST "$SUPABASE_URL/functions/v1/send-push" \
  -H "x-webhook-secret: $PUSH_WEBHOOK_SECRET" -H "content-type: application/json" \
  -d '{"notification_id":"<uuid>"}'
```

## Device tokens

### Table `device_tokens`

`id, user_id (→ profiles, on delete cascade), fcm_token (unique), platform ('android' | 'web'),
app_version, created_at, updated_at`

- Tokens belong to a **user**, not to an organization: a push for any of the user's memberships goes
  to all of their devices. The `organization_id` in the payload tells the app which organization to
  switch to.
- RLS: a user reads, inserts, updates (`platform`, `app_version`) and deletes only their own rows.
  The service role can read and delete (send-push, account deletion), nothing else.
- Each user keeps at most **10** tokens; registering an eleventh drops the least recently registered.

### RPCs

| RPC | Effect | Errors |
|---|---|---|
| `register_device_token(p_token text, p_platform text, p_app_version text default null) → void` | Upsert on the token. A token that another user registered earlier (shared device, sign-out without unregister) **moves to the caller**. `updated_at` is refreshed. | `NOT_AUTHORIZED` (signed out), `VALIDATION_FAILED` (token not `[A-Za-z0-9_:.-]{1,4096}`, platform not `android`/`web`, version > 40 chars) |
| `unregister_device_token(p_token text) → void` | Deletes the caller's own row for that token. Unknown tokens and other users' tokens are ignored. | `NOT_AUTHORIZED` |

## Android contract

**Register** after every successful sign-in, on app start while signed in, and in
`FirebaseMessagingService.onNewToken`:

```kotlin
val token = FirebaseMessaging.getInstance().token.await()
supabase.postgrest.rpc("register_device_token", buildJsonObject {
    put("p_token", token); put("p_platform", "android"); put("p_app_version", BuildConfig.VERSION_NAME)
})
```

Registration is idempotent; calling it on every start keeps `updated_at` fresh (and keeps the token
among the user's ten most recent). If it fails offline, retry on the next start.

**Unregister** on sign-out, *before* the session is cleared (the RPC needs the user's JWT), then
`FirebaseMessaging.getInstance().deleteToken()`. Account deletion removes all tokens server-side.

**Notification channels** — create both at app start (Android 8+); the server picks one per type:

| Channel id | Name (suggested) | Importance | Types |
|---|---|---|---|
| `handover_requests` | Handover requests | `IMPORTANCE_HIGH` (heads-up) | `handover_request`, `return_request` |
| `handover_updates` | Handover updates | `IMPORTANCE_DEFAULT` | `handover_completed`, `handover_rejected`, `handover_cancelled`, `handover_expired`, `receipt_ready`, and any future type |

Ask for `POST_NOTIFICATIONS` (Android 13+) when the user first has something to be notified about.

**Message.** Each message has a `notification` block (`title`, `body` from the notification row) and
`android.priority = high`, `android.notification.channel_id`, and `android.notification.tag =
notification_id`. All `data` values are strings:

```json
{ "notification_id": "uuid", "type": "handover_request", "organization_id": "uuid",
  "handover_id": "uuid (when the notification has one)", "asset_id": "uuid (when it has one)" }
```

- **App in background / killed**: the system shows the notification on the channel; tapping it
  opens the launcher activity with the `data` keys as intent extras.
- **App in foreground**: `onMessageReceived` gets the message; show an in-app banner or post the
  notification yourself with the same channel and `tag`.

**Deep link on tap**: read the extras, switch to `organization_id` if it is not the active
organization, then navigate to the handover detail for `handover_id` (`handover_request` /
`return_request` open the response screen; `receipt_ready` opens the detail with the receipt
action). Without `handover_id`, open the notification list. Call
`mark_notifications_read([notification_id])` once the user has seen it, and refresh the
notification list and handover from the server: never act on the push payload alone.

**Web** (`platform = 'web'`): the message carries `webpush.notification` (`title`, `body`, `tag`) and
`Urgency: high` instead of the `android` block, and the same `data`.

## Development

From `supabase/functions`: `deno task check`, `deno task lint`, `deno task fmt`, `deno task test`.
Tests use injected fakes only (no network): JWT signing with a generated RSA key and token caching
(`auth_test.ts`), message building and FCM error classification (`fcm_test.ts`), and the
handler's auth, idempotency, token clean-up and failure paths (`handler_test.ts`). The fake database
(`_shared/testing.ts`) refuses tables and columns that are not in `supabase/migrations`.
