# Team management API (Phase 2)

Postgres RPC functions, called through PostgREST (`POST /rest/v1/rpc/<name>` with a JSON body of the
named arguments, or `supabase.postgrest.rpc(...)` on Android). Defined in
`supabase/migrations/20261215000001_team_management.sql`; tested in
`supabase/tests/database/06_team_management.test.sql`.

All functions require a signed-in user (`authenticated`); `anon` cannot execute them. Every state
change writes an `rpc:<function>` row to `audit_logs` in addition to the per-row audit trigger.
`team_overview` is read-only and is not audited. Membership changes lock the organization row, so
plan limits and employee-code uniqueness hold under concurrent calls.

## Errors

Business-rule violations are raised with SQLSTATE `P0001`; `message` is the code below and `details`
is a human-readable sentence.

| Code | Meaning |
|---|---|
| `NOT_AUTHORIZED` | Not signed in, not an active member with the required role, or the id belongs to another organization or does not exist (the two are not distinguished, so ids never leak across organizations). |
| `VALIDATION_FAILED` | Bad input or a rule about the target (see each function). |
| `PLAN_LIMIT_REACHED` | Reactivating a member would exceed the plan's active-member limit. |
| `MEMBER_HOLDS_ASSETS` | The member still holds assets; record their return or transfer first. |
| `OWNER_MUST_TRANSFER` | The owner tried to leave while other active members remain. |

## Role matrix

| Action | owner | admin | manager | member |
|---|:-:|:-:|:-:|:-:|
| `team_overview` (everyone listed) | ✔ | ✔ | ✔ | ✔ |
| …see other people's emails | ✔ | ✔ | ✔ | own only |
| `update_member`: department, job title, employee code | ✔ | ✔ | | |
| `update_member`: role manager ↔ member | ✔ | ✔ (not of owner/admins) | | |
| `update_member`: grant / revoke admin | ✔ | | | |
| `set_member_status` on managers and members | ✔ | ✔ | | |
| `set_member_status` on admins | ✔ | | | |
| `transfer_ownership` | ✔ | | | |
| `leave_organization` | only if sole active member (archives the org) | ✔ | ✔ | ✔ |
| `archive_department` / `restore_department` | ✔ | ✔ | | |
| `archive_location` / `restore_location` | ✔ | ✔ | ✔ | |

Nobody can change their own role or status, nobody can suspend or remove the owner, and the owner
role moves only through `transfer_ownership`.

**Email privacy.** `team_overview` returns `email` for every member only to owners, admins and
managers (who invite, issue and chase people). A plain member gets their own email and `null` for
everyone else. Names, avatars, roles, departments and job titles are visible to all members.
(Direct `profiles` reads under RLS are unchanged; the app should use `team_overview` for the Team
screen.)

## Functions

### `update_member`

```
update_member(
  p_member_id uuid,
  p_role public.member_role default null,     -- 'admin' | 'manager' | 'member'
  p_department_id uuid default null,
  p_job_title text default null,
  p_employee_code text default null,
  p_clear_department boolean default false
) → jsonb  -- the organization_members row
```

Null arguments leave a field unchanged. A blank (`""` or whitespace) job title or employee code
clears it; `p_clear_department: true` clears the department. Values are trimmed. Passing the role the
member already has is not a role change.

Rules → errors:

- caller not owner/admin of the member's organization → `NOT_AUTHORIZED`
- `p_role = 'owner'` → `VALIDATION_FAILED` (use `transfer_ownership`)
- changing your own role → `VALIDATION_FAILED`
- changing the owner's role, an admin changing another admin's role, an admin granting admin → `NOT_AUTHORIZED`
- member is `removed` → `VALIDATION_FAILED`
- department unknown, of another organization or archived; both `p_department_id` and `p_clear_department` → `VALIDATION_FAILED`
- job title > 80 or employee code > 40 characters → `VALIDATION_FAILED`
- employee code already used by another **active** member (case-insensitive) → `VALIDATION_FAILED`

Returns the full member row, e.g.

```json
{"id": "…", "organization_id": "…", "user_id": "…", "role": "member", "status": "active",
 "department_id": "…", "job_title": "Technician", "employee_code": "EMP-1",
 "joined_at": "…", "created_at": "…", "updated_at": "…"}
```

### `set_member_status`

```
set_member_status(p_member_id uuid, p_status public.member_status) → jsonb  -- member row
```

`p_status`: `active`, `suspended` or `removed`. Setting the status the member already has returns
the row unchanged (not audited).

- caller not owner/admin → `NOT_AUTHORIZED`; admin targeting an admin, or anyone targeting the owner → `NOT_AUTHORIZED`
- own status, null status → `VALIDATION_FAILED`
- suspending/removing a member who holds assets → `MEMBER_HOLDS_ASSETS`
- reactivating when active members ≥ `plan_limit(org, 'members')` → `PLAN_LIMIT_REACHED`
  (pending invitations are not counted here, matching `accept_invitation`)
- reactivating when another active member now uses the same employee code → `VALIDATION_FAILED`

On reactivation a department archived in the meantime is cleared; a member reactivated from
`removed` gets a fresh `joined_at`. Suspended and removed members lose access to the organization
immediately (all RLS checks require `status = 'active'`).

### `transfer_ownership`

```
transfer_ownership(p_organization_id uuid, p_new_owner_member_id uuid) → jsonb
```

```json
{"organization_id": "…", "previous_owner_member_id": "…", "new_owner_member_id": "…"}
```

Only the current owner. The target must be an active member of the same organization other than the
caller (else `VALIDATION_FAILED`). In one transaction, with the organization row locked: the current
owner becomes `admin`, then the target becomes `owner` (so `organization_members_one_owner_uq` always
holds). The swap itself is `private.swap_owner(org, from_member, to_member)`, executable by
`service_role` only, for reuse by account deletion.

### `leave_organization`

```
leave_organization(p_organization_id uuid) → jsonb
```

```json
{"organization_id": "…", "member_id": "…", "organization_archived": false}
```

Any active member; their membership becomes `removed`.

- not an active member → `NOT_AUTHORIZED`
- owner while other active members exist → `OWNER_MUST_TRANSFER`
- caller holds assets → `MEMBER_HOLDS_ASSETS`

If the owner is the only active member, the organization is archived (`archived_at = now()`), its
pending invitations are revoked, the owner is removed and `organization_archived` is `true`.

### `archive_department` / `restore_department`

```
archive_department(p_department_id uuid) → jsonb  -- departments row
restore_department(p_department_id uuid) → jsonb  -- departments row
```

Owner/admin of the department's organization, else `NOT_AUTHORIZED`. Archiving sets `archived_at`
and clears `department_id` on active and suspended members and on pending invitations of that
department (removed members keep it, for history). Restoring fails with `VALIDATION_FAILED` if an
active department already has the same name (case-insensitive). Both are idempotent: archiving an
archived department, or restoring an active one, returns the row unchanged.

### `archive_location` / `restore_location`

```
archive_location(p_location_id uuid) → jsonb  -- locations row
restore_location(p_location_id uuid) → jsonb  -- locations row
```

Same as departments, for owner/admin/manager. Nothing else is cleared on archive.

### `team_overview`

```
team_overview(p_organization_id uuid) → jsonb
```

Any active member, else `NOT_AUTHORIZED`. Members are ordered by status (`active`, `suspended`,
`removed`), then name.

```json
{
  "organization_id": "…",
  "members": [
    {"member_id": "…", "user_id": "…", "full_name": "Ada Admin", "email": "ada@example.com",
     "avatar_path": null, "role": "admin", "status": "active",
     "department_id": "…", "department_name": "IT", "job_title": "Lead",
     "employee_code": "E-1", "joined_at": "2026-12-11T10:00:00+00:00", "assets_held": 2}
  ],
  "counts_by_role": {"owner": 1, "admin": 2, "manager": 1, "member": 2},
  "plan": {"members_active": 6, "members_limit": 10, "invitations_pending": 1}
}
```

- `email`: see the privacy rule above (`null` when hidden).
- `counts_by_role`: active members only.
- `plan.members_limit`: `null` means unlimited. `invitations_pending` excludes pending invitations
  past their expiry.
- `assets_held`: number of open asset assignments.

## Asset holdings before M3

`asset_assignments` is created by M3 (handovers). Until it exists, `private.member_holds_assets`
returns `false` and `assets_held` is `0`, so `MEMBER_HOLDS_ASSETS` is never raised. Both helpers
look the table up at run time and become live once M3 is applied, with no change to this API.
