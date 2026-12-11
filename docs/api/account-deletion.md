# Account deletion (`delete-account`)

Google Play requires that users can delete their account **in the app** and **from the web**.
Handover does both with one server path:

- **In the app:** Profile > **Delete account**. The app calls `account_deletion_preflight()` to
  explain what will happen (and what blocks it), the user types `DELETE`, and the app calls the
  `delete-account` Edge Function. On success the app signs out and clears local data (Room,
  DataStore, cached files).
- **On the web:** people without the app email a request (see [web page text](#public-web-page-text)).
  After verifying it, an operator runs the same database function with the service role and
  soft-deletes the auth user (see [Operator procedure](#operator-procedure-for-email-requests)).

Defined in `supabase/migrations/20261219000001_account_deletion.sql` and
`supabase/functions/delete-account/`; tested in
`supabase/tests/database/11_account_deletion.test.sql` and `delete-account/*_test.ts`.

## Flow

```
app ──preflight (user JWT)──▶ public.account_deletion_preflight()      read-only
app ──POST delete-account {confirm:"DELETE"} (user JWT)──▶ Edge Function
      1. verify the JWT with Auth (auth.getUser)                       401 if invalid
      2. require {"confirm": "DELETE"}                                 400 otherwise
      3. preflight again, as the user                                  409 + blockers
      4. public.process_account_deletion(user_id)  (service role)
           → private.delete_account_data: every DB effect in ONE transaction,
             blockers re-checked under row locks                       409 on a race
      5. delete device_tokens rows (skipped while the table does not exist)
      6. remove avatar files: avatars/{user_id}/*
      7. auth.admin.deleteUser(user_id, shouldSoftDelete = true)
      ← 200 {"deleted": true}
```

The auth user is soft-deleted **last**. While it exists the person can still sign in, and steps 4–6
are idempotent, so if step 5, 6 or 7 fails the function answers `500 DELETION_INCOMPLETE` and the
app simply retries; the retry finds the database already done (`already_deleted: true`) and
completes. After step 7 the old access token is rejected by Auth (step 1 answers 401).

### Request

```
POST /functions/v1/delete-account
Authorization: Bearer <user access token>
Content-Type: application/json

{"confirm": "DELETE"}
```

### Responses

| Status | Body | Meaning |
|---|---|---|
| 200 | `{"deleted": true}` | Done. Sign out and clear local data. |
| 400 | `{"error": {"code": "CONFIRMATION_REQUIRED" \| "INVALID_JSON", ...}}` | Body missing or not `{"confirm":"DELETE"}`. |
| 401 | `{"error": {"code": "UNAUTHORIZED", ...}}` | No or invalid token (also after a completed deletion). |
| 405 | `{"error": {"code": "METHOD_NOT_ALLOWED", ...}}` | Not POST. |
| 409 | `{"error": {"code": "MEMBER_HOLDS_ASSETS" \| "OWNER_MUST_TRANSFER", "message": "..."}, "blockers": [...]}` | Refused; nothing changed. `blockers` as in the preflight (empty if the database found the blocker in a race; then `message` explains). |
| 500 | `{"error": {"code": "INTERNAL", ...}}` | Failed before anything changed. Retry. |
| 500 | `{"error": {"code": "DELETION_INCOMPLETE", ...}}` | Database part done; files or auth step failed. Retry (the user is still signed in). |

## Preflight

`public.account_deletion_preflight() → jsonb` — signed-in users only (`anon` cannot execute it).
Read-only; reports on the caller only.

```json
{
  "can_delete": false,
  "already_deleted": false,
  "blockers": [
    {"code": "MEMBER_HOLDS_ASSETS", "organization_id": "…", "organization_name": "Acme",
     "detail": "You still hold 2 assets in Acme. Return or transfer them first."},
    {"code": "OWNER_MUST_TRANSFER", "organization_id": "…", "organization_name": "Beta",
     "detail": "You are the owner of Beta, which has 3 other active members. Transfer ownership first."}
  ],
  "organizations_to_archive": [{"organization_id": "…", "organization_name": "My Solo Org"}],
  "pending_handovers": {"to_cancel": 1, "to_reject": 2}
}
```

Blockers are ordered: all `MEMBER_HOLDS_ASSETS` first, then `OWNER_MUST_TRANSFER`, each by
organization name. `detail` is a ready-to-show sentence. Suggested screen copy:

| Code | What the app shows |
|---|---|
| `MEMBER_HOLDS_ASSETS` | "You still have items assigned to you in {organization}. Return them (a return is recorded like any handover) before deleting your account." + button to the holdings list. |
| `OWNER_MUST_TRANSFER` | "You own {organization}, which has other active members. Make someone else the owner first." + button to Team > Transfer ownership. |
| `organizations_to_archive` (not a blocker) | "{organization} has no other members. It will be archived." |
| `pending_handovers` (not a blocker) | "{to_cancel} handover(s) you started will be cancelled and {to_reject} waiting for you will be rejected." |

Only **active** members count for `OWNER_MUST_TRANSFER` (same rule as `leave_organization`):
an owner whose other members are all suspended or removed can delete, and the organization is
archived.

## Database function

`private.delete_account_data(p_user_id uuid) → jsonb` — service role only (`anon` and
`authenticated` cannot execute it). PostgREST exposes only `public`, so the Edge Function calls the
wrapper `public.process_account_deletion(p_user_id)`, which is also service-role only.

One transaction. Locks, in the M3 order: the profile row (serializes two deletions of one account),
the person's pending handovers, then their organizations (as `leave_organization` does). Then it
re-runs the preflight checks and raises `MEMBER_HOLDS_ASSETS` or `OWNER_MUST_TRANSFER` (SQLSTATE
`P0001`, `details` = the sentences) if anything blocks.

Returns:

```json
{"deleted": true, "user_id": "…", "already_deleted": false,
 "avatar_path": "<old profiles.avatar_path or null>",
 "memberships_removed": 2, "organizations_archived": ["…"], "invitations_revoked": 1,
 "handovers_cancelled": ["…"], "handovers_rejected": ["…"], "notifications_deleted": 3}
```

**Idempotent:** a second call finds nothing to change and returns `already_deleted: true`, empty
lists and zero counts, and writes no audit rows. Other errors: `VALIDATION_FAILED` (null id),
`ACCOUNT_NOT_FOUND` (no profile).

## What is deleted

| Data | Effect |
|---|---|
| Supabase Auth user | **Soft-deleted** by the Admin API (`deleteUser(id, true)`): email and phone replaced by obfuscated values, password and identities removed, sessions revoked, `deleted_at` set. The person cannot sign in. The row stays so foreign keys from the append-only ledger (`handover_acknowledgements.user_id`) remain valid. The same email address can register a new, unrelated account later. |
| Profile (`profiles`) | Anonymised: `full_name` = `Deleted user`, `email` = `deleted+<user id>@invalid` (non-routable placeholder; the column is NOT NULL), `phone` and `avatar_path` null, `deleted_at` set. The row is kept so records still resolve to "Deleted user". |
| Avatar image | All objects under `avatars/{user_id}/` are removed. (The stored `avatar_path` is only honoured inside that folder: it is user-editable and must never let one user delete another's file.) No-op while the `avatars` bucket does not exist. |
| Memberships | Every membership becomes `removed` (role, department, job title and employee code are kept: they are the organization's record of the person's position). |
| Organizations owned alone | Archived (`archived_at`); their pending invitations revoked. |
| Pending handovers they started | `cancelled`, `cancel_reason` = "Cancelled automatically: the sender deleted their account.", history event `handover_cancelled` with `details.system = true`, `details.reason = "account_deleted"`; the receiver is notified. |
| Pending handovers addressed to them | `rejected` by the system — see below; the sender is notified ("…rejected automatically because the receiver's account was deleted. It stays with you."). |
| Their notification inbox | Deleted (nobody can read it any more). |
| Push device tokens | Rows in `device_tokens` for the user are deleted by the Edge Function. Skipped while the table does not exist (push is on another branch; that branch must grant `delete` on `device_tokens` to `service_role`, or delete the rows in `private.delete_account_data`). |

### Automatic rejection: how it is recorded

A rejection is normally the receiver's signed decision: `respond_to_handover` always inserts a
receiver row in `handover_acknowledgements` (append-only, carrying their `user_id`). Writing such a
row for a deleted person would be a **fake acknowledgement**, so the system rejection writes none:

- `handovers.status = 'rejected'`; `completed_at`, `cancelled_at`, `cancel_reason`, `receipt_number`
  stay null. (M3 constraints: `cancelled_at` is only allowed with status `cancelled`, and
  `receipt_number` only with `completed`. `cancel_reason` is left empty because it describes a
  cancellation; the reason lives in history and audit.)
- **No receiver acknowledgement.** Rule for clients and reports: *a rejected handover without a
  receiver acknowledgement was rejected by the system because the receiver's account was deleted.*
- `asset_history`: event `handover_rejected`, `actor_member_id` null, `details` =
  `{"reason": "account_deleted", "system": true, …}`.
- `audit_logs`: `rpc:delete_account` on the handover with `{"outcome": "rejected", "reason": "account_deleted"}`.
- The asset never changed hands. If the receipt webhook generates a "Handover Rejected" document,
  its banner says the handover "was rejected automatically because the receiver's account was
  deleted" (receipt generator: no receiver acknowledgement ⇒ automatic wording).

Rejection (rather than `expired` or `cancelled`) is what the approved design and the privacy policy
promise, and it is a final status that the M3 guard already treats as immutable.

## What is kept

Completed (and earlier rejected, cancelled, expired) handovers, accessories, acknowledgements,
condition notes, photos, drawn signatures, discrepancies, asset history, assignments and receipts
are the **organization's business records**. They are append-only and are not changed: they keep
referencing the person's membership and user id, which now resolve to **"Deleted user"** (team
lists, `team_overview`, `member_name`, receipts generated from now on). Receipts already generated
are fixed, SHA-256-fingerprinted documents and keep the name printed when they were issued.
Notifications sent earlier to *other* people (for example "Dana confirmed receiving …") are part of
their inboxes and are kept.

### After deletion

- `profiles.deleted_at` is readable by colleagues (same RLS as the profile), so clients can show a
  "deleted" state instead of the placeholder email.
- A deleted account can never be an active or suspended member again (trigger
  `organization_members_forbid_deleted`, error `ACCOUNT_DELETED`): this covers
  `accept_invitation`, `create_organization` and `set_member_status` reactivation, including calls
  made with an access token issued before deletion. The profile cannot be edited either.
- `create_invitation` rejects the placeholder email (`@invalid` is not a valid address), and
  Supabase Auth's obfuscated email never reaches the profile (the email-sync trigger skips deleted
  profiles).

## Audit trail and retention

`audit_logs` is append-only for every role, including the table owner and the service role, and it
stays that way: deletion does **not** rewrite or delete audit rows.

- **Going forward** (from this migration): `private.audit_redact`, used by the row-change trigger
  and now also by `private.audit_action` (RPC entries), never stores a top-level `email` value; it
  stores `email_sha256` = SHA-256 of the trimmed, lower-cased address instead. This covers invitation
  rows and the `create_invitation` / `revoke_invitation` entries. Secrets (`purchase_token`,
  `token_hash`) are still dropped. Profiles are not audited, so names, emails and phone numbers of
  users never enter the audit trail; deletion entries (`rpc:delete_account`) contain ids, counts and
  outcomes only, with the deleted user's id as `actor_user_id`.
- **Existing rows** written before this migration are kept as they are. They may contain invitee
  email addresses (invitation rows and `rpc:create_invitation` / `rpc:revoke_invitation` details)
  and membership job titles / employee codes. They are kept on the basis of the organization's
  legitimate interest in a complete, tamper-evident record, for the same retention period as the
  organization's other records.
- External recipients' details inside `handovers.external_recipient` (Phase 2) are organization
  records about non-users and are not affected by account deletion.

Statement for the privacy policy (draft, for review):

> When you delete your account, your profile is anonymised and your name, email address, phone
> number and profile picture are removed. The organization's records of handovers you took part in
> are kept and show you as "Deleted user". Our audit log, which records who changed what and when so
> that records stay trustworthy, is append-only and is not rewritten: entries made before
> [DATE OF THIS RELEASE] may still contain an email address to which an invitation was sent; since
> then the audit log stores only a one-way fingerprint (hash) of invitation email addresses. Audit
> entries are kept for as long as the organization's other records.

## Deploy

```bash
supabase db push                          # applies 20261219000001_account_deletion.sql
supabase functions deploy delete-account  # JWT verification stays ON (default)
```

The function uses the platform-provided `SUPABASE_URL`, `SUPABASE_ANON_KEY` and
`SUPABASE_SERVICE_ROLE_KEY`; no extra secrets. Avatars are expected at `avatars/{user_id}/{file}`;
create that bucket (when avatar upload ships) with that layout.

## Operator procedure for email requests

1. Confirm the request comes from the address registered on the account (reply to the request
   from our side and wait for a reply from that address). Look up the user id in Auth.
2. Run the preflight for that user from the SQL editor:
   `select private.account_deletion_report('<user id>');` If blocked, tell the person what to do
   (return items / transfer ownership) or contact the organization.
3. `select private.delete_account_data('<user id>');`
4. Remove `avatars/<user id>/*` in Storage, then in the dashboard Authentication > Users, delete
   the user **with soft delete** (or `auth.admin.deleteUser(id, true)`). Do not hard-delete: the
   ledger references the auth user.
5. Reply to confirm, within the response time stated on the web page.

## Public web page text

> **Delete your Handover account**
>
> You can delete your account in the Handover app: **Profile > Delete account**, then type
> `DELETE` to confirm.
>
> If you no longer have the app, email **[CONTACT EMAIL]** from the email address registered on
> your account, with the subject "Delete my account". We will ask you to confirm the request from
> that address, and we will complete it within [RESPONSE TIME, e.g. 30 days].
>
> **Before deletion:** you must return any items assigned to you, and if you are the only owner of
> an organization that has other members, you must make someone else the owner. If you are the only
> member of an organization, it is archived.
>
> **What is deleted:** you can no longer sign in; your name is replaced with "Deleted user" and your
> email address, phone number and profile picture are removed; your memberships end; pending
> handovers you started are cancelled and pending handovers addressed to you are rejected
> automatically; push notification tokens for your devices are deleted.
>
> **What is kept:** completed handover records you took part in — including confirmations, condition
> notes, photos, signatures and receipts — stay with the organization as its business records and
> show you as "Deleted user". Receipts already issued keep the name printed on them. The
> organization's audit log is not rewritten (see our privacy policy). If you want your data removed
> from an organization's records, contact that organization.

## Development

```bash
cd supabase/functions
deno task check && deno task lint && deno fmt --check && deno task test
```
