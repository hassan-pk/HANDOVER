# Receipts (`generate-receipt`)

When a handover is finalized (`completed` or `rejected`), the server renders a PDF receipt, stores
it in the private `receipts` bucket and records its SHA-256 on the handover. Anyone holding the PDF
can check it against `handovers.receipt_sha256` to prove it was not altered.

Code: [`supabase/functions/generate-receipt`](../../supabase/functions/generate-receipt).

## How it works

```
respond_to_handover(...)  ──► handovers.status = completed | rejected
                                   │  Database Webhook (UPDATE on handovers)
                                   ▼
                     POST /functions/v1/generate-receipt
   1. authenticate: x-webhook-secret or service-role bearer token, else 401
   2. take the handover id from the payload, then re-load the row (the payload is never trusted)
   3. status not completed/rejected        → 200 {"result":"skipped"}
      receipt_path already set              → 200 {"result":"already_generated"}
   4. load asset, parties, inspections, accessories, discrepancies, photos (scoped to the org)
      and branding: rpc receipt_branding(org) → logo and brand colour only while enabled (paid plan)
   5. download logo (org-branding, only if branding is enabled), up to 6 photos (handover-photos)
      and signatures (signatures); only paths inside {org}/{handover client_id}/ are used;
      missing or unreadable images are skipped
   6. render the PDF (deterministic), compute SHA-256
   7. upload receipts/<organization_id>/<handover_id>.pdf with upsert=false
      "already exists" is accepted only if the stored object has the same hash, else 409
   8. UPDATE handovers SET receipt_path, receipt_sha256 WHERE id = … AND receipt_path IS NULL
   9. rpc notify_receipt_ready(handover_id) → receipt_ready notification for sender and receiver
                                   ▼
                     200 {"result":"generated","receipt_path":"…","receipt_sha256":"…","notified":2}
```

The function is **retry-safe**. Rendering is deterministic: the PDF's creation and modification
dates are the handover's `completed_at` (or the receiver's rejection time), the producer and creator
are fixed, and nothing random is written. If an attempt uploads the PDF and then fails before step
8, the next attempt produces the same bytes, sees the matching object and records it. Our own
`UPDATE` in step 8 fires the Dashboard webhook again; that call returns `already_generated`.

Step 9 also runs on `already_generated`, so a run that stored the receipt but failed before
notifying is completed by the next call. `notify_receipt_ready` is idempotent: each party gets at
most one `receipt_ready` notification per handover, and later calls create none (`"notified": 0`).
A failed notification call is logged and reported as `"notified": null`; it never fails the receipt.

### Request

Database Webhook payload (Supabase sends this automatically):

```json
{ "type": "UPDATE", "table": "handovers", "schema": "public", "record": { "id": "…" }, "old_record": { … } }
```

Manual invocation, for backfills or retries:

```bash
curl -X POST "$SUPABASE_URL/functions/v1/generate-receipt" \
  -H "x-webhook-secret: $RECEIPT_WEBHOOK_SECRET" \
  -H "content-type: application/json" \
  -d '{"handover_id":"5b0c7a52-3f7e-4c47-9a0e-2a6f1f0d9c11"}'
```

### Responses

| Status | Body | Meaning |
|---|---|---|
| 200 | `{"result":"generated","receipt_path","receipt_sha256","notified"}` | Rendered, stored and recorded; `notified` = new `receipt_ready` notifications (or null if that call failed) |
| 200 | `{"result":"already_generated","receipt_path","receipt_sha256","notified"}` | Receipt already recorded (parties notified if they were not yet) |
| 200 | `{"result":"skipped","reason":"status_not_final","status"}` | Handover is not completed/rejected |
| 400 | `INVALID_JSON`, `INVALID_HANDOVER_ID` | Bad request body |
| 401 | `UNAUTHORIZED` | Missing or wrong secret/key |
| 404 | `HANDOVER_NOT_FOUND`, `NOT_FOUND` | Handover, or data it references, is missing |
| 405 | `METHOD_NOT_ALLOWED` | Only `POST` (and `OPTIONS`) |
| 409 | `RECEIPT_CONFLICT` | A *different* receipt is already stored or recorded; investigate, never overwrite |
| 500 | `INTERNAL` | Unexpected failure; details are only in the function logs |

Errors use the shape `{"error":{"code":"…","message":"…"}}`. Messages never contain secrets or
driver errors. Logs are one JSON object per line (`level`, `fn`, `msg`, `handover_id`, …).

## Receipt contents

A4 portrait, set in Onest, dark text on white with thin lines instead of filled areas, so it prints
cheaply. Nothing depends on colour: every state is also a word and a shape, so grey prints stay
clear. An ordinary handover with both signatures fits on one page.

When the organization's plan includes custom branding ([branding.md](branding.md)), its logo is
printed and its `brand_color` replaces Handover blue for the thread. A colour too pale for white
paper is darkened until it has 4.5:1 contrast. The seal stays green. On a free or lapsed plan neither
logo nor colour is used, even if they are still stored.

1. Header: logo (branding enabled only) and organisation name, "Handover receipt" or "Handover
   rejected", receipt number (rejected handovers have none, and the receipt says so), type and
   status. At the right the green seal "On record", or an open red ring with a cross, "Rejected".
2. The thread: who gave it, the item, who received it. People with job title and role, department
   (or company) and email; the item with tag, category, brand and model, serial number. For a
   rejection the thread is dotted after the item and the labels read "Offered by" and "Offered to".
3. A framed note for rejections ("Custody did not change") and for acceptances with problems.
4. Completed or rejected at, started at and by whom, location. Every time is in the organisation's
   time zone, with the zone and its offset named, e.g. `10 Dec 2026, 16:03:09`,
   `Asia/Karachi (UTC+05:00)`.
5. Condition when given and when received, each with that person's notes. Then the handover notes.
6. Problems (if any): type and accessory, description, reported by.
7. Accessories: name, quantity, present when given and when received. "No accessories recorded."
   is printed when there are none.
8. Photos: up to six, sender's first, labelled with party and caption. If some are not printed
   (more than six, missing file, unsupported format) the receipt says how many.
9. Confirmations, side by side: the signature when one exists, the decision, and "Confirmed
   electronically by *name* (*email*) on *time*" or "Rejected electronically by …".
10. Footer on every page: "Generated by Handover · Nothing changes hands without a record.",
    page *x* of *y*, the verification note and the handover id.

Optional details that were not recorded (brand, serial number, department, company, location,
inspection notes) are left out. Long notes and lists continue on following pages; table headings
repeat, and a section heading always stays with the start of its content.

**Scripts.** The embedded font covers Latin (including German, Polish, Turkish and Vietnamese) and
Cyrillic. Characters it lacks (Greek, Arabic, Chinese, emoji and others) print as an empty box, and
the footer then explains the boxes. The original text is still in the PDF behind them: searching,
copying and the document properties give it unchanged.

**Font files.** [`fonts/onest.ts`](../../supabase/functions/generate-receipt/fonts/onest.ts) holds
Onest regular and bold (SIL Open Font License, text beside it) as a module, so each way of deploying
carries it along; its header says how to rebuild it.
[`font.ts`](../../supabase/functions/generate-receipt/font.ts) embeds only the characters a receipt
uses, which adds about 10 KB to a PDF.

**Changing the layout.** Receipts already recorded keep their file and hash. The one exception to
plan for: a run that uploaded its PDF but did not record it before the new version was deployed. Its
next retry renders different bytes and answers `RECEIPT_CONFLICT`. Raise the number in `PRODUCER`
with each layout change, so a PDF shows which version made it.

## Configuration

| Secret | Purpose |
|---|---|
| `SUPABASE_URL` | Set automatically in hosted Edge Functions |
| `SUPABASE_SERVICE_ROLE_KEY` | Set automatically; used for database/storage access and accepted as `Authorization: Bearer …` |
| `RECEIPT_WEBHOOK_SECRET` | Shared secret the Database Webhook sends in `x-webhook-secret`; at least 16 characters (shorter values are ignored) |

```bash
supabase secrets set RECEIPT_WEBHOOK_SECRET="$(openssl rand -hex 32)"
```

## Deploy

The function authenticates callers itself, so the gateway's JWT check is turned off:

```bash
supabase functions deploy generate-receipt --no-verify-jwt --import-map supabase/functions/deno.json
```

Dependencies are pinned in `supabase/functions/deno.json` (`pdf-lib@1.17.1`,
`@supabase/supabase-js@2.120.0`, `@std/encoding@1.0.11`). The same settings can live in
`supabase/config.toml`:

```toml
[functions.generate-receipt]
verify_jwt = false
import_map = "./functions/deno.json"
```

### Wire the Database Webhook

Dashboard → **Database → Webhooks → Create a new hook**:

- Table: `public.handovers`, Events: **Update**
- Type: **HTTP Request**, Method: **POST**
- URL: `https://<project-ref>.supabase.co/functions/v1/generate-receipt`
- HTTP headers: `Content-Type: application/json`, `x-webhook-secret: <RECEIPT_WEBHOOK_SECRET>`
- Timeout: 10000 ms

(Newer dashboards list this under **Integrations → Database Webhooks**.) Every handover update calls
the function; non-final updates return `skipped` after one indexed lookup.

**Alternative without a secret in the webhook definition:** the push migration
(`20261220000001_push.sql`) creates a `pg_net` trigger, `handovers_request_receipt`, that calls the
function only when `status` changes to `completed` or `rejected`. It reads the functions URL and
`receipt_webhook_secret` from Supabase Vault and does nothing until they exist. Setup is in
[push.md](push.md#option-b-the-migrations-pg_net-trigger-no-secret-in-sql). Use one wiring or the
other, not both.

### Schema expectations

The function is aligned with M3 (`20261214000001_handovers.sql`) and the branding migration:

- `handovers.receipt_path` and `receipt_sha256` are settable **once** by the service role on a
  `completed` or `rejected` handover (the `handovers_guard` trigger); the path must be
  `{organization_id}/{handover id}.pdf` (`handovers_receipt_path_ck`) in bucket `receipts`.
- Receipt numbers are `<receipt_prefix>-<YYYY>-<seq>` (at least 6 digits), only on completed
  handovers. A rejected handover has no number and no `completed_at`; its time on the receipt is the
  receiver's rejecting acknowledgement (`acknowledged_at`, server clock).
- Bucket `receipts` is private; only the service role writes. Read policy: parties of the handover
  and manager+ of the organisation.
- Image paths are relative to their buckets: the branding logo in `org-branding`,
  `handover_photos.storage_path` in `handover-photos` and `handover_acknowledgements.signature_path`
  in `signatures`, both `{organization_id}/{handover client_id}/{file}`. Paths outside that folder
  are ignored. PNG and JPEG are embedded; other formats (WebP) are skipped.
- Database functions used with the service role (both granted to `service_role` only):
  `receipt_branding(p_organization_id) → {organization_id, tier, enabled, logo_path, brand_color}`
  (the same answer as `organization_branding`, which requires a signed-in member) and
  `notify_receipt_ready(p_handover_id) → int`.
- The column mapping lives in one place: `COLUMNS` in
  [`load.ts`](../../supabase/functions/generate-receipt/load.ts). A unit test checks every name
  against the migrations, and the test fake database rejects any table or column the migrations do
  not define.

### `receipt_ready` notification

`notify_receipt_ready` inserts one notification of type `receipt_ready` for the sender and the
receiver (active members only), unless they already have one for this handover:

| Handover | `title` | `body` | `data` |
|---|---|---|---|
| completed | `Receipt ready` | `Receipt ACME-2026-000042 for Laptop (LAP-1) is ready.` | `{handover_id, asset_id, receipt_number}` |
| rejected | `Rejection record ready` | `The record of the rejected handover of Laptop (LAP-1) is ready.` | `{handover_id, asset_id}` |

Errors: `HANDOVER_NOT_FOUND`, `VALIDATION_FAILED` (no `receipt_path` yet). Like every notification it
is pushed by `send-push` ([push.md](push.md)).

## Android: download a receipt

`receipt_path` arrives with the handover row through normal sync. When it is non-null, request a
short-lived signed URL and download or open the PDF:

```kotlin
val url = supabase.storage.from("receipts").createSignedUrl(handover.receiptPath, expiresIn = 5.minutes)
```

Storage RLS decides who may sign the URL. Show "Receipt is being prepared" while `receipt_path` is
null on a finalized handover; it normally appears within seconds, and the parties get a
`receipt_ready` notification when it does.

## Verify a receipt

The SHA-256 of the exact PDF bytes is stored on the handover. To verify a copy:

```bash
sha256sum receipt.pdf
```

```sql
select receipt_sha256 from handovers where id = '<handover id printed in the footer>';
```

If the two hex strings match, the file is the one the server generated. Any edit, even re-saving
the PDF in a viewer, changes the hash.

## Development

Requires [Deno](https://deno.com) 2.x. From `supabase/functions`:

```bash
deno task check     # type-check
deno task lint
deno task fmt       # formatting check (run `deno fmt` to fix)
deno task test      # unit tests: renderer, formatting, loader, handler, send-push (no network)
deno task preview   # writes /tmp/receipt-preview.pdf and /tmp/receipt-preview-rejected.pdf
```

The handler (`handler.ts`) takes its database, storage, secrets and logger as a `deps` object;
`index.ts` only wires the real service-role client and calls `Deno.serve`.
