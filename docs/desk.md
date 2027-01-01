# Handover Desk, guest signing, the owner console and the website

The phone app stays the tool for the moment an item changes hands. Handover Desk (`web/`) is where the office runs
everything around it: people and companies, requests and loans, joiners and leavers, repairs. `site/` is the public
website. Handover HQ (`web/`, `/hq`) is the product owner's console.

## Rules

1. **The ledger stays the authority on staff custody.** A loan to a member reaches `out` and `back` only when the matching
   handover completes in the app (a trigger links them). The Desk cannot fake a handover.
2. **Outside borrowers sign without an account.** A manager creates a signing link; the guest checks the item and signs.
   Until they sign, the item stays in stock. While a guest has it the asset is `assigned` without an assignment row and the
   loan (`out`, `contact_id`) is the record of custody. Phones show it as assigned.
3. **A manager can end custody without the holder** (`take_back_asset`), with a reason and a note. The record says plainly
   that the holder did not sign. Append-only.
4. Clients read tables under RLS and write only through RPCs. Managers and above use the Desk. A member may ask for an item
   and see their own loans.
5. Signing links: only the SHA-256 of the token is stored; 14 days; one use; rate-limited; reveal only `GuestView`.
6. HQ sees counts, never customer content. Access is a row in `platform_admins`, added by hand in SQL.
7. Reminders and links are sent from the user's own mail program (`mailto:`) and noted in the timeline as
   "Reminder prepared". The Desk never claims that an email was sent or read.

## Database (supabase/migrations/20270102*.sql)

Tables (all with `organization_id`, RLS, audit trigger; snake_case of `web/src/desk/types.ts`): `companies`, `contacts`,
`contact_entries` (Entry), `loans`, `loan_signatures` (GuestSignature), `loan_links`, `journeys`, `journey_items`,
`custody_overrides` (TakeBack), `asset_cases` (Case); `assets.warranty_until`. Without organization: `early_access_requests`,
`platform_admins`.

RPCs (jsonb in `p`, snake_case keys; errors as P0001 codes like the existing ones):

| DeskApi | RPC |
|---|---|
| load | `desk_data(p_organization_id)` → DeskData with snake_case keys |
| saveCompany / saveContact / addEntry | `save_company(p)` / `save_contact(p)` / `add_contact_entry(p)` → id |
| askForLoan / moveLoan / extendLoan | `ask_for_loan(p)` → id / `move_loan(p_loan_id, p_to, p)` / `extend_loan(p_loan_id, p_due_on)` |
| createGuestLink | `create_loan_link(p_loan_id, p_kind)` → `{token, expires_at}` |
| guest view / sign (anon) | `loan_link_view(p_token)` / `sign_loan_link(p_token, p)` |
| saveJourney / saveKitItem / removeKitItem / finishJourney | `save_journey(p)` / `save_journey_item(p)` / `remove_journey_item(p_id)` / `finish_journey(p_id)` |
| takeBack | `take_back_asset(p_asset_id, p)` |
| openCase / decideCase / closeCase | `open_case(p)` / `decide_case(p_case_id, p)` / `close_case(p_case_id, p_condition)` |
| early access (anon) | `request_early_access(p)` (rate-limited, honeypot, same answer whether or not the email is known) |
| HQ | `is_platform_admin()` / `hq_data()` / `set_early_access_status(p_id, p_status)` |

New codes: `LOAN_CONFLICT`, `LOAN_STATE`, `LOAN_NEEDS_HANDOVER` (staff loans move to out/back in the app), `LINK_INVALID`,
`LINK_EXPIRED`, `LINK_USED`, `RATE_LIMITED`.

Loan moves: asked → approved | declined | cancelled; approved → ready | asked | cancelled; ready → out | approved | cancelled;
out → back. Overlapping approved/ready/out loans of one asset conflict; an overdue loan blocks until it is back.

## Demo

`VITE_DEMO=1` builds the Desk with `demoApi.ts`: the sample company of the design, in memory, no sign-in, no network,
a visible "Sample data" label. Pages and tests use the same interface, so they cannot tell the difference.
