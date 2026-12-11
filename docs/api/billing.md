# Subscriptions (Google Play Billing)

Organizations upgrade from Free to **Pro** or **Business** with a Google Play subscription bought
in the Android app. **Enterprise** is sold by sales and set manually (`provider = 'manual'`); it is
never sold in-app. The server never trusts the device: every purchase is re-read from the Google
Play Developer API before `public.subscriptions` changes, and plan limits are enforced in the
database (`private.plan_limit`).

Code: migration [`20261217000001_billing.sql`](../../supabase/migrations/20261217000001_billing.sql),
Edge Functions [`verify-play-purchase`](../../supabase/functions/verify-play-purchase) and
[`play-rtdn`](../../supabase/functions/play-rtdn), shared helpers in
[`_shared/`](../../supabase/functions/_shared) (`play.ts`, `google.ts`, `jwt.ts`, `billing.ts`).

## How it works

```
Android (owner)                      Supabase                                  Google
───────────────                      ────────                                  ──────
rpc begin_play_purchase(org) ──────► owner check → {obfuscated_account_id}
BillingFlowParams
  .setObfuscatedAccountId(id) ─────────────────────────────────────────────► purchase
onPurchasesUpdated(token)
POST verify-play-purchase ─────────► JWT → owner → product on sale
  {organization_id, product_id,      subscriptionsv2.get(token) ─────────────► Play Developer API
   purchase_token}                   product in lineItems? obfuscated id = org's?
                                     apply_play_subscription (subscriptions + billing_events)
                                     acknowledge if pending ─────────────────► Play Developer API
◄─────────────── {tier, status, current_period_end, …}

                                     POST play-rtdn ◄──────────────────────── Pub/Sub push (RTDN)
                                     verify OIDC token (Google JWKS)
                                     skip known message ids
                                     subscriptionsv2.get(token) ─────────────► Play Developer API
                                     obfuscated id → organization
                                     acknowledge if pending, apply, record message id
```

### Entitlement rules

`private.effective_tier(org)` decides which limits apply; `private.plan_limit` and the branding
gate use it.

| `subscriptions.status` | Limits |
|---|---|
| `active`, `grace_period` | the subscription's `tier` |
| `canceled` and `current_period_end > now()` | the subscription's `tier` (the user paid for the period) |
| `canceled` past its end, `on_hold`, `paused`, `expired`, or no row | `free` |

`tier` keeps the purchased plan when a subscription lapses (it is the record of what was bought);
the status decides. Enterprise rows are unlimited while active.

### Play state → status (`private.apply_play_subscription`)

| `subscriptionState` | `status` |
|---|---|
| `SUBSCRIPTION_STATE_ACTIVE` | `active` |
| `SUBSCRIPTION_STATE_IN_GRACE_PERIOD` | `grace_period` |
| `SUBSCRIPTION_STATE_ON_HOLD` | `on_hold` |
| `SUBSCRIPTION_STATE_PAUSED` | `paused` |
| `SUBSCRIPTION_STATE_CANCELED` | `canceled` (still entitled until `current_period_end`) |
| `SUBSCRIPTION_STATE_EXPIRED` | `expired` (also after a refund with revocation) |
| `SUBSCRIPTION_STATE_PENDING`, `…_PENDING_PURCHASE_CANCELED` | unchanged (event logged, result `pending`) |
| anything else | rejected: `INVALID_PLAY_STATE` |

`current_period_end` is the line item's `expiryTime`. Other rules applied atomically, with the
organization row locked:

- **One purchase, one organization.** `subscriptions.purchase_token` is unique; applying a token
  that belongs to another organization raises `PURCHASE_TOKEN_IN_USE`.
- **Replaced purchases cannot downgrade.** After an upgrade or resubscription the organization's
  current token changes. A non-entitling state (expired, on hold, …) for an older token, while the
  current purchase is entitled, is logged as `ignored_stale_token` and changes nothing.
- **Sales-managed plans win.** An entitled `manual` or `enterprise` subscription is never
  overwritten: `SUBSCRIPTION_MANAGED_MANUALLY`.
- **Retired products** (`billing_products.active = false`) cannot be bought (`verify` source:
  `PRODUCT_NOT_AVAILABLE`) but keep renewing for existing subscribers (RTDN).
- **Idempotent.** Re-applying a state is harmless. A Pub/Sub message id is applied at most once
  (`billing_events.message_id` is unique; a repeat returns `duplicate`).
- `purchased_by` is the owner who verified; notifications keep the previous value for the same
  token.

### Obfuscated account id

`begin_play_purchase` returns `HMAC-SHA256(organization id, pepper)` as 64 hex characters (Play's
limit is 64). The pepper is generated once per database in `private.billing_settings`, which no
API role can read; ids are stored in `private.billing_accounts` for indexed lookup. **Never change
the pepper** once purchases exist. The raw organization uuid never reaches Google.

Because the id is part of the purchase that Google signs and returns, a purchase token cannot be
replayed into another organization: verification fails with `ACCOUNT_MISMATCH`.

## Database

| Object | Access |
|---|---|
| `public.billing_products (product_id, tier, period, active)` | members read; service role inserts/updates; nobody deletes |
| `public.billing_events (organization_id, source, event_type, result, message_id, purchase_token_hash, product_id, play_state, payload, created_at)` | owner of the organization reads; service role reads and appends; append-only for everyone |
| `public.subscriptions.purchase_token` | never readable by app users (column privileges); unique |
| `public.begin_play_purchase(p_organization_id) → {obfuscated_account_id}` | authenticated; owner only (`NOT_AUTHORIZED`, `SUBSCRIPTION_MANAGED_MANUALLY`) |
| `public.billing_status(p_organization_id) → {organization_id, tier, effective_tier, status, provider, product_id, current_period_end, can_manage, members_limit, assets_limit}` | authenticated; members only |
| `public.play_apply_subscription`, `play_record_event`, `play_account_id`, `play_account_organization` | service role only (wrappers around `private.*`, since PostgREST exposes only `public`) |

Events store the SHA-256 of the purchase token, never the token, and payloads have every key
containing "token" removed (in the Edge Function and again in `private.billing_redact`).

Seeded products (placeholders):

| product_id | tier | period |
|---|---|---|
| `handover_pro_monthly` | pro | monthly |
| `handover_pro_yearly` | pro | yearly |
| `handover_business_monthly` | business | monthly |
| `handover_business_yearly` | business | yearly |

`product_id` is matched against `lineItems[].productId` of the purchase, i.e. the **Play Console
subscription product id** (not the base plan id). Create one subscription product per row, each
with one auto-renewing base plan, using exactly these ids, or change the rows (service role / SQL
editor) before launch.

## `verify-play-purchase`

`POST /functions/v1/verify-play-purchase` with the user's access token.

```bash
curl -X POST "$SUPABASE_URL/functions/v1/verify-play-purchase" \
  -H "Authorization: Bearer $USER_ACCESS_TOKEN" -H "apikey: $SUPABASE_ANON_KEY" \
  -H "content-type: application/json" \
  -d '{"organization_id":"…","product_id":"handover_pro_monthly","purchase_token":"…"}'
```

Checks in order: valid user (`auth.getUser`) → body → caller is the active **owner** → product
exists and is active → purchase read from Play → the product is one of its line items → its
`obfuscatedExternalAccountId` equals the organization's id → state applied → acknowledged if
`acknowledgementState` is pending and the state is active/grace (after the state is recorded; Play
refunds purchases left unacknowledged for three days).

| Status | Body | Meaning |
|---|---|---|
| 200 | `{"result","tier","effective_tier","status","current_period_end","acknowledged"}` | `result`: `applied`, `pending` (payment pending), `ignored_stale_token` |
| 400 | `INVALID_JSON`, `VALIDATION_FAILED` | Bad body |
| 400 | `PRODUCT_NOT_AVAILABLE` | Unknown or retired product |
| 400 | `PRODUCT_MISMATCH` | The purchase is for a different product |
| 400 | `INVALID_PURCHASE_TOKEN` | Play does not know the token (400/404/410 from Play) |
| 401 | `UNAUTHORIZED` | Missing or invalid user token |
| 403 | `NOT_AUTHORIZED` | Caller is not the organization's owner |
| 403 | `ACCOUNT_MISMATCH` | The purchase was not made for this organization |
| 404 | `ORGANIZATION_NOT_FOUND` | |
| 409 | `PURCHASE_TOKEN_IN_USE`, `SUBSCRIPTION_MANAGED_MANUALLY` | See the rules above |
| 502 | `PLAY_UNAVAILABLE` | Play API unreachable or returned an unexpected state; retry |
| 500 | `INTERNAL` | Details only in the logs |

`acknowledged: false` with a 200 means the entitlement is recorded but acknowledging failed;
`play-rtdn` acknowledges on the `SUBSCRIPTION_PURCHASED` notification, and calling the function
again also retries. Calling it again with the same token is always safe.

## `play-rtdn`

Pub/Sub push endpoint for Real-time Developer Notifications.

- **Authentication:** `Authorization: Bearer <OIDC token>` from the push subscription. Verified with
  WebCrypto against `https://www.googleapis.com/oauth2/v3/certs` (cached per `Cache-Control`,
  refetched at most once a minute for unknown key ids): RS256 only, `iss` `accounts.google.com`,
  `aud` = `RTDN_AUDIENCE`, `email` = `RTDN_SERVICE_ACCOUNT_EMAIL` with `email_verified`, not
  expired (60 s skew).
- **Processing:** decode `message.data` (DeveloperNotification). Message ids already in
  `billing_events` → `duplicate`. Other package, test notification, one-time product → logged and
  acknowledged. `subscriptionNotification` and subscription `voidedPurchaseNotification` (refunds)
  → the purchase is **re-fetched** from Play (the notification is only a hint) → organization by
  obfuscated account id, else by the stored current token, else by `linkedPurchaseToken` → product
  from `billing_products` → acknowledge if pending → apply with the message id.
- **Responses** (Pub/Sub redelivers anything but 2xx): `200 {"result": …}` once handled, including
  messages that can never succeed (`unmatched_account`, `unknown_product`, `purchase_not_found`,
  `rejected:<CODE>`, all logged in `billing_events`); `401` bad or missing token; `400` not a Pub/Sub
  push body; `500`/`503` transient failures (database, Play API, Google keys, acknowledgement) so
  the message is retried.

Acknowledgement happens before the message id is recorded, so a failed acknowledgement is retried
with the redelivery instead of being taken for a duplicate.

## Setup

### Play Console

1. **Products:** Monetize → Products → Subscriptions. Create the four products above (ids must
   match `billing_products.product_id`), each with one auto-renewing base plan (monthly or yearly),
   prices, and optionally a grace period and account hold (recommended: both on; the backend
   handles both states).
2. **RTDN:** in Google Cloud, create a Pub/Sub topic (e.g. `play-rtdn`) and grant
   `google-play-developer-notifications@system.gserviceaccount.com` the **Pub/Sub Publisher** role
   on it. In Play Console → Monetization setup → Real-time developer notifications, enter
   `projects/<project>/topics/play-rtdn` and send a test notification (it should be logged as
   `test`).
3. **Push subscription:** create a subscription on the topic, delivery type **Push**, endpoint
   `https://<project-ref>.supabase.co/functions/v1/play-rtdn`, **Enable authentication** with a
   service account you create for this (e.g. `rtdn-push@<project>.iam.gserviceaccount.com`) and
   audience = the endpoint URL. Use retry policy "exponential backoff" and a dead-letter topic.
4. **API access:** enable the *Google Play Android Developer API* in the Cloud project. Create a
   service account (e.g. `play-billing@…`) and a JSON key. In Play Console → Users and permissions,
   invite the service-account email with access to the app and the permissions **View financial
   data, orders, and cancellation survey responses** and **Manage orders and subscriptions**
   (needed to acknowledge).

### Secrets

| Secret | Purpose |
|---|---|
| `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY` | Set automatically |
| `GOOGLE_SERVICE_ACCOUNT_JSON` | The service-account JSON key (whole file). Used for the JWT-bearer OAuth flow (`androidpublisher` scope); tokens are cached in memory |
| `PLAY_PACKAGE_NAME` | Application id, e.g. `com.handover.app` |
| `RTDN_AUDIENCE` | The audience set on the push subscription (the `play-rtdn` URL) |
| `RTDN_SERVICE_ACCOUNT_EMAIL` | The push subscription's service-account email |

```bash
supabase secrets set GOOGLE_SERVICE_ACCOUNT_JSON="$(cat play-billing-key.json)" \
  PLAY_PACKAGE_NAME=com.handover.app \
  RTDN_AUDIENCE=https://<project-ref>.supabase.co/functions/v1/play-rtdn \
  RTDN_SERVICE_ACCOUNT_EMAIL=rtdn-push@<project>.iam.gserviceaccount.com
```

### Deploy

```bash
supabase db push   # applies 20261217000001_billing.sql
supabase functions deploy verify-play-purchase --import-map supabase/functions/deno.json
supabase functions deploy play-rtdn --no-verify-jwt --import-map supabase/functions/deno.json
```

`verify-play-purchase` keeps the gateway's JWT check (callers are app users). `play-rtdn` turns it
off because Pub/Sub sends a Google token, which the function verifies itself.

## Android integration contract

1. Show plans from `billing_products` (active rows) joined with `ProductDetails` from
   `BillingClient.queryProductDetailsAsync`. Only show purchase buttons when
   `billing_status(org).can_manage` is true (the owner) and `provider` is not `manual`.
2. Before launching the flow call `rpc("begin_play_purchase", {p_organization_id})` and pass the
   result to `BillingFlowParams.newBuilder().setObfuscatedAccountId(obfuscated_account_id)`. Do not
   set an obfuscated profile id derived from user data. For upgrades/downgrades also pass
   `SubscriptionUpdateParams` with the old purchase token from `queryPurchasesAsync`.
3. In `onPurchasesUpdated` (and on app start for purchases returned by `queryPurchasesAsync` that
   are not yet acknowledged), call `verify-play-purchase` with `organization_id`, the purchase's
   product id and `purchaseToken`. **Do not acknowledge on the device**; the server does it.
   Retry 5xx with backoff; show 4xx codes as errors (`ACCOUNT_MISMATCH`: purchased for another
   organization; `PURCHASE_TOKEN_IN_USE`: already used elsewhere).
4. `result = "pending"`: show "payment pending"; the subscription activates through RTDN.
5. Refresh the plan with `billing_status(org)` (or `subscriptions` via PostgREST) after verifying
   and when the app resumes. Renewals, cancellations, holds and expiry arrive only via RTDN.
6. Plan limits are enforced server-side (`PLAN_LIMIT_REACHED`); the app only reflects them.

## Testing

- `supabase/tests/database/10_billing.test.sql` (pgTAP): privileges, products, state mapping,
  `begin_play_purchase` owner-only, application, dedupe, token uniqueness, stale tokens, retired
  products, sales-managed plans, entitlement and fallback to free, RLS on events.
- `deno task test` in `supabase/functions`: no Google calls; the Play API, token endpoint, JWKS and
  database are fakes. RSA keys are generated per test to sign and verify service-account assertions
  and Pub/Sub OIDC tokens.
- Play license testers make test purchases with short renewal periods; `testPurchase` is logged in
  the function logs.

## Known limits

- An `active` row whose RTDN messages were all lost stays active. Pub/Sub retries for up to its
  retention period (7 days by default) and a dead-letter topic keeps the rest; a periodic
  reconciliation job (re-fetching every `google_play` subscription) can be added if needed.
- Add-on line items are not modelled: the product line item that is in `billing_products` decides.
