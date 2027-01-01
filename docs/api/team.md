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

## Invitations: emails, resend, public preview, sign-up

Defined in `supabase/migrations/20261223000001_invitation_email.sql` (tested in
`supabase/tests/database/15_invitation_email.test.sql`) and
`supabase/migrations/20270101000001_invitation_security.sql` (tested in
`16_invitation_security.test.sql` and `16_security_races.test.sql`), and the Edge Functions
`send-invitation-email` and `accept-invitation-signup` (Deno tests next to them). Setup for owners:
[docs/ops/email.md](../ops/email.md). The M1 RPCs (`create_invitation`, `invitation_preview`,
`accept_invitation`, `revoke_invitation`) are in `20261212000001_organization_rpc.sql`.

### Two links: one proves the inbox, one does not

Every invitation has two random tokens. Both open `/invite/<token>` and both identify the same
invitation; using either one uses it up, and a resend replaces both.

| | Inbox token | Link token |
|---|---|---|
| Exists in | the invitation email, nowhere else | the result of `create_invitation` / `resend_invitation`, for **Share link** |
| Stored as | SHA-256 in `private.invitation_inbox_tokens` | SHA-256 in `organization_invitations.token_hash` |
| Shows that its holder | reads the invited inbox | was given the link by the inviter |
| New account | created already confirmed and joined in one step | ordinary sign-up; usable once the person opened the confirmation email |
| Account that exists | sign in, then accepted | sign in, then accepted |

The inviter never sees the inbox token. That is the point: until 20270101 both were the same token, so
an inviter could create a confirmed account, with a password of their own, in somebody else's name.

Invitations from before that migration have a link token only. Their links still work, emailed ones
too, with the address confirmation; resending one gives it both tokens.

### Who may invite, and how long an invitation lasts

- The owner invites anyone; an admin invites managers and members. **Only the owner invites, or
  resends an invitation to, an admin** (`NOT_AUTHORIZED`), as in `update_member`.
- An invitation is as good as its inviter. When they are suspended, removed, demoted or leave, or
  delete their account, the pending invitations they may no longer send become `revoked` in the same
  transaction. A former owner keeps the ones an admin may send. Reactivation does not bring them back.
- `accept_invitation` checks the inviter's present right again (`INVITATION_INVALID`), and that the
  account's address is confirmed (`NOT_AUTHORIZED`, "Confirm your email address first").

### How an invitation reaches the person

```mermaid
sequenceDiagram
    participant Admin as App / dashboard
    participant DB as Postgres
    participant Fn as send-invitation-email
    participant Resend
    participant Invitee as Invitee's phone
    Admin->>DB: create_invitation (or resend_invitation)
    DB->>DB: store both hashes; email_status = queued
    DB-->>Fn: pg_net POST {invitation_id, inbox token} + x-webhook-secret
    DB-->>Admin: link token
    Admin-->>Admin: shows "Invitation sent to …" (+ share link fallback)
    Fn->>DB: invitation_email_context(id, inbox token)
    Fn->>Resend: POST /emails (Idempotency-Key per send)
    Fn->>DB: record_invitation_email(sent | failed | not_configured)
    Resend-->>Invitee: email with https://<web>/invite/<inbox token>
    Invitee->>Invitee: App Link opens the app, or the web page offers Open / Download + Accept
```

- The **raw inbox token exists only** in the pg_net request (deleted from `net.http_request_queue`
  once sent) and in the email; the **raw link token only** in the RPC's result. The database stores
  SHA-256 hashes; the audit trail, the function's logs and its responses (kept by pg_net in
  `net._http_response`) never contain either.
- **An email problem never fails the invitation.** Without the Vault secrets (or pg_net) the
  invitation is created with `email_status = 'not_configured'`.
- Links: `https://<INVITE_LINK_BASE>/invite/<token>` in emails and in the app's / dashboard's
  share-link fallback; `handover://invite/<token>` still works (pasted codes too).

### Delivery state on `organization_invitations`

Readable by owners and admins (same RLS as the rest of the row; column grants to `authenticated`):

| Column | Meaning |
|---|---|
| `email_status` | `queued` (handed to the function), `sent` (accepted by Resend), `failed`, `not_configured`; `null` for invitations from before this feature |
| `email_error` | code of the last failure: `EMAIL_WEBHOOK_NOT_CONFIGURED`, `EMAIL_QUEUE_FAILED`, `RESEND_NOT_CONFIGURED`, `INVITE_FROM_NOT_CONFIGURED`, `INVITE_LINK_BASE_INVALID`, `RESEND_HTTP_<status>`, `RESEND_TIMEOUT`, `RESEND_NETWORK` (see docs/ops/email.md) |
| `email_queued_at` | when the last send was queued (drives the resend rate limit) |
| `email_sent_at` | when Resend accepted the last send |
| `email_send_count` | sends so far (1 after create, +1 per resend) |

`signup_attempts` / `signup_window_start` (the sign-up rate limit) and `token_hash` are not readable.

`create_invitation` also returns `email_status` (`queued`, `not_configured` or `failed`). `token` is
the link token.

### `resend_invitation`

```
resend_invitation(p_invitation_id uuid) → {"invitation_id", "token", "expires_at", "email_status"}
```

Owners and admins. **Rotates both tokens**: only their hashes are stored, so an old one cannot be
emailed again; the previous links (emailed and shared) stop working, and the invitation gets a fresh
7-day expiry. The new link token is returned for the share-link fallback. Audited as
`rpc:resend_invitation`.

- caller not owner/admin of the invitation's organization, or unknown id → `NOT_AUTHORIZED`
- an admin resending an admin's invitation → `NOT_AUTHORIZED`
- invitation not `pending` (accepted, revoked) → `INVITATION_INVALID`
- last send less than a minute ago → `RATE_LIMITED`
- an expired pending invitation can be resent; if the active members plus the other unexpired
  pending invitations already fill the plan → `PLAN_LIMIT_REACHED`

### `invitation_public_preview` (anon)

```
invitation_public_preview(p_token text) → jsonb
```

Callable **without signing in** (anon key): the web landing page `/invite/<token>` and the app's
join screen while signed out. Never raises.

```json
{"status": "pending", "organization_name": "Acme Ltd", "invited_by_name": "Sam Lee",
 "role": "manager", "email_masked": "a•••@example.com", "expires_at": "2026-12-19T10:00:00+00:00",
 "email_confirmation_required": true}
```

`email_confirmation_required` is `true` for a link token: the page or app then asks for the address and
signs the person up normally instead of offering the one-step sign-up.

Otherwise only `{"status": "expired" | "accepted" | "revoked" | "invalid"}`. An unknown token
answers exactly like a malformed one (`invalid`), so nothing can be learned without a real token
(192 random bits). The full address is never returned to anon; the signed-in
`invitation_preview` is unchanged (and still closed to anon).

### Service-role helpers (Edge Functions only)

| Function | Used by | Does |
|---|---|---|
| `invitation_email_context(p_invitation_id, p_token)` | send-invitation-email | the email's content, only for that invitation's **current inbox** token while pending; else `INVITATION_INVALID` / `INVITATION_EXPIRED` (e.g. revoked or resent before the email went out) |
| `record_invitation_email(p_invitation_id, p_status, p_error, p_send_count)` | send-invitation-email | stores `sent` / `failed` / `not_configured`; an answer for an older send (`p_send_count` ≠ current) is ignored |
| `invitation_signup_context(p_token)` | accept-invitation-signup | validates the token, counts the attempt (10 per hour per invitation, else `RATE_LIMITED`), returns `{invitation_id, organization_id, email, existing_user_id, proves_inbox}` |
| `invitation_signup_check(p_token)` | an accept-invitation-signup deployed before 20270101 | the same without `proves_inbox`, and only for an inbox token (else `INVITATION_INVALID`), so that the old function cannot confirm a copied link |
| `accept_invitation_for_user(p_token, p_user_id)` | accept-invitation-signup | runs `accept_invitation` as that user (all its rules, audit actor = the new user) |

### Edge Function `send-invitation-email`

`POST /functions/v1/send-invitation-email` with `{"invitation_id": "<uuid>", "token": "<token>"}`
and `x-webhook-secret: <INVITE_WEBHOOK_SECRET>` (or the service-role key as bearer). Deployed with
`--no-verify-jwt`. Answers: `200 {"email_status": "sent"}`, `200 {"email_status": "not_configured",
"error": "<code>"}`, `409 INVITATION_INVALID | INVITATION_EXPIRED` (nothing sent, status untouched),
`502 RESEND_HTTP_<status> | RESEND_TIMEOUT | RESEND_NETWORK` (recorded as `failed`), `401`, `400`.
The email (HTML + text) has the organization, the inviter, the role, the expiry and one button;
every user-provided value is HTML-escaped, the subject has no control characters. Each send uses
the Resend `Idempotency-Key` `invitation-<id>-<send_count>`, so a retried request never sends twice.

### Edge Function `accept-invitation-signup` (sign up with an invitation)

`POST /functions/v1/accept-invitation-signup` with
`{"token": "<token>", "password": "<password>", "full_name": "<name>"}`; no sign-in, deployed with
`--no-verify-jwt`. Onboarding for an invitee without an account:

1. validates input (name 1–120 characters; password ≥ 8 characters, ≤ 72 bytes, as Supabase Auth);
2. `invitation_signup_context` (valid, pending, unexpired token; rate limit). **A link token stops
   here**: an ordinary Supabase Auth sign-up is made, which sends the confirmation email (link back to
   `handover://auth-callback`) and never touches an account that exists already, and the answer is
   `409 EMAIL_CONFIRMATION_REQUIRED` with `account_created: true` and `email`. Nobody joins yet; the
   person accepts after confirming and signing in. An address with a confirmed account →
   `ACCOUNT_EXISTS`, as below. With an **inbox token**:
3. no account for the invited address → creates it with the Auth admin API, **`email_confirm: true`**
   (the token was delivered to that inbox and nowhere else, so it proves ownership; no confirmation
   email). The
   profile comes from the usual `auth.users` trigger. An account that was **never confirmed and
   never signed in** (e.g. its confirmation email never arrived) gets the password and is confirmed
   the same way. Any other account → `409 ACCOUNT_EXISTS` with `email`: the app offers "Sign in"
   with the address filled in and accepts right after sign-in;
4. `accept_invitation_for_user` → `200 {"status": "joined", "email", "organization_id"}`.
   The app then signs in with the email and password.

Errors (`{"error": {"code", "message"}}`): `400 INVITATION_INVALID` (unknown, revoked or used: not
told apart), `410 INVITATION_EXPIRED`, `429 RATE_LIMITED`, `400 VALIDATION_FAILED | WEAK_PASSWORD`,
`409 ACCOUNT_EXISTS`, `409 EMAIL_CONFIRMATION_REQUIRED`, `409 <rule>` with `account_created: true` and `email` when the account was
created but joining failed (e.g. `PLAN_LIMIT_REACHED`; signing in shows the same error on the join
screen), `500 INTERNAL`. Tokens and passwords are never logged.

### The app

- `handover://invite/<token>` and the App Link `https://<handover.inviteLinkHost>/invite/<token>`
  open the join flow; so does a Play install referrer `invite=<token>` on first launch.
- The token is kept in DataStore until used, across sign-in / sign-up and restarts.
- Signed out, emailed link: the invitation with the masked address, name and password (show/hide) →
  "Join <Org>" → signed in and in the organization.
- Signed out, shared link (`email_confirmation_required`): the same form also asks for the address,
  checked against the masked one → "Create account" → ordinary sign-up → "Check your email". The
  invitation waits and is accepted after the confirmation link signs the person in.
- App versions from before 20270101 show the one-step form for a shared link too. They get
  `EMAIL_CONFIRMATION_REQUIRED` with `account_created`, try to sign in and show "Confirm your email
  address first. Open the link we sent you, then sign in."; the invitation waits there as well.
- "I already have an account" → sign-in (the invitation is accepted right after).
- Signed in with the invited address: accepted without a tap ("Joining …"). Another address: the
  existing mismatch message.
- Invite people: "Invitation sent to …" with a **Share link** fallback; each pending invitation
  shows its email status and a **Resend** action (once a minute). An admin is not offered the Admin
  role, nor resending an admin's invitation.

## Asset holdings before M3

`asset_assignments` is created by M3 (handovers). Until it exists, `private.member_holds_assets`
returns `false` and `assets_held` is `0`, so `MEMBER_HOLDS_ASSETS` is never raised. Both helpers
look the table up at run time and become live once M3 is applied, with no change to this API.
