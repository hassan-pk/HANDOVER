# Assets & QR codes API (M2)

Contract between the Android app and the Supabase backend for assets, asset photos, asset history and
QR codes. The source of truth is `supabase/migrations/20261213000001_assets.sql`. Its pgTAP tests are in
`supabase/tests/database/04_assets.test.sql`.

All calls need a signed-in user (the `authenticated` role). Anonymous callers get nothing.
"Manager+" means `owner`, `admin` or `manager`.

## Errors

RPCs and table triggers raise SQLSTATE `P0001`. The machine-readable code is in `message` and a
human-readable explanation is in `details`. The error is returned as PostgREST JSON:
`{"code":"P0001","message":"ASSET_TAG_TAKEN","details":"…"}`.

| Code | Meaning |
|---|---|
| `NOT_AUTHORIZED` | Not signed in, not an active member of the organization, or the role is too low (for example, a member tries to add an asset or photo). |
| `VALIDATION_FAILED` | Bad input: a missing or over-long field, a field that is not a UUID, an unknown condition, a location or department that belongs to another organization or is archived, a bad photo path, more than 10 photos, or an attempt to change an immutable column. |
| `PLAN_LIMIT_REACHED` | Adding or restoring the asset would exceed the plan's active (non-archived) asset limit. The free plan allows 25. |
| `ASSET_NOT_FOUND` | The QR token or asset id is unknown **or** belongs to an organization you are not in. The two cases give the same error. |
| `ASSET_TAG_TAKEN` | The asset tag is already used in this organization. The check is case-insensitive. |
| `ASSET_STATUS_MANAGED` | Clients cannot set `status` to `assigned` or change it from `assigned`. Only handovers (M3) do that. |
| `ASSET_ASSIGNED` | An assigned asset cannot be archived. It must be returned first. |

Plain PostgREST permission failures (a column you may not write, or an insert into an organization
outside your role) return `42501`. When RLS hides rows, updates and deletes affect 0 rows and do not
raise an error.

## Tables (PostgREST)

### `assets`

| Column | Type | Readable | Insert | Update | Notes |
|---|---|---|---|---|---|
| `id` | uuid | ✓ | | | server-generated |
| `organization_id` | uuid | ✓ | ✓ required | | immutable |
| `client_id` | uuid | ✓ | ✓ required | | idempotency key generated on the device; globally unique; immutable |
| `asset_tag` | text 1–32 | ✓ | ✓ optional | ✓ | trimmed. If null or blank on insert, the server generates `AST-0001`, `AST-0002`, … per organization and skips tags already taken. Unique per org, case-insensitive. |
| `name` | text 1–120 | ✓ | ✓ required | ✓ | trimmed |
| `category` | text 1–60 | ✓ | ✓ required | ✓ | trimmed, free text (see `asset_categories`) |
| `brand`, `model`, `serial_number` | text ≤120 | ✓ | ✓ | ✓ | trimmed; blank becomes null |
| `description` | text ≤2000 | ✓ | ✓ | ✓ | trimmed; blank becomes null |
| `condition` | `new\|good\|fair\|poor\|damaged\|unusable` | ✓ | ✓ (default `good`) | ✓ | |
| `status` | `available\|assigned\|maintenance\|retired\|lost` | ✓ | | ✓ | always `available` on insert; `assigned` is handover-managed |
| `location_id`, `department_id` | uuid | ✓ | ✓ | ✓ | must be in the same org and not archived |
| `qr_token` | text (22 chars) | ✓ | | | random; changes only through `rotate_qr_token` |
| `created_by` | uuid → organization_members | ✓ | | | set by the server from the caller; client values are ignored |
| `created_at`, `updated_at` | timestamptz | ✓ | | | server-maintained |
| `archived_at` | timestamptz | ✓ | | ✓ | set it to any timestamp to archive. The server stores its own clock time. Set it to `null` to restore. |

- **Read:** every active member of the organization. Members can see all assets so that scanning any QR code works.
- **Insert/update:** Manager+. **Delete:** never; archive the asset instead.
- **Incremental sync:** `GET /rest/v1/assets?organization_id=eq.{org}&updated_at=gt.{cursor}&order=updated_at.asc&limit=500`.
  An asset's `updated_at` also moves when its photos are added, removed or re-ordered. After an asset
  changes, re-fetch `asset_photos?asset_id=eq.{id}`.
- **Create offline-safely**, in one of two ways:
  - `POST /rest/v1/assets?on_conflict=client_id` with `Prefer: resolution=ignore-duplicates,return=representation`.
    On a replay the response is `[]`. Fetch the existing row with `GET /assets?client_id=eq.{client_id}`.
  - Or use the `create_asset` RPC (recommended). It always returns the row.
- **Archive:** `PATCH /rest/v1/assets?id=eq.{id}` with `{"archived_at":"<now>"}`. **Restore:** `{"archived_at":null}`.
  Restoring counts against the plan limit again.

### `asset_photos`

| Column | Readable | Insert | Update | Notes |
|---|---|---|---|---|
| `id` | ✓ | | | |
| `organization_id` | ✓ | ✓ | | must equal the asset's organization |
| `asset_id` | ✓ | ✓ | | |
| `storage_path` | ✓ | ✓ | | object name in bucket `asset-photos`; see Storage below; unique |
| `is_primary` | ✓ | ✓ | ✓ | setting `true` clears the asset's previous primary photo automatically |
| `created_by`, `created_at` | ✓ | | | server-set |

- **Read:** members. **Insert, update and delete:** Manager+. Each asset has at most 10 photos.
- Add a photo in two steps: upload the file to Storage first, then `POST /rest/v1/asset_photos`.
  Remove a photo the same way in reverse: `DELETE /rest/v1/asset_photos?id=eq.{id}`, then delete the storage object.

### `asset_history` (read-only, append-only)

Columns: `id, organization_id, asset_id, event, actor_member_id, handover_id, details, occurred_at`.

- **Read:** members. No client writes. Rows can never be edited or deleted.
- `actor_member_id` is the member who caused the event. It is null for service-role changes.
- `handover_id` is set by the handover events in M3.

| `event` | `details` |
|---|---|
| `created` | `{"asset_tag","name","category"}` |
| `updated` | `{"changes": {"<column>": {"old": …, "new": …}, …}}` (excludes `updated_at`, `status`, `archived_at` and `qr_token`, which have their own events) |
| `status_changed` | `{"from","to"}` |
| `archived` / `restored` | `{}` |
| `qr_rotated` | `{}` (the token is never written to history) |
| `photo_added` / `photo_removed` | `{"photo_id","storage_path"}` |

M3 will add `handover_*` events.

Sync it per asset with `GET /rest/v1/asset_history?asset_id=eq.{id}&order=occurred_at.desc`, or per
organization with `organization_id=eq.{org}&occurred_at=gt.{cursor}`.

## RPCs (`POST /rest/v1/rpc/<name>`)

### `create_asset(p jsonb) → jsonb`

```json
{ "p": {
  "client_id": "uuid (required)",
  "organization_id": "uuid (required)",
  "name": "required", "category": "required",
  "asset_tag": "optional – generated when absent/blank",
  "brand": null, "model": null, "serial_number": null, "description": null,
  "condition": "good", "location_id": null, "department_id": null
} }
```

Returns the full `assets` row as a JSON object, with the same keys as the table.

The call is idempotent on `client_id`. If an asset with that `client_id` already exists in one of your
organizations, it is returned unchanged and the payload is ignored. If the `client_id` is already used
in an organization you are not in, the call raises `VALIDATION_FAILED`.

Unknown keys, including `status` and `created_by`, are ignored.

Errors: `NOT_AUTHORIZED`, `VALIDATION_FAILED`, `PLAN_LIMIT_REACHED`, `ASSET_TAG_TAKEN`.

### `resolve_qr(p_token text) → jsonb`

`{"p_token":"<qr_token>"}` returns `{"asset_id":"uuid","organization_id":"uuid"}`. It works for any
asset in an organization where you are an active member, including archived assets. Every other case
raises `ASSET_NOT_FOUND`.

### `rotate_qr_token(p_asset_id uuid) → jsonb`

`{"p_asset_id":"uuid"}` returns `{"qr_token":"<new token>"}`. Manager+ only (otherwise
`NOT_AUTHORIZED`). For an asset outside your organizations it raises `ASSET_NOT_FOUND`.

The old token stops resolving immediately. Print a new label. The rotation writes a `qr_rotated`
history event and an audit entry.

### `asset_categories(p_organization_id uuid) → text[]` (set of text)

`{"p_organization_id":"uuid"}` returns the organization's distinct categories of non-archived assets,
most-used first and then by name. Use it for autocomplete. Members only (otherwise `NOT_AUTHORIZED`).

## Storage: bucket `asset-photos`

- Private bucket. The size limit is 5 MB per file. Allowed MIME types: `image/jpeg`, `image/png`, `image/webp`.
- Object name: `{organization_id}/{asset_id}/{file}`. `{file}` matches `[A-Za-z0-9._-]{1,100}`, has no
  further `/`, and ends in `.jpg`, `.jpeg`, `.png` or `.webp`. Use a fresh UUID for each photo, for
  example `{org}/{asset}/{uuid}.jpg`. The same string goes into `asset_photos.storage_path`.
- **Read** (download or signed URL): members of the organization in the first path segment.
  **Upload and delete:** Manager+ of that organization. **No overwrite or update:** files are immutable,
  so a new photo gets a new name.
- Compress on the device before upload (max 1600 px, JPEG quality 80) and strip EXIF location data.
  Show photos with short-lived signed URLs.

## QR codes

- The QR encodes `handover://a/<qr_token>`. The app must also accept
  `https://<future-domain>/a/<qr_token>`. Take the last path segment as the token and call `resolve_qr`.
- The token is 22 URL-safe characters (128 random bits). It is opaque: it is not the asset id and it
  reveals nothing about the asset or the organization. Resolving it needs a signed-in member of the
  owning organization. Outsiders get `ASSET_NOT_FOUND`.

## Testing note

The pgTAP suite runs in CI against the real Supabase CLI (`supabase test db`), which includes the real
`storage` schema. Local runs without Docker use a minimal stand-in for `auth` and `storage`.
