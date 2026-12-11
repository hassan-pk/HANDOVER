# Reports & analytics API (Phase 2 reports, Phase 3 analytics)

Read-only reporting over the handover ledger, for the Android app's Reports and Activity screens, the
web dashboard and CSV export. This is the contract between the clients and the Supabase backend. The
source of truth is `supabase/migrations/20261221000001_reports.sql`. Its pgTAP tests are in
`supabase/tests/database/13_reports.test.sql` and `supabase/tests/database/14_analytics.test.sql`.

"Manager+" means `owner`, `admin` or `manager`. Errors use the format described in
[assets.md](assets.md#errors): SQLSTATE `P0001`, the code in `message`, the explanation in `details`.
Nothing here writes data, so nothing is audited.

| RPC (`POST /rest/v1/rpc/<name>`) | Caller | Returns |
|---|---|---|
| `report_assets(p_organization_id uuid, p_filters jsonb = '{}')` | Manager+ | table, one row per asset |
| `report_members(p_organization_id uuid, p_filters jsonb = '{}')` | Manager+ | table, one row per member |
| `report_departments(p_organization_id uuid, p_filters jsonb = '{}')` | Manager+ | table, one row per department |
| `report_handovers(p_organization_id uuid, p_filters jsonb = '{}')` | Manager+ | table, one row per handover |
| `open_discrepancies(p_organization_id uuid)` | Manager+ | table, one row per unresolved discrepancy |
| `analytics_overview(p_organization_id uuid, p_from date, p_to date, p_bucket text = 'week')` | Manager+ | jsonb |
| `my_activity(p_organization_id uuid, p_limit int = 50)` | any active member | table, the caller's own feed |

## Visibility

- **Manager+ RPCs** (`report_*`, `open_discrepancies`, `analytics_overview`) are refused with
  `NOT_AUTHORIZED` for plain members, members of other organizations, suspended or removed members and
  callers who are not signed in. An unknown organization id gives the same error, so ids never leak
  across tenants. Owners, admins and managers can already read every handover, acknowledgement,
  discrepancy, assignment and history event of their organization under row-level security, so these
  functions run as `SECURITY DEFINER`, restricted to that one organization, and return exactly what
  RLS would let the caller read. Managers see member email addresses, as in `team_overview`.
- **`my_activity`** runs as the caller (`SECURITY INVOKER`): the table policies apply on top of its
  own "mine only" filter. A member sees only handovers they are party to, and only the history of
  those handovers (the M3 `asset_history` policy).

## Filters (`p_filters`)

`p_filters` is a JSON object (or `null`, meaning no filters). Every key is optional; a JSON `null`
value counts as absent. **Keys a report does not support are rejected** with `VALIDATION_FAILED`
(the message lists the supported keys), so a mistyped filter never silently widens a report.

| Key | Value | Meaning |
|---|---|---|
| `from` | `"YYYY-MM-DD"` | First day of the range, inclusive, in the **organization's time zone**. |
| `to` | `"YYYY-MM-DD"` | Last day of the range, inclusive, in the organization's time zone. |
| `department_id` | uuid | A department of this organization (archived ones allowed). |
| `location_id` | uuid | A location of this organization (archived ones allowed). |
| `category` | text, 1–60 chars | Asset category; trimmed and matched case-insensitively. |
| `status` | text | The report's own kind of status: asset, member or handover status (see the table below). |
| `type` | `issue` \| `transfer` \| `return` | `report_handovers` only. |
| `include_archived` | boolean | `report_assets` only. Default `false`. |

A range `from`–`to` covers the instants `[from 00:00, to + 1 day 00:00)` in the organization's time
zone (`organizations.timezone`). Either end may be omitted (open-ended). `VALIDATION_FAILED` is raised
for: `from` after `to`; malformed, impossible (`2026-02-30`) or non-string dates; ids that are not
UUIDs or belong to another organization; unknown status or type values; a blank or over-long category;
a non-boolean `include_archived`. Report ranges have no maximum length; the analytics range does
(366 days).

Supported keys per report:

| Report | from / to | department_id | location_id | category | status | type | include_archived |
|---|---|---|---|---|---|---|---|
| `report_assets` | ✔ scopes `handovers_in_range` only | ✔ the asset's department | ✔ the asset's location | ✔ | asset status | | ✔ |
| `report_members` | ✔ scopes the activity counts | ✔ the member's department | | | member status | | |
| `report_departments` | ✔ scopes `handovers_in_range` | ✔ only that department | | | | | |
| `report_handovers` | ✔ initiation time | ✔ sender's **or** receiver's department | ✔ the handover's location | ✔ the asset's category | handover status | ✔ | |

### When a handover happened

A handover is initiated at `created_at`. Its **finalisation time** is:

| Status | Finalised at |
|---|---|
| `completed` | `completed_at` |
| `rejected` | the receiver's acknowledgement time (`handover_acknowledgements.acknowledged_at`, party `receiver`) |
| `cancelled` | `cancelled_at` |
| `expired` | `expires_at` (the expiry job runs every 15 minutes, but the handover lapsed at `expires_at`) |
| `pending` | not finalised |

A "move" is a completed handover (issue, transfer or return); rejected, cancelled and expired handovers
change nobody's custody.

Department attribution uses each member's **current** department: the schema keeps no history of
department membership.

## CSV

Every RPC except `analytics_overview` returns a table, so PostgREST returns CSV directly:

```
POST /rest/v1/rpc/report_handovers
Accept: text/csv
Content-Type: application/json

{"p_organization_id":"…","p_filters":{"from":"2026-11-01","to":"2026-11-30","status":"completed"}}
```

The header row is the column list below, in that order. Timestamps are ISO 8601 with offset; convert
them to the organization's time zone for display. Clients may instead request JSON and write the CSV
themselves (UTF-8, comma, RFC 4180 quoting). PostgREST's `limit` / `offset` parameters and `Range`
headers page through any of these tables, and `select=` picks columns.

## `report_assets` → table

One row per asset, ordered by asset tag (case-insensitive). Archived assets are left out unless
`include_archived` is `true`. The date range never hides an asset; it only scopes `handovers_in_range`.

| Column | Type | Notes |
|---|---|---|
| `asset_id` | uuid | |
| `asset_tag`, `name`, `category`, `brand`, `model`, `serial_number` | text | |
| `condition` | asset_condition | Last recorded condition. |
| `status` | asset_status | |
| `location_id`, `location` | uuid, text | The asset's location and its name. |
| `department_id`, `department` | uuid, text | The asset's own department and its name. |
| `holder_member_id`, `holder_name`, `holder_department` | uuid, text, text | Current holder (open assignment); `null` when nobody holds it. |
| `held_since` | timestamptz | Start of the open assignment. |
| `days_with_current_holder` | int | Whole days since `held_since` (0 on the first day); `null` without a holder. |
| `last_handover_at` | timestamptz | Completion time of the latest completed handover (the last custody change); `null` if it never moved. |
| `handovers_in_range` | int | Completed handovers of the asset completed in `from`–`to` (all time without a range). |
| `open_discrepancies` | int | Unresolved discrepancies on any of the asset's handovers. |
| `created_at`, `archived_at` | timestamptz | |

## `report_members` → table

One row per member of the organization, every status unless `status` is given, ordered by status
(active, suspended, removed), then name.

| Column | Type | Notes |
|---|---|---|
| `member_id`, `full_name`, `email` | uuid, text, text | |
| `role`, `status` | member_role, member_status | |
| `department_id`, `department` | uuid, text | |
| `job_title`, `employee_code` | text | |
| `assets_held` | int | Open assignments now. |
| `handovers_sent` | int | Handovers the member sent, initiated in range (any status). |
| `handovers_received` | int | Handovers the member received and accepted (completed), completed in range. |
| `pending_actions` | int | Pending, not yet expired handovers waiting for the member's response, now. |
| `rejected_count` | int | Handovers the member rejected, rejected in range. |
| `discrepancies_reported` | int | Discrepancies the member reported, reported in range. |
| `last_activity_at` | timestamptz | Latest history event the member caused (handover requests and responses, cancellations, asset edits); `null` if none. Not range-bound. |

## `report_departments` → table

One row per non-archived department (or, with `department_id`, only that department, archived or not),
ordered by name, then a row with `department_id = null` for members without a department (left out
when filtering by department). Clients label it "No department".

| Column | Type | Notes |
|---|---|---|
| `department_id`, `department`, `archived_at` | uuid, text, timestamptz | |
| `members` | int | Active members in the department now. |
| `assets_held` | int | Assets currently held by members of the department. |
| `handovers_in_range` | int | Handovers initiated in range whose sender or receiver is in the department. |
| `open_discrepancies` | int | Unresolved discrepancies on handovers whose sender or receiver is in the department. |

A handover between two departments counts once for each, so totals across departments can exceed the
organization's handover count.

## `report_handovers` → table

Handovers initiated in the range, newest first.

| Column | Type | Notes |
|---|---|---|
| `handover_id`, `receipt_number` | uuid, text | `receipt_number` only for completed handovers. |
| `type`, `status` | handover_type, handover_status | |
| `asset_id`, `asset_tag`, `asset_name`, `asset_category` | uuid, text, text, text | |
| `sender_member_id`, `sender_name` | uuid, text | |
| `receiver_member_id`, `receiver_name` | uuid, text | For an external recipient (Phase 2) `receiver_member_id` is `null` and `receiver_name` is their name. |
| `location_id`, `location` | uuid, text | The handover's location, if one was given. |
| `initiated_at` | timestamptz | `created_at`. |
| `completed_at` | timestamptz | |
| `finalized_at` | timestamptz | See [When a handover happened](#when-a-handover-happened); `null` while pending. |
| `duration_to_confirm_minutes` | numeric | `completed_at − initiated_at` in minutes, 2 decimals, completed handovers only. |
| `receiver_decision` | ack_decision | `confirmed`, `accepted_with_discrepancies` or `rejected`; `null` before the receiver responds. |
| `discrepancy_count`, `open_discrepancy_count` | int | All discrepancies of the handover, and the unresolved ones. |

## Discrepancy workflow

### `open_discrepancies(p_organization_id uuid) → table`

The manager work queue: every unresolved discrepancy of the organization, oldest first.

| Column | Type | Notes |
|---|---|---|
| `discrepancy_id`, `type`, `description`, `reported_at` | uuid, discrepancy_type, text, timestamptz | |
| `age_days` | int | Whole days since it was reported. |
| `reported_by_member_id`, `reported_by_name` | uuid, text | |
| `accessory_name`, `photo_path` | text | The accessory it concerns and the evidence photo's object path in the `handover-photos` bucket, if any. |
| `handover_id`, `handover_type`, `handover_status`, `receipt_number` | | |
| `asset_id`, `asset_tag`, `asset_name` | | |
| `sender_member_id`, `sender_name`, `receiver_member_id`, `receiver_name` | | |

Resolve each one with M3's `resolve_discrepancy(p_discrepancy_id, p_note)` (Manager+, a note of
1–1000 characters, once; see [handovers.md](handovers.md)). It then drops out of this list and out of
the open counts of every report. This migration leaves `resolve_discrepancy` unchanged. Known gaps,
deliberately not addressed here: resolving writes no `asset_history` event and sends no notification
to the reporter. The audit log (`rpc:resolve_discrepancy`) and the discrepancy row's `resolved_at`,
`resolved_by` and `resolution_note` are the record. Members keep reading the discrepancies of their own
handovers through the `handover_discrepancies` table (RLS).

## `analytics_overview(p_organization_id uuid, p_from date, p_to date, p_bucket text = 'week') → jsonb`

Manager+. `p_from` and `p_to` are required, inclusive, in the organization's time zone, `p_from ≤ p_to`,
and the range is at most **366 days** (`p_to − p_from ≤ 365`). `p_bucket` is `day`, `week` (ISO weeks,
starting Monday) or `month`, in any letter case. Anything else is `VALIDATION_FAILED`.

```json
{
  "organization_id": "uuid",
  "from": "2026-11-01",
  "to": "2026-11-30",
  "bucket": "week",
  "timezone": "Asia/Karachi",
  "series": [
    {"bucket_start": "2026-10-26", "issued": 2, "transferred": 0, "returned": 1, "rejected": 0, "cancelled": 0, "expired": 0},
    {"bucket_start": "2026-11-02", "issued": 5, "transferred": 1, "returned": 2, "rejected": 1, "cancelled": 1, "expired": 0}
  ],
  "totals": {"completed": 11, "rejected": 1, "cancelled": 1, "expired": 0, "completed_with_discrepancies": 2},
  "median_time_to_confirm_minutes": 14.5,
  "p90_time_to_confirm_minutes": 182.25,
  "rejection_rate": 0.0833,
  "discrepancy_rate": 0.1818,
  "top_categories_by_movement": [{"category": "Laptop", "handovers": 7}, {"category": "Phone", "handovers": 4}],
  "assets_idle_over_90_days": 3,
  "utilisation_rate": 0.6250
}
```

- **`series`**: one entry per bucket, from the bucket containing `p_from` to the bucket containing
  `p_to`, zero-filled, ordered by `bucket_start` (a local date). Each handover counts once, in the
  bucket of its local finalisation time: completed handovers by type as `issued`, `transferred` and
  `returned`; `rejected`, `cancelled` and `expired` by status. Pending handovers are not counted. The
  first and last buckets may start before `p_from` or end after `p_to`; only events inside the range
  are counted.
- **`totals`**: the same outcomes over the whole range, plus completed handovers with at least one
  discrepancy.
- **`median_time_to_confirm_minutes`**, **`p90_time_to_confirm_minutes`**: percentiles (linear
  interpolation, `percentile_cont`) of `completed_at − created_at` over handovers completed in range,
  2 decimals; `null` when none completed.
- **`rejection_rate`**: rejected ÷ (completed + rejected) in range, 4 decimals; `null` when nobody
  responded.
- **`discrepancy_rate`**: completed handovers with at least one discrepancy ÷ completed handovers in
  range, 4 decimals; `null` when none completed.
- **`top_categories_by_movement`**: up to 5 asset categories by completed handovers in range, ties by
  name.
- **`assets_idle_over_90_days`** (now, not range-bound): assets that are not archived, retired or lost
  whose last custody change (or creation, if they never moved) was more than 90 days ago.
- **`utilisation_rate`** (now, not range-bound): assets with status `assigned` ÷ assets that are
  neither archived nor retired, 4 decimals; `null` when there are none.

## `my_activity(p_organization_id uuid, p_limit int = 50) → table`

Any active member (`NOT_AUTHORIZED` otherwise); `p_limit` from 1 to 200 (`VALIDATION_FAILED`
otherwise). The caller's Activity tab feed, newest first:

- the lifecycle events of every handover the caller sent or received: `handover_requested`,
  `handover_completed`, `returned`, `handover_rejected`, `handover_cancelled`, `handover_expired`,
  whoever caused them;
- lifecycle events the caller caused on other handovers (a manager cancelling someone's handover);
- events without a handover that the caller caused (`created`, `updated`, `status_changed`, `archived`,
  `restored`, `qr_rotated`, `photo_added`, `photo_removed`; in practice by managers).

The asset side effects of a handover (`status_changed` and `updated` rows carrying the handover id)
are left out: the lifecycle event already describes them.

| Column | Type | Notes |
|---|---|---|
| `event_id`, `occurred_at`, `event` | uuid, timestamptz, text | The `asset_history` row. |
| `asset_id`, `asset_tag`, `asset_name` | uuid, text, text | |
| `actor_member_id`, `actor_name` | uuid, text | Who caused the event; `null` for the expiry job. |
| `handover_id`, `handover_type`, `handover_status`, `receipt_number` | | The handover's **current** state; `null` for events without a handover. |
| `my_role` | text | `sender`, `receiver`, or `null` when the caller is not a party. |
| `counterparty_member_id`, `counterparty_name` | uuid, text | The other party, when the caller is one. |
| `details` | jsonb | The history event's details. |

## Errors

| Code | When |
|---|---|
| `NOT_AUTHORIZED` | Not signed in; not an active member of the organization; or, for the Manager+ RPCs, a plain member. |
| `VALIDATION_FAILED` | Bad `p_filters` (see [Filters](#filters-p_filters)); a missing, reversed or too long analytics range; an unknown bucket; `p_limit` out of range. |

## Performance

Every query is scoped to one organization and uses set-based aggregation (grouped CTEs joined once,
no per-row subqueries). The migration adds these indexes:

| Index | Used by |
|---|---|
| `handovers (organization_id, created_at)` | Initiation-time ranges: `report_handovers`, `report_departments`, `report_members` (sent); bounds the `analytics_overview` scan (`created_at < range end`). |
| `handovers (organization_id, completed_at) where status = 'completed'` | Moves and custody changes: `report_assets`, `report_members` (received), idle assets. |
| `asset_assignments (organization_id, member_id) where ended_at is null` | Current holders of one organization (`report_assets`, `report_members`, `report_departments`). M3 only indexed assignments by asset and by member. |
| `handover_discrepancies (organization_id, created_at)` | `report_members` (reported in range), `open_discrepancies` (oldest first). |
| `asset_history (actor_member_id, occurred_at desc) where actor_member_id is not null` | `my_activity` (events I caused), `report_members` (`last_activity_at`). |
