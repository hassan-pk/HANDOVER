# Asset import & export API (Phase 3)

Bulk CSV import and export of assets, the first integration. This is the contract between the clients
(Android app and web dashboard) and the Supabase backend. The source of truth is
`supabase/migrations/20261216000001_import_branding.sql`. Its pgTAP tests are in
`supabase/tests/database/08_import_export.test.sql`.

"Manager+" means `owner`, `admin` or `manager`. Errors use the format described in
[assets.md](assets.md#errors): SQLSTATE `P0001`, the code in `message`, the explanation in `details`.

## Where the CSV is parsed

**The client parses the CSV. The server never sees the file.** The app or web dashboard reads the
file, maps the header row to the column keys below, and sends the rows to `import_assets` as a JSON
array of objects. This keeps the backend free of CSV dialect handling and lets the client show a
preview before anything is uploaded.

## CSV format

| Property | Value |
|---|---|
| Encoding | UTF-8. A leading byte-order mark (BOM) is allowed; the client strips it. |
| Delimiter | Comma (`,`). |
| Quoting | RFC 4180: fields that contain a comma, a double quote or a line break are wrapped in double quotes; a double quote inside a field is written twice (`""`). |
| Line endings | `\r\n` or `\n`. |
| Header row | Required. Header names are matched case-insensitively after trimming. The order of columns is free. |
| Rows | At most **1000** data rows per import. Split larger files. Completely empty lines are skipped by the client. |

### Columns

| Header | Required | Max length | Notes |
|---|---|---|---|
| `asset_tag` | no | 32 | Leave blank to have the server generate `AST-0001`, `AST-0002`, … Must not repeat within the file or match an existing asset tag in the organization (case-insensitive). |
| `name` | **yes** | 120 | |
| `category` | **yes** | 60 | Free text. |
| `brand` | no | 120 | |
| `model` | no | 120 | |
| `serial_number` | no | 120 | |
| `description` | no | 2000 | |
| `condition` | no | | One of `new`, `good`, `fair`, `poor`, `damaged`, `unusable`, in any letter case (`New`, `GOOD` work). Blank means `good`. |
| `location` | no | | The **name** of an existing, non-archived location. Matched case-insensitively. |
| `department` | no | | The **name** of an existing, non-archived department. Matched case-insensitively. |

Every value is trimmed. Blank values count as absent. Unknown locations and departments are **not**
created automatically: create them first, then import.

The client should drop columns that are not in this table (for example `status`, `id` or the
timestamps from an export) and tell the user which columns were ignored. If it sends them anyway,
the server reports each as `UNKNOWN_FIELD` so that a mistyped header (`serial` instead of
`serial_number`) never loses data silently.

Example:

```csv
asset_tag,name,category,brand,model,serial_number,condition,location,department,description
LAP-0001,Dell XPS 13,Laptop,Dell,9340,SN-48213,New,HQ,IT,"16 GB, 512 GB SSD"
,Office chair,Furniture,,,,good,HQ,,
PHN-0007,iPhone 15,Phone,Apple,A3090,F2LXK1,fair,Warehouse,Sales,"Screen has a ""minor"" scratch"
```

The rows sent to the server for the first two lines:

```json
[
  {"asset_tag":"LAP-0001","name":"Dell XPS 13","category":"Laptop","brand":"Dell","model":"9340",
   "serial_number":"SN-48213","condition":"New","location":"HQ","department":"IT","description":"16 GB, 512 GB SSD"},
  {"asset_tag":"","name":"Office chair","category":"Furniture","condition":"good","location":"HQ"}
]
```

Values must be JSON strings (numbers are accepted and stored as text) or `null`.

## Flow: dry run, then confirm

1. **Dry run.** Call `import_assets` with `p_dry_run: true` (the default). Nothing is written. The
   response contains a fresh `import_id` (or the one you passed), a per-row report and the summary.
2. **Fix.** Show the invalid rows with their errors. The user corrects the file, and the client dry-runs
   again. Keep the same `import_id` while the file is the same import.
3. **Confirm.** Call `import_assets` with `p_dry_run: false` and the `import_id`. The import is
   **all-or-nothing**: if any row is invalid, nothing is created and the same kind of report comes back
   (the valid rows keep the status `valid`). Otherwise every valid row is created in one transaction.

## Idempotency

`p_import_id` is required when `p_dry_run` is `false`. Each row's asset gets a deterministic
`client_id` derived from the organization, the import id and the row index (an MD5-based, version-5
style UUID). Re-sending the same import with the same `import_id` (for example after a timeout) does
not create anything twice: rows created earlier come back with status `duplicate` and their
`asset_id`. A dry run with an `import_id` also reports those duplicates.

Because rows are identified by their **index**, use a new `import_id` for a different or re-ordered
file. Generate it on the client (UUID v4) or take it from the first dry run.

## RPCs (`POST /rest/v1/rpc/<name>`)

### `import_assets(p_organization_id uuid, p_rows jsonb, p_dry_run boolean = true, p_import_id uuid = null) → jsonb`

Manager+ of the organization only.

```json
{"p_organization_id":"uuid","p_rows":[{"name":"…","category":"…"}],"p_dry_run":true,"p_import_id":null}
```

Response:

```json
{
  "dry_run": true,
  "import_id": "uuid",
  "summary": {
    "total": 3, "valid": 2, "invalid": 1, "created": 0, "skipped_duplicates": 0,
    "plan_limit_exceeded": false, "slots_available": 23
  },
  "rows": [
    {"index": 0, "status": "valid", "errors": []},
    {"index": 1, "status": "invalid", "errors": [
      {"field": "condition", "code": "INVALID_CONDITION", "message": "Condition must be one of: new, good, fair, poor, damaged, unusable."},
      {"field": "location", "code": "UNKNOWN_LOCATION", "message": "No location named \"Warehose\"."}
    ]},
    {"index": 2, "status": "valid", "errors": []}
  ]
}
```

- `index` is the 0-based position in `p_rows` (the CSV data row number minus one, when the client skips no lines).
- `status`: `valid` (would be or could be created), `invalid` (see `errors`), `created` (with
  `asset_id`), `duplicate` (already created by an earlier run of this import; with `asset_id`).
- `summary.valid` counts rows that are valid and not yet created. `slots_available` is the number of
  assets that can still be added under the plan (`null` when unlimited). `plan_limit_exceeded` is true
  when creating every valid row would exceed the plan.

Row error codes (in the report, never raised):

| Code | Field | Meaning |
|---|---|---|
| `REQUIRED` | `name`, `category` | Missing or blank. |
| `TOO_LONG` | any text field | Longer than the limit in the column table. |
| `INVALID_CONDITION` | `condition` | Not one of the six conditions. |
| `DUPLICATE_IN_FILE` | `asset_tag` | The tag also appears in an earlier row of the file (case-insensitive). The message names that row. |
| `ASSET_TAG_TAKEN` | `asset_tag` | An asset in the organization (archived ones included) already has the tag. |
| `UNKNOWN_LOCATION` | `location` | No non-archived location with that name in this organization. |
| `UNKNOWN_DEPARTMENT` | `department` | No non-archived department with that name in this organization. |
| `UNKNOWN_FIELD` | the key | A key that is not one of the ten columns. |
| `INVALID_TYPE` | the key | The value is an object, array or boolean. |
| `INVALID_ROW` | `null` | The row is not a JSON object. |

Raised errors (the whole call fails):

| Code | When |
|---|---|
| `NOT_AUTHORIZED` | Not signed in, not an active member, or not Manager+. |
| `VALIDATION_FAILED` | `p_rows` is not an array, is empty or has more than 1000 rows; or `p_dry_run` is `false` without `p_import_id`. |
| `PLAN_LIMIT_REACHED` | Real import, every row valid, but the valid rows exceed the free slots. `details` names the limit, the free slots and how many the import needs. Nothing is created. In a dry run this is reported as `plan_limit_exceeded: true` instead. |

What a created asset gets: exactly what `create_asset` gives it. The insert goes through the M2 triggers,
so `created_by` is the caller, tags are generated when blank, status is `available`, references and the
plan limit are re-checked, and each asset gets a `created` history event and a row audit entry. A real
import also writes one `rpc:import_assets` audit entry (entity type `asset_import`, entity id = the
`import_id`) holding the summary only, never row contents. Dry runs are not audited.

A real import locks the organization's asset creation for its duration, so concurrent imports and asset
creations are serialized.

### `export_assets(p_organization_id uuid, p_include_archived boolean = false) → table`

Every active member of the organization can export (otherwise `NOT_AUTHORIZED`). The function runs as
the caller (`SECURITY INVOKER`), so row-level security applies.

Columns, in this order:

`id, asset_tag, name, category, brand, model, serial_number, description, condition, status, location, department, created_at, updated_at, archived_at`

- `location` and `department` are names, not ids, matching the import columns.
- `status` is the asset's current status.
- Archived assets are excluded unless `p_include_archived` is `true`.
- Rows are ordered by asset tag (case-insensitive).

Because the result is a table, PostgREST can return CSV directly:
`POST /rest/v1/rpc/export_assets` with `Accept: text/csv`. Clients can also request JSON and write
the CSV themselves (UTF-8, comma, RFC 4180 quoting, header row as above).

**`qr_token` is deliberately not exported.** The token is a bearer secret: whoever holds it can resolve
the asset. A spreadsheet is copied, emailed and shared far beyond the organization, and a token in it
cannot be withdrawn without rotating every QR code. Labels are printed from the app or the web
dashboard, which read the token through the normal, row-level-secured `assets` table.

Exported files can be re-imported into another organization after dropping the columns that are not
import columns (`id`, `status` and the timestamps).

## Limits

| Limit | Value |
|---|---|
| Rows per import call | 1000 |
| Assets created | Subject to the plan's active-asset limit (free: 25, pro: 250, business: 5000, enterprise: unlimited). |
| Who can import | Manager+ |
| Who can export | Any active member |
