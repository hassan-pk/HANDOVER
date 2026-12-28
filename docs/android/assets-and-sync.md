# Android: assets, QR codes and sync (M2)

How the app implements [docs/api/assets.md](../api/assets.md) offline-first (proposal §1.7), and
the in-app account deletion of [docs/api/account-deletion.md](../api/account-deletion.md).

| Module | Contents |
|---|---|
| `:core:database` | Room v3: `assets`, `asset_photos`, `asset_history`, `locations`, `org_members`, `asset_holders`; `outbox.entity_key`; `sync_cursors` keyed by (table, organization). |
| `:core:network` | `AssetRemoteDataSource` (PostgREST, RPCs, Storage), `AccountRemoteDataSource` (preflight RPC, `delete-account` function). |
| `:core:data` | `AssetRepository`, `AccountRepository`, `PullSyncer`, `OutboxProcessor` + `AssetOutboxHandler`, `SyncScheduler` (WorkManager), `PhotoFileStore`. |
| `:feature:assets` | Assets tab, Add/Edit asset, Asset details (QR label share/print). |
| `:feature:scanner` | Full-screen scanner and `handover://a/<token>` resolution. |
| `:feature:profile` | Profile › Delete account. |

## Local identity

- An asset's local key is its `client_id`, generated on the device and kept by the server, so a row
  created offline is the same row when the server's copy arrives. `assets.id` (server id) is null
  until then. Screens and routes accept either (`AssetDetailsRoute(assetKey)`).
- A photo's local key is its file name. Photos taken on the device are named
  `<photo_client_id>.jpg`, the last segment of the deterministic storage path
  `<org>/<asset id>/<photo_client_id>.jpg`, so local and server rows match.
- Each row has `sync_state` (`Recorded`, `Pending`, `Failed`) and the server's code when failed. The
  UI shows `Pending` as “Not sent yet” and `Failed` as “Refused” or “Could not be sent”, never as recorded.

## Pull (`PullSyncer`, `PullSyncWorker`)

Per active organization, serialized by a mutex:

1. Member names (`team_overview`), departments, locations (cursor on `updated_at`).
2. Assets (cursor on `updated_at`); for each page, its photos (`asset_id=in.(…)`) are replaced and
   the cover photo is downloaded for list thumbnails. Rows with a queued local change are not
   overwritten: the outbox writes the server's answer when it sends the change.
3. History (cursor on `occurred_at`; the table has no `updated_at`).
4. Current holders (open `asset_assignments`, replaced whole).

Pages are 500 rows ordered by `(timestamp, id)` and read with a keyset filter
(`ts > c or (ts = c and id > last id)`), so rows sharing a timestamp (a bulk import writes many in
one transaction) are never skipped. The cursor (`<timestamp>|<id>`) moves after each stored page.
Archived rows stay in Room with `archived_at` and are filtered in the UI.

Triggers: when an organization becomes active, on return to the foreground, pull-to-refresh
(direct call), after every outbox drain, and every 15 minutes (periodic work, network required). A new
request replaces sync work that waits in backoff, and the periodic pull sends what is queued first.
Each completed sync also fetches the dashboard summary and stores its time (`observeLastSyncedAt`).

## Session

The stored session decides who is signed in (`SessionKeeper`), not the state of supabase-kt. It ends with a sign-out or
when the server refuses the refresh token. Offline with an expired login the user therefore stays signed in and can go
on working; queued work waits. Calls in the user's name go through a client that never falls back to the public key.

## Whose data it is

The data on a phone belongs to one account (`LocalDataOwner`). Only that person counts as signed in, and only their
session gets a token for a request, so nobody else sees, changes or sends it. A session can end without a sign-out,
which keeps the data for its owner. When someone else then signs in, data without unsent or unfinished work is
cleared. If unsent records or unfinished handovers are left, one page (`OtherAccountScreen`) says how many of each,
without saying whose: the person signs out so that the other account can go on with them, or deletes them after a
second question. Data of an earlier version without an
owner is assigned from the accounts stored on the phone.

## Push (`OutboxProcessor`, `OutboxWorker`)

Commands write the optimistic row and an outbox entry in one transaction. Entries for the same asset are
chained with `depends_on`, so they reach the server in order: `CreateAsset` → `UploadFile` → `AddAssetPhoto` → …

| Entry | Call | Idempotency |
|---|---|---|
| `CreateAsset` | `create_asset(p)` with `client_id` | server returns the existing row on replay |
| `UpdateAsset` | `PATCH /assets?id=eq.` with only the changed writable columns (archive/restore = `archived_at`) | same values again |
| `UploadFile` | Storage upload, `upsert=false` | 409 / “already exists” = success |
| `AddAssetPhoto` | `POST /asset_photos` | unique `storage_path`: an existing row is read back |
| `DeleteAssetPhoto` | `DELETE /asset_photos?id=eq.` then the object | a missing object counts as deleted |
| `SetPrimaryAssetPhoto` | `PATCH /asset_photos` `is_primary=true` | — |

The outbox asks for a valid session before each entry (`SessionGate`): without a login nothing is sent and no
attempt counts. Network, session and temporary server errors (408, 429, 502-504, 520-530) are retried with
exponential backoff, without limit: the drain stops at the first one, so a server that is down or busy gets one
request per run. Business rules (`P0001`, `42501`) mark the entry `Failed` with its code and mark the asset failed. A
refused change holds back only what builds on it: everything when the asset itself was refused, else changes to
the same field or photo. Editing the asset corrects the refused change, which is then sent again
(`AssetOutbox`). Unexplained errors are retried 5 times; after
that the app says “Could not be sent” with **Retry**, and “Refused” only when the server gave a reason (`isRefused`).
Entries that an earlier version sent without a login and then marked refused are found and sent again. Details offers **Retry** and **Discard**: discard reads
the server's version first and drops nothing when that fails; an asset never recorded is removed.

The next run starts with other entries (`OutboxOrder`): what was never tried first, in the order it was queued, then
what was tried, the longest ago first. One record that never gets through therefore holds back only what may build
on it; several of them cost one run each. It stays “Not sent yet”, because the app does keep trying; “Could not be
sent” would mean that it stopped. No entry overtakes an earlier one

- of the same record (`depends_on`),
- of the same asset, across assets and handovers: `OutboxDao.queue` finds the asset of a handover entry through its row,
- of another asset that may free what a new or changed asset needs: its tag, or a place in the plan (archiving).

Entries that wait for the user (refused, “Could not be sent”) and what depends on them hold back nothing else.

Captured photos are processed into the cache by `ImageProcessor`, copied to `files/outbox/` before
they are queued, and moved to `files/asset-photos/<storage path>` once the server confirms them.
Sign-out (and account deletion) cancels all sync work and deletes those files with the database.
`UnsentWorkRepository` counts what never reached the server; every sign-out warns with `SignOutDialog` when that
is not zero, across all organizations on the device. For signing out it also counts what was begun and not submitted
(`UnfinishedHandovers`, from `handover_drafts`): a handover once its asset is chosen, an answer once it differs from
“all as sent” and while its handover can still be answered. Drafts are saved as soon as a screen opens, so untouched ones do not count.
They are never part of “Not sent yet”. The asset form is kept only in the screen's saved state and is not counted.

WorkManager uses `HandoverWorkerFactory`; the app disables the default initializer and provides
the configuration from `HandoverApplication`.

## Assets tab and details

- The list says how many assets are shown and because of which filters, and when it was last updated after a refresh
  that failed. “No assets yet” appears only once the server has said so.
- An asset with a handover under way says “Pending”. Its details and the scanner then offer “Inspect and respond” to
  the receiver, and “Open the handover” to others on the details. If the user may not hand it over they say why and whom to ask.
- The custody chain opens the receipt of each move. Members see only the moves they took part in, and
  a hidden holder is never shown as “Not assigned”.
- Leaving the asset form with unsaved input asks first.

## QR codes

- Scanning: `QrPayload.parse` → `AssetRepository.resolveQr` → Asset details. Online, `resolve_qr`
  decides (an asset of another of the user's organizations switches to it and pulls). Offline, the
  token is looked up among stored assets; otherwise the scanner says it cannot check now. A scan fails, and can
  be tried again, when its asset could not be pulled. An answer from this phone's data says when it was last checked.
- `handover://a/<token>` opens the same resolution; a link opened while signed out waits, like an
  invite, until the main screen is shown.
- Labels are rendered by `QrLabelExporter` (PNG or PDF) and shared with the system share sheet.
  Replacing a code calls `rotate_qr_token` (online, Manager+); the old label stops working.

## Delete account

Profile › Delete account calls `account_deletion_preflight()`, shows blockers
(`MEMBER_HOLDS_ASSETS`, `OWNER_MUST_TRANSFER`) or what will happen, requires typing `DELETE`, then
calls `delete-account` with `{"confirm":"DELETE"}` and the user's token. `200` signs out and clears
local data; `409` shows the returned blockers; `DELETION_INCOMPLETE` offers to finish; network
errors can be retried.
