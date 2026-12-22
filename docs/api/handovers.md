# Handovers API (M3)

Contract between the Android app and the Supabase backend for the handover ledger: handovers, their
evidence (acknowledgements, accessories, photos, discrepancies), custody (assignments), notifications
and the dashboard. The source of truth is `supabase/migrations/20261214000001_handovers.sql`. Its
pgTAP tests are `supabase/tests/database/05_handovers_submit`, `06_handovers_respond` and
`07_handovers_security`.

All calls need a signed-in user. "Manager+" means `owner`, `admin` or `manager`. The error format is
the one described in [assets.md](assets.md): SQLSTATE `P0001`, with the code in `message` and the
explanation in `details`.

## State machine

```
DRAFT (device only) ──submit_handover──► pending ──respond: confirmed / accepted_with_discrepancies──► completed
                                           │   └──respond: rejected────────────────────────────────► rejected
                                           ├──cancel_handover (initiator or manager+)───────────────► cancelled
                                           └──expires_at passes (job every 15 min)──────────────────► expired
```

- `completed`, `rejected`, `cancelled` and `expired` are final. A final handover never changes again.
  The one exception is the receipt generator, which attaches `receipt_path` and `receipt_sha256` once.
- While a handover is `pending`, the asset's holder, status, condition and location **do not change**.
- An asset has at most one `pending` handover and at most one active assignment (one holder).
  The database enforces both rules with unique indexes.
- An accepted handover (`confirmed` or `accepted_with_discrepancies`) gets the next receipt number of
  its organization: `<receipt_prefix>-<YYYY>-<seq>`, for example `ACME-2026-000042`. `YYYY` is the
  completion year in the organization's time zone. `seq` is one counter per organization that never
  resets, has at least 6 digits and is never reused. Rejected handovers get no number.

### Types

| `type` | Sender (always the caller) | Receiver | Allowed when | On acceptance |
|---|---|---|---|---|
| `issue` | a Manager+ issuing from stock | any other active member | asset `available` with no holder | the receiver becomes the holder; asset `assigned` |
| `transfer` | the current holder | any other active member | the caller is Manager+ **or** the organization has `allow_peer_transfers` | the holder changes to the receiver |
| `return` | the current holder | a Manager+ who checks it in | always (holder only) | nobody holds it; asset `available` |

The sender is always the signed-in caller (`sender_member_id` must be the caller's own member id),
because the sender's acknowledgement is that person's statement. A manager cannot transfer or return
an asset on behalf of its holder. The holder starts the handover, or the manager cancels and re-issues.

On acceptance, the asset also takes the receiver's inspected `condition`, and the handover's
`location_id` if one was given.

## Tables (read-only through PostgREST)

App users have **SELECT only** on every table below. Every write goes through the RPCs.

| Table | Who can read |
|---|---|
| `handovers` | Manager+: every handover of the organization. Members: handovers where they are the sender or the receiver. |
| `handover_accessories`, `handover_acknowledgements`, `handover_photos`, `handover_discrepancies` | Same as their handover. |
| `asset_assignments` | Manager+: all. Members: every assignment of an asset they hold or have held. |
| `notifications` | The recipient only. |
| `asset_history` (M2, changed) | Events with `handover_id = null` (created, updated, archived, …): every member, as in M2. Events caused by a handover: Manager+ and that handover's parties only. |

`asset_history` visibility changed from M2 because handover events name the parties and the custody.
That information is limited to the handover's parties and Manager+, like the handover itself.

Sync pattern: `GET /rest/v1/handovers?organization_id=eq.{org}&updated_at=gt.{cursor}&order=updated_at.asc`.
Child rows never change after they are written, with three exceptions:

- `present_at_receipt` is set when the receiver responds. The handover's `updated_at` moves at the same time.
- An assignment's end is set when a handover completes. The asset's `updated_at` moves at the same time.
- A discrepancy's resolution is set on its own, because the parent handover is already final and cannot change.

So after a handover or asset changes, re-fetch its children (`?handover_id=eq.{id}` or `?asset_id=eq.{id}`).
For resolutions, also pull
`handover_discrepancies?organization_id=eq.{org}&or=(created_at.gt.{cursor},resolved_at.gt.{cursor})`.
Realtime on `handovers` and `notifications` is only an accelerator.

### `handovers`

`id, organization_id, client_id, receipt_number, type, status, asset_id, sender_member_id,
receiver_member_id, external_recipient (Phase 2, always null now), location_id, notes, initiated_by,
expires_at, completed_at, cancelled_at, cancel_reason, receipt_path, receipt_sha256, created_at, updated_at`

- `receipt_path` is `{organization_id}/{id}.pdf` in bucket `receipts`. It is null until the receipt
  generator (service role) attaches the PDF.

### Children

- `handover_accessories`: `id, organization_id, handover_id, name, quantity, present_at_send,
  present_at_receipt (null until the receiver inspects), position, created_at`
- `handover_acknowledgements`: `id, organization_id, handover_id, client_id, party (sender|receiver),
  member_id, user_id, decision, condition, notes, signature_path, device_info, acknowledged_at`.
  `acknowledged_at` is the server clock. There is one row per party. The sender's row always has
  `decision = confirmed`.
- `handover_photos`: `id, organization_id, handover_id, party, storage_path, caption, uploaded_by, created_at`
- `handover_discrepancies`: `id, organization_id, handover_id, acknowledgement_id, type
  (damage|missing_accessory|wrong_item|serial_mismatch|other), description, accessory_id, photo_id,
  reported_by, created_at, resolved_at, resolved_by, resolution_note`
- `asset_assignments`: `id, organization_id, asset_id, member_id, start_handover_id, end_handover_id,
  started_at, ended_at`. The active holder is the row with `ended_at is null`.
- `notifications`: `id, organization_id, recipient_member_id, type, title, body, data
  {handover_id, asset_id[, receipt_number]}, read_at, pushed_at, created_at`

## RPCs (`POST /rest/v1/rpc/<name>`)

Every handover RPC returns the **handover object**: all `handovers` columns plus
`accessories`, `acknowledgements`, `photos` and `discrepancies`, each an array of full child rows.

```json
{ "id": "…", "client_id": "…", "status": "pending", "type": "issue", "receipt_number": null, "…": "…",
  "accessories": [{ "id": "…", "name": "Charger", "quantity": 1, "present_at_send": true, "present_at_receipt": null, "position": 0, "…": "…" }],
  "acknowledgements": [{ "party": "sender", "decision": "confirmed", "condition": "good", "acknowledged_at": "…", "…": "…" }],
  "photos": [{ "party": "sender", "storage_path": "{org}/{client_id}/p1.jpg", "…": "…" }],
  "discrepancies": [] }
```

### `submit_handover(p jsonb) → handover object`

```json
{ "p": {
  "client_id": "uuid (required, idempotency key = handover client_id)",
  "organization_id": "uuid (required)",
  "type": "issue | transfer | return",
  "asset_id": "uuid", "sender_member_id": "uuid (= caller's member id)", "receiver_member_id": "uuid",
  "location_id": "uuid | null (same org, not archived)",
  "notes": "≤2000 chars | null",
  "sender_ack": {
    "client_id": "uuid (required)",
    "condition": "new | good | fair | poor | damaged | unusable (required)",
    "notes": "≤2000 | null",
    "signature_path": "{org}/{client_id}/sender.png | null (required if the org requires signatures)",
    "device_info": {"model": "Pixel 8", "os": "Android 15", "app_version": "1.0.0"}
  },
  "accessories": [{"name": "Charger (1-120)", "quantity": 1, "present_at_send": true}],
  "photo_paths": ["{org}/{client_id}/{uuid}.jpg"]
} }
```

The function creates a `pending` handover with `expires_at = now() + organizations.pending_expiry_hours`,
the sender acknowledgement, the accessories (up to 50, in the order sent, `quantity` defaults to 1) and
the sender photos (up to 20, distinct). It writes the `handover_requested` history event, notifies the
receiver and writes an audit entry. The asset does not change.

If the asset still has an overdue pending handover, that handover is expired first, so it does not block
the new one.

Errors, in the order they are checked:

| Code | When |
|---|---|
| `NOT_AUTHORIZED` | not signed in |
| `VALIDATION_FAILED` | bad payload: missing or non-UUID ids, unknown `type` or `condition`, a bad accessory, a bad or duplicate path, an unknown or archived location, notes too long |
| `NOT_AUTHORIZED` | not an active member of the organization, or `sender_member_id` is not the caller |
| `ASSET_NOT_FOUND` | the asset is unknown or belongs to another organization |
| `VALIDATION_FAILED` | `sender_ack.client_id` is already used |
| `ASSET_NOT_AVAILABLE` | the asset is archived, `maintenance`, `retired` or `lost`; or an issue targets an asset that already has a holder |
| `ASSET_HAS_PENDING_HANDOVER` | the asset already has a pending handover |
| `RECEIVER_NOT_ACTIVE_MEMBER` | the receiver is not an active member of the same organization, or is the sender |
| `NOT_AUTHORIZED` | `issue` by a member; `transfer` by a member when peer transfers are off |
| `SENDER_NOT_HOLDER` | `transfer` or `return` by someone who is not the current holder |
| `VALIDATION_FAILED` | `return` to a receiver who is not Manager+ |
| `SIGNATURE_REQUIRED` | `organizations.require_signature` is on and there is no `signature_path` |

### `respond_to_handover(p jsonb) → handover object`

```json
{ "p": {
  "handover_id": "uuid",
  "client_id": "uuid (receiver acknowledgement client_id, idempotency key)",
  "decision": "confirmed | accepted_with_discrepancies | rejected",
  "condition": "new | good | fair | poor | damaged | unusable (required)",
  "notes": "≤2000 | null",
  "signature_path": "{org}/{handover client_id}/receiver-{answer client_id}.png | null",
  "device_info": {},
  "accessories": [{"id": "accessory uuid of this handover", "present_at_receipt": true}],
  "discrepancies": [{"type": "missing_accessory", "description": "1-1000", "accessory_id": "uuid | null",
                     "photo_path": "{org}/{handover client_id}/{file}.jpg | null"}],
  "photo_paths": ["{org}/{handover client_id}/{uuid}.jpg"]
} }
```

Only the receiver can call it. Rules:

- `confirmed` reports no problems: no discrepancies and no accessory with `present_at_receipt: false`.
- `accepted_with_discrepancies` needs at least one discrepancy.
- `rejected` needs `notes` or at least one discrepancy.
- Accepting needs `signature_path` when the organization requires signatures.
- A discrepancy's `photo_path` is stored as a receiver photo automatically.
- Accessories you leave out keep `present_at_receipt = null`.

**When the handover is accepted**, in one transaction, the function:

1. re-checks the asset: it must not be archived, `maintenance`, `retired` or `lost`, and the sender must still hold it;
2. ends the current assignment and opens the receiver's assignment (except for a return);
3. sets the asset's `status` (`assigned`, or `available` for a return), its `condition` and its `location_id`;
4. assigns the receipt number and sets `status = completed` and `completed_at`;
5. writes history (`handover_completed`, or `returned` for a return), notifies the sender (`handover_completed`) and writes an audit entry.

**When the handover is rejected**, the function sets `status = rejected`, writes `handover_rejected` to
history and notifies the sender. The asset does not change.

Errors: `NOT_AUTHORIZED` (not signed in) · `VALIDATION_FAILED` (bad payload, decision rules, a reused
`client_id`) · `NOT_HANDOVER_PARTY` (unknown handover, or the caller is not its receiver) ·
`HANDOVER_NOT_PENDING` · `HANDOVER_EXPIRED` (past `expires_at`; the status changes to `expired` within
15 minutes) · `SIGNATURE_REQUIRED` · on acceptance only: `ASSET_NOT_AVAILABLE`, `SENDER_NOT_HOLDER`, and
`NOT_AUTHORIZED` (accepting a return without being Manager+).

### `cancel_handover(p_handover_id uuid, p_reason text default null) → handover object`

The initiator or a Manager+ of the organization can cancel a `pending` handover. `p_reason` is at most
500 characters, trimmed, and becomes `cancel_reason`. The function writes `handover_cancelled` to
history and notifies the receiver, and also the sender when someone else cancels.
Errors: `NOT_AUTHORIZED` (also for unknown ids) · `HANDOVER_NOT_PENDING` · `VALIDATION_FAILED`.

### `resolve_discrepancy(p_discrepancy_id uuid, p_note text) → discrepancy row`

Manager+ only. The function sets `resolved_at`, `resolved_by` and `resolution_note` (1–1000 characters)
once. Errors: `NOT_AUTHORIZED` (also for unknown ids) · `VALIDATION_FAILED` (empty note, or already resolved).

### `mark_notifications_read(p_ids uuid[]) → int`

Marks the caller's own unread notifications among `p_ids` as read and returns how many it marked. It
ignores ids that belong to someone else, are unknown, or are already read. This RPC is the **only** way
to set `read_at`: there is no PATCH on `notifications`.

### `dashboard_summary(p_organization_id uuid) → jsonb`

```json
{ "total_assets": 42, "available": 30, "assigned": 9, "maintenance": 2, "retired": 1, "lost": 0,
  "pending_handovers": 3, "my_pending_actions": 1, "my_assets": 2,
  "recent": [{ "id": "…", "asset_id": "…", "asset_name": "Laptop", "asset_tag": "LAP-1", "event": "handover_completed",
               "actor_member_id": "…", "handover_id": "…", "details": {}, "occurred_at": "…" }] }
```

- The asset counts cover non-archived assets.
- `pending_handovers` counts the organization's pending handovers that have not yet expired.
- `my_pending_actions` counts the pending handovers that wait for the caller's response.
- `my_assets` counts the assets the caller holds.
- `recent` lists up to 20 history events, filtered by the same visibility as `asset_history`.

Any active member can call it. Otherwise it raises `NOT_AUTHORIZED`.

## History events added by M3

All of them have `handover_id` set. `details` always contains
`{type, sender_member_id, receiver_member_id}`, plus the fields below.

| `event` | extra `details` |
|---|---|
| `handover_requested` | — |
| `handover_completed` / `returned` | `receipt_number, decision, condition` |
| `handover_rejected` | `decision` |
| `handover_cancelled` | `reason` |
| `handover_expired` | `expires_at` (`actor_member_id` is null) |

M2's `status_changed` and `updated` events, caused by an accepted handover, also carry its `handover_id`.

## Notification types

| `type` | Recipient | When |
|---|---|---|
| `handover_request` | receiver | an issue or transfer is submitted |
| `return_request` | receiver (Manager+) | a return is submitted |
| `handover_completed` | sender | accepted (the title says "Return completed" for returns) |
| `handover_rejected` | sender | rejected |
| `handover_cancelled` | receiver, and the sender if someone else cancelled | cancelled |
| `handover_expired` | sender | expired unanswered |

`data` holds `{handover_id, asset_id}`. Completions also include `receipt_number`.
The `send-push` Edge Function sets `pushed_at` once, using the service role.

## Idempotency and offline replay

- `submit_handover` is idempotent on `client_id`. A replay by the **same user**, with the same
  organization, type, asset, sender, receiver and `sender_ack.client_id`, returns the existing handover
  in its current state, even when that state has moved on (for example, to `completed`). Anything else
  raises `VALIDATION_FAILED`: a different user, different content, or an acknowledgement `client_id`
  that is already used elsewhere.
- `respond_to_handover` is idempotent on its `client_id`. A replay by the same receiver, for the same
  handover and with the same `decision`, returns the handover. A different decision or user raises
  `VALIDATION_FAILED`. A **new** `client_id` on a handover that is already answered raises
  `HANDOVER_NOT_PENDING`.
- Generate both `client_id`s once, when the draft is created, and keep them for every retry.

## Storage

| Bucket | Object name | Upload | Read |
|---|---|---|---|
| `handover-photos` (5 MB; jpeg, png, webp) | `{org}/{handover client_id}/{uuid}.jpg` | any active member of `{org}` | Manager+ of `{org}`, or a party of the handover whose `client_id` is the second segment |
| `signatures` (1 MB; png, jpeg, webp) | `{org}/{handover client_id}/sender.png`, `…/receiver-{answer client_id}.png` (older apps: `receiver.png`) | same | same |
| `receipts` (10 MB; pdf) | `{org}/{handover id}.pdf` | service role only | Manager+ of `{org}` or a party of that handover |

- Upload **before** calling the RPC. Use `upsert = false`, and treat "already exists" as success.
  Members can upload into any handover folder of their organization, because the handover does not
  exist on the server yet. A file has no meaning until an RPC references it.
- The RPCs only accept paths inside the handover's own folder (`{organization_id}/{handover client_id}/`)
  with a file name of `[A-Za-z0-9._-]{1,100}` and an extension of `.jpg`, `.jpeg`, `.png` or `.webp`.
  The receiver uses the same folder, named after the handover's `client_id`.
- No client can update or delete these files. Evidence is immutable.
- Until the handover is submitted, the uploader cannot read the file back from the server. Keep the
  local copy.

## Error codes

| Code | Meaning |
|---|---|
| `NOT_AUTHORIZED` | not signed in, not an active member, or the role is too low for the action |
| `VALIDATION_FAILED` | malformed or inconsistent input, a reused or conflicting `client_id`, or a resolution that was already recorded |
| `ASSET_NOT_FOUND` | the asset is unknown or belongs to another organization |
| `ASSET_NOT_AVAILABLE` | the asset is archived, in maintenance, retired or lost, or (for an issue) already held |
| `ASSET_HAS_PENDING_HANDOVER` | another handover of this asset is waiting for a response |
| `SENDER_NOT_HOLDER` | the sender does not hold the asset (on submit, or again at acceptance) |
| `RECEIVER_NOT_ACTIVE_MEMBER` | the receiver is not another active member of the organization |
| `HANDOVER_NOT_PENDING` | the handover is already final |
| `HANDOVER_EXPIRED` | the response came after `expires_at` |
| `NOT_HANDOVER_PARTY` | the caller is not the receiver (or the handover is not visible) |
| `SIGNATURE_REQUIRED` | the organization requires a signature and none was given |
| `APPEND_ONLY` | an attempt to change or delete ledger rows. App users only see it through bugs, because they have no write grants. |

## Server-side notes

- `private.expire_pending_handovers()` runs every 15 minutes through `pg_cron` where that extension is
  available (hosted Supabase). Elsewhere, schedule it yourself.
- **Integrity triggers** apply to every role, including the table owner. A pending handover changes only
  inside the RPCs; a final one never changes. Acknowledgements, photos and history are append-only.
  Accessories allow only `present_at_receipt`, set once. Discrepancies allow only their resolution, set
  once. Assignments allow only their end, set once. Notifications allow `read_at` and `pushed_at`, each
  set once.
- **Concurrency.** Locks are always taken in this order: asset → handover → organization (receipt
  counter). Two submits for the same asset therefore run one after the other. A response racing a
  cancel or an expiry serializes on the handover row, and the loser gets `HANDOVER_NOT_PENDING`.
