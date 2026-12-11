# Architecture overview

A short orientation to how Handover is built. The authoritative, detailed design (full schema, RPC
contracts, navigation graph, roadmap) is [HANDOVER_PROPOSAL.md](HANDOVER_PROPOSAL.md); section
references below point into it.

> Status: only milestone M0 (foundations) is implemented. Parts marked *(planned)* are designed
> but not built yet.

## Principles

1. **The server is the only authority on transfer state.** The phone drafts, captures and queues.
   Only Postgres functions complete a handover, change an asset's holder, or write history.
2. **Room is the single source of truth for the UI.** Screens read only from Room; the network
   fills Room (pull) and drains a local outbox (push).
3. **Every write carries a client-generated `client_id`.** Server functions are idempotent on it.
4. **Completed records are append-only**, enforced by database triggers.
5. **Receipts are generated on the server** and stored with their SHA-256 hash *(planned, M5)*.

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
| PostgREST | Reads and rule-free CRUD (departments, locations, profile), always under RLS |
| RPC (SQL functions) | Every state transition; transactional, `SECURITY DEFINER`, `search_path` pinned *(planned, M1 onwards)* |
| Storage | Photos, signatures, receipts in private, organization-scoped buckets *(planned)* |
| Edge Functions | Work that needs secrets or external services: receipt PDFs, invitation email, push *(planned)* |

Details: proposal sections 1.1 and 4.

## Android

Multi-module Gradle project; convention plugins in `android/build-logic` keep module build files
short.

| Layer | Where | Status |
|---|---|---|
| UI (Compose, one `Screen` + `ViewModel` per route) | `feature:*` | Planned; `app` has the navigation shell |
| Domain (use cases only where rules span repositories) | `core:domain` | Planned |
| Data (repositories, sync workers) | `core:data` | Planned |
| Local (Room, outbox, sync cursors) | `core:database` | Outbox and sync cursors exist |
| Remote (Supabase client, error mapping) | `core:network` | Client and error mapping exist |
| Shared types | `core:model`, `core:common` | Exist |
| Design system | `core:designsystem` | Exists |

Feature modules depend on repositories, never on Room or the network directly. Server errors are
raised as machine-readable codes and mapped to `AppError` / `RuleCode` in `core:common`.

Details: proposal sections 1.2, 1.3 and 2.

## Offline and sync

- **Reads:** a pull worker fetches rows changed since a per-table cursor stored in Room.
  Realtime may shorten latency but correctness never depends on it.
- **Writes:** commands write an optimistic local row plus an outbox entry. The outbox worker
  uploads files to deterministic paths, calls the RPC with `client_id`, then replaces the local
  row with the server row. The server wins on conflict; failures are surfaced, never dropped.
- **Honesty in the UI:** a queued handover is shown as "saved on this device, not yet recorded"
  until the server confirms it.

M0 provides the Room outbox and sync-cursor tables. The workers arrive with the features that need
them. Details: proposal section 1.7.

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
completes the handover, with the discrepancies recorded. *(Planned, M3 and M4.)* Details: proposal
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
- **QR codes** *(planned)* carry only a random, rotatable token, resolvable only by members of the
  owning organization.
- **Tests:** pgTAP tests in `supabase/tests/database` cover the schema, cross-tenant isolation and
  the audit trail. Every new table needs a cross-tenant test.

Implemented in M0: enums, tenancy tables, RLS, audit trail (see `supabase/migrations`). Details:
proposal sections 1.8 and 3.
