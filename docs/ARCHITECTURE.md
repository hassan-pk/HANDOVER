# Architecture overview

A short orientation to how Handover is built. The authoritative, detailed design (full schema, RPC
contracts, navigation graph, roadmap) is [HANDOVER_PROPOSAL.md](HANDOVER_PROPOSAL.md); section
references below point into it.

> Status: milestones M0 to M5 and Phases 2 and 3 are built; M6 (hardening) is in progress. Not there yet:
> the Android app does not receive push notifications, although the server side exists. Handover Desk, the
> office side of the product, is being built on top ([desk.md](desk.md)).

## Principles

1. **The server is the only authority on transfer state.** The phone drafts, captures and queues.
   Only Postgres functions complete a handover, change an asset's holder, or write history.
2. **Room is the single source of truth for the UI.** Screens read only from Room; the network
   fills Room (pull) and drains a local outbox (push).
3. **Every write carries a client-generated `client_id`.** Server functions are idempotent on it.
4. **Completed records are append-only**, enforced by database triggers.
5. **Receipts are generated on the server** and stored with their SHA-256 hash.

See proposal section 0 for the reasoning.

## System overview

```mermaid
flowchart TB
    subgraph App["Android app"]
        UI["Compose UI"] --> VM["ViewModel"]
        VM --> Repo["Repositories"]
        Repo --> Room[("Room")]
        Repo --> Outbox[("Outbox")]
        Sync["SyncEngine<br/>PullSyncWorker / OutboxWorker"] --> Room
        Outbox --> Sync
    end
    subgraph Backend["Supabase"]
        Auth["Auth"]
        REST["PostgREST (reads, simple CRUD)"]
        RPC["RPC (state changes)"]
        Storage["Storage (private buckets)"]
        Edge["Edge Functions"]
        DB[("PostgreSQL + RLS")]
        REST --> DB
        RPC --> DB
        Edge --> DB
    end
    Sync --> REST
    Sync --> RPC
    Sync --> Storage
    Repo -.-> Auth
    Repo -.-> Edge
```

| Surface | Used for |
|---|---|
| PostgREST | Reads and rule-free CRUD (departments, locations, assets, organization settings, profile), always under RLS |
| RPC (SQL functions) | Every state transition; transactional, `SECURITY DEFINER`, `search_path` pinned |
| Storage | Photos, signatures, receipts in private, organization-scoped buckets |
| Edge Functions | Work that needs secrets or external services: receipt PDFs, invitation email and sign-up, account deletion, push, Google Play billing |

Details: proposal sections 1.1 and 4.

## Android

Multi-module Gradle project; convention plugins in `android/build-logic` keep module build files
short.

| Layer | Where |
|---|---|
| UI (Compose, one `Screen` + `ViewModel` per route) | `feature:*`; `app` has the navigation and root state |
| Data (repositories, sync workers) | `core:data` |
| Local (Room, outbox, sync cursors) | `core:database` |
| Remote (Supabase client, error mapping) | `core:network` |
| Shared types and rules | `core:model`, `core:common` |
| Design system, shared UI, camera | `core:designsystem`, `core:ui`, `core:camera` |

Feature modules depend on repositories, never on Room or the network directly. Server errors are
raised as machine-readable codes and mapped to `AppError` / `RuleCode` in `core:common`.

Details: proposal sections 1.2, 1.3 and 2.

## Offline and sync

- **Reads:** a pull worker fetches rows changed since a per-table cursor stored in Room.
  Realtime may shorten latency but correctness never depends on it.
- **Writes:** commands write an optimistic local row plus an outbox entry. The outbox worker
  uploads files to deterministic paths, calls the RPC with `client_id`, then replaces the local
  row with the server row. The server wins on conflict; failures are surfaced, never dropped.
- **Honesty in the UI:** a queued handover is shown as "Not sent yet"
  until the server confirms it.

Details: proposal section 1.7 and [android/assets-and-sync.md](android/assets-and-sync.md).

## Handover lifecycle

```mermaid
stateDiagram-v2
    [*] --> Draft: created on device
    Draft --> Pending: submit_handover
    Pending --> Completed: receiver accepts
    Pending --> Rejected: receiver rejects
    Pending --> Cancelled: initiator cancels
    Pending --> Expired: expiry passes
    Completed --> [*]
```

`Draft` exists only on the device. While a handover is `Pending`, the asset's holder does not
change, and only one pending handover per asset is allowed. Accepting with discrepancies still
completes the handover, with the discrepancies recorded. Details: proposal
sections 1.4 and 1.5.

## Database and security

- **Tenant isolation:** every business table carries `organization_id` and has row-level security.
  Policies use `SECURITY DEFINER` helpers in the `private` schema (for example
  `private.member_org_ids()` and `private.org_ids_with_role(...)`) over `organization_members`.
- **Ledger writes only through RPC:** direct `insert`/`update`/`delete` on ledger tables is not
  granted to clients.
- **Append-only:** a `private.forbid_mutation()` trigger blocks changes to append-only tables such
  as `audit_logs`.
- **Audit:** a generic trigger records actor, action and before/after JSON for business tables,
  redacting sensitive columns.
- **QR codes** carry only a random, rotatable token, resolvable only by members of the
  owning organization.
- **Invitations** have two tokens. The one in the email proves the inbox and gives a new person a confirmed
  account in one step; the one the inviter can share only identifies the invitation, and the person
  confirms the address themselves ([api/team.md](api/team.md)).
- **Lock order** of functions that change custody or membership: asset, handover, organization, member,
  invitation. Permissions that a concurrent change could take away are read again under the lock.
- **Tests:** pgTAP tests in `supabase/tests/database` cover the schema, cross-tenant isolation and
  the audit trail. Every new table needs a cross-tenant test.

### Tables

| Area | Tables | Migrations |
|---|---|---|
| Tenancy and team | `profiles`, `organizations`, `organization_members`, `organization_invitations`, `departments`, `locations` | 20261211 to 20261215, 20261223, 20270101 |
| Assets and the ledger | `assets`, `asset_photos`, `asset_history`, `handovers` and their acknowledgements, accessories, photos and discrepancies, `asset_assignments` | 20261213, 20261214 |
| Around them | `notifications`, `device_tokens`, `subscriptions`, billing events, `audit_logs` | 20261211, 20261214, 20261220, 20261222 |
| Handover Desk | `companies`, `contacts`, `contact_entries`, `loans`, `loan_links`, `loan_signatures`, `journeys`, `journey_items`, `custody_overrides`, `asset_cases` | 20270102 |
| Without an organization | `early_access_requests`, `platform_admins` (Handover HQ) | 20270102 |

The Desk tables follow the same rules: managers read them under RLS and write only through RPCs. The ledger
stays the authority on who holds what. A loan to a member moves when the handover completes in the app; a
person from outside signs through a single-use link, and `custody_overrides` records, append-only, that a
manager ended custody without the holder's signature. See [desk.md](desk.md) and
[api/desk.md](api/desk.md).

Details: proposal sections 1.8 and 3.
