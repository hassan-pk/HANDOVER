# Handover Desk API

The database side of [docs/desk.md](../desk.md), in `supabase/migrations/20270102*.sql`. Clients read tables under RLS
and write only through the functions below. Tests: `supabase/tests/database/17_*` to `20_*`. A real answer of
`desk_data` is in `supabase/tests/fixtures/desk_contract.json`.

## Conventions

- Payload keys are the snake_case of `web/src/desk/types.ts`. Dates are `YYYY-MM-DD` in the organization's time zone, times
  are ISO timestamps with an offset.
- In `save_*` an absent key stays as it is; a present `null` (or blank text) clears the field. An `id` edits, none adds.
- Rule violations are `P0001` with a code in `message` and a sentence for people in `details`.
- Something of another organization answers exactly like something that does not exist.
- Managers means owner, admin and manager. Everything is for managers unless a row says otherwise.

## Reading

`desk_data(p_organization_id)` answers `DeskData`. Everything open is always complete; what grows for ever is cut off:

| Key | Limit |
|---|---|
| `loans` | all asked, approved, ready and out; the 1,000 others that changed last |
| `entries` | the 1,000 latest, and every agreement with `valid_until` from today on |
| `journeys` | all open; the 200 finished last |
| `cases` | all open and decided; the 300 closed last |
| `take_backs` | the 500 latest |
| `signatures` | those of the loans above. `signature` (the image) only in the 30 latest, `null` in older ones: read `loan_signatures?loan_id=eq.…&select=signature` for one |
| `items` | every asset that is not archived. An archived one appears only if a record above names it, with status `retired` |
| `staff`, `former_staff` | active members; everyone else, so that records can name them |

With 5,000 items and 50,000 loans it takes about 0.15 s on a laptop-sized database.

A **member** gets the same shape with only what is theirs: `staff` is themselves, `loans` are their own, `items` have no
holder except themselves and no `qr_token` key, every other list is empty.

Tables with `SELECT` for managers: `companies`, `contacts`, `contact_entries`, `loans`, `loan_links` (without
`token_hash`), `loan_signatures`, `journeys`, `journey_items`, `custody_overrides`, `asset_cases`. Members read only
`loans` in which they are the borrower. `assets.warranty_until` is read and written like any other column of `assets`.

## Writing

| Function | `p` | Notes |
|---|---|---|
| `save_company(p)` → id | `organization_id, id?, name, kind, about, since, archived_at` | any `archived_at` archives now, `null` restores |
| `save_contact(p)` → id | `organization_id, id?, name, company_id, title, email, phone` | |
| `erase_contact(p_contact_id)` | | see "Data protection" |
| `add_contact_entry(p)` → id | `organization_id, kind, title, body, valid_until`, and one of `company_id, contact_id, member_id` | |
| `ask_for_loan(p)` → id | `organization_id, asset_id`, `member_id` or `contact_id`, `starts_on, due_on, purpose, book` | members only for themselves, without `book`, at most 20 open requests |
| `move_loan(p_loan_id, p_to, p)` | `note, asset_id, condition` | see below. A member may cancel their own loan while it is `asked`, without any `p` |
| `extend_loan(p_loan_id, p_due_on)` | | also shortens |
| `create_loan_link(p_loan_id, p_kind)` → `{token, expires_at}` | | contact loans only |
| `take_back_asset(p_asset_id, p)` → id | `reason, note, condition` | see below |
| `save_journey(p)` → id | `organization_id, id?, kind, person_name, on_date, member_id, place, meeting_at` | `done_at` is ignored |
| `save_journey_item(p)` → id | `journey_id, id?, label, asset_id` | joiners only, until finished |
| `remove_journey_item(p_id)`, `finish_journey(p_id)` | | a leaver who still holds items: `MEMBER_HOLDS_ASSETS` |
| `open_case(p)` → id | `organization_id, asset_id, title, story, discrepancy_id, condition_after` | one case per discrepancy |
| `decide_case(p_case_id, p)` | `decision, note, cost_cents, currency, supplier_id, due_on` | keys left out stay; `currency` is three capital letters, `EUR` until set |
| `close_case(p_case_id, p_condition)` | | resolves the discrepancy behind it |

### Loans

- Both days count. Approved, ready and out loans of one item must not overlap; a late loan (out, past its day) has no end
  until it is back or extended. A request reserves nothing and may ask for days that are taken; booking or approving it is then `LOAN_CONFLICT`.
  The check runs under the item's row lock; an exclusion constraint backs it up.
- `move_loan` with `asset_id` offers another item (asked, approved, ready; also without changing the status). Moving to
  the same status is allowed with a new `note` or item, otherwise `LOAN_STATE`.
- `ready` needs the item in stock, else `ASSET_NOT_AVAILABLE`.
- **Staff loans** reach `out` and `back` only through the app (`LOAN_NEEDS_HANDOVER`). A completed issue or transfer starts
  the receiver's loan that is `ready`, or else the approved one that includes today or starts within two days. A completed
  return or transfer ends the loan of the person who gave the item away.
- **Contact loans** go `out` only with the guest's signature (`LOAN_STATE` from `move_loan`). They come `back` with a
  signature, or with `move_loan(…, 'back', {condition})` when a manager checks the item in alone.
- A member who is removed or deletes their account loses open requests and bookings (`cancelled`).

### Custody outside the organization

The asset is `assigned` with no row in `asset_assignments`; the loan is the record. Reports and the dashboard count it
as assigned and name no holder; `submit_handover` refuses it, as does changing its status by hand. History gets
`status_changed` and `lent_out` / `brought_back` with `{loan_id, signed, condition}` and no name, because every member
reads it. To record that a guest lost an item, check in the loan and then set the item to lost.

### take_back_asset

Ends the assignment (`asset_assignments.end_override_id`; `end_handover_id` stays `null`), cancels a pending handover of
the item with a reason both people can read, ends a staff loan, and puts the item in stock. Reason `lost` makes it
`lost`; condition `damaged` or `unusable` makes it `maintenance`. The same happens to a damaged item a guest brings
back. `note` is required.

The record in `custody_overrides` can never be changed. History gets `taken_back` (older apps show "Taken back"), visible
to managers and to the two people of the handover that gave the item out; the note is only in the record. The former
holder gets a notification, type `custody_ended`. Managers cannot take back an item they hold themselves while
another manager could.

### Cases

Opening with `condition_after` updates the item; damaged or unusable takes it out of stock. Deciding `repair` does too. Closing
records the condition and returns an item in `maintenance` to stock, unless it is unusable or has another open case.
`replace` does not retire the old item.

## Without signing in

`loan_link_view(p_token)` → `GuestView`; `sign_loan_link(p_token, {name, signature, condition, note})` → `{signed_at}`;
`request_early_access({name, email, company, hands_over: [], team_size, website})` → `{ok: true}`.

- These functions *return* their errors with HTTP status 400 and the body of a raised error, because a raise would undo the
  attempt counter. supabase-js shows the same `error.message` as for every other function.
- Unknown, malformed, replaced and withdrawn tokens all answer `LINK_INVALID`. A signed link keeps showing what was
  signed until it expires; signing again is `LINK_USED`.
- Per link: 60 views and 20 attempts to sign in 10 minutes. Per address: five times that. Early access: 10 an hour per
  address, 300 an hour in all. Then `RATE_LIMITED`. Addresses are kept as keyed hashes for about an hour or a day.
- `signature` is a PNG data URL of at most 81,942 characters (60 kB of PNG) or `null`; an organization that requires
  signatures answers `SIGNATURE_REQUIRED`. Name 120 and note 1,000 characters.
- `website` is the honeypot. The early access answer is the same for a new and a known address; asking again corrects
  the answers while the request is `new`.
- Requests are deleted 12 months after they were made, unless their status is `joined`
  (`private.delete_old_early_access_requests()`, daily with pg_cron).

## Owner console

`is_platform_admin()`, `hq_data()` → `HqData`, `set_early_access_status(p_id, p_status)`. The count of the last 30 days has the
key `handovers30d`. `plan` is the tier that applies now, so an account on hold shows `free` with `payment_problem`.
Access: `insert into public.platform_admins (user_id) values ('…')` in the SQL editor.

## Data protection

`erase_contact(p_contact_id)` forgets someone outside the organization who asks for it:

- refused with `CONTACT_HOLDS_ITEMS` while a loan of theirs is `out`;
- their asked, approved and ready loans become `cancelled` and open signing links stop working;
- the name becomes "Former contact", also on signatures; title, email, phone, signature images, the guest's own notes and
  all entries about them are deleted;
- the contact gets `archived_at` in the table and stays in `desk_data`, so that old loans still have a name. It can no longer borrow, be
  edited or get entries. Erasing twice changes nothing;
- loans, dates and conditions stay as business records. Free text elsewhere (entries of their
  company, the purpose or note of a loan) is not searched: look through it when someone asks to be erased.

The audit log is never rewritten, so it never receives these values: entries about contacts, their entries and signatures
leave them out and list the names of the fields in `personal_fields_changed`.
