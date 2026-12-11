# Handover — Technical Proposal

> *Nothing changes hands without a record.*

Status: **Draft for approval**. Nothing here has been implemented yet.

---

## 0. How I read the requirements

The product is about one thing: a **tamper-evident, two-party record of a physical transfer**. Everything else (assets, teams, reports) supports that record. The design below follows from five decisions:

1. **The server is the only authority on transfer state.** The phone can draft, capture and queue. Only Postgres functions can move a handover to `completed`, change who holds an asset, or write history. Clients never write to `handovers`, `asset_assignments`, `asset_history` or `audit_logs` directly.
2. **Room is the single source of truth for the UI.** Screens read only from Room. The network fills Room (pull) and drains a local outbox (push). This gives offline viewing, drafts and inspections from day one, even though full offline submission is a Phase 2 feature.
3. **Every write carries a client-generated UUID (`client_id`).** Server functions are idempotent on it, so retries after a lost connection cannot create duplicate handovers.
4. **Completed records are append-only.** Database triggers, not just app code, block `UPDATE`/`DELETE` on finalized handovers, acknowledgements, photos, history and audit rows. Corrections are new records, such as a discrepancy resolution or a return.
5. **Receipts are generated on the server.** The PDF is rendered by an Edge Function after finalization and stored with its SHA-256 hash, so sender, receiver and an external recipient all get the same verifiable document.

---

## 1. Technical Architecture

### 1.1 System overview

```
┌──────────────────────── Android app ────────────────────────┐
│  Compose UI ──► ViewModel (StateFlow<UiState>)              │
│                    │                                        │
│                    ▼                                        │
│              Repositories ◄────── SyncEngine (WorkManager)  │
│               │        │              │        │            │
│          Room (SoT)  Outbox      Pull sync  Push outbox     │
└───────────────────────────────────────┬────────┬────────────┘
                                        │ HTTPS  │
┌───────────────────────── Supabase ────▼────────▼────────────┐
│  Auth (email, Google ID token)                              │
│  PostgREST  ── reads + simple CRUD, all under RLS           │
│  RPC (SQL functions, SECURITY DEFINER) ── every state change│
│  Storage    ── photos, signatures, receipts (path-based RLS)│
│  Edge Functions ── receipt PDF, invites, push, billing,     │
│                    external acknowledgement links           │
│  Database webhooks / pg_net ── trigger Edge Functions       │
└─────────────────────────────────────────────────────────────┘
            │                               │
        FCM (push)                 Google Play Developer API
```

### 1.2 Android layers

| Layer | Responsibility | Key types |
|---|---|---|
| **UI** | Stateless composables, one `Screen` + `ViewModel` per route. Unidirectional data flow: `UiState` down, `UiEvent` up. | `AssetDetailScreen`, `AssetDetailViewModel`, `AssetDetailUiState` |
| **Domain** (thin) | Use cases only where logic spans repositories or carries rules, such as building and validating a handover submission. No pass-through use cases. | `SubmitHandoverUseCase`, `ResolveQrCodeUseCase` |
| **Data** | Repositories expose `Flow` from Room and `suspend` commands that write locally and enqueue to the outbox. | `AssetRepository`, `HandoverRepository` |
| **Local** | Room entities, DAOs, outbox, sync cursors. | `AssetEntity`, `OutboxEntity` |
| **Remote** | Supabase client, DTOs, RPC wrappers, storage uploads. | `HandoverRemoteDataSource` |
| **Sync** | WorkManager workers: `PullSyncWorker` (incremental) and `OutboxWorker` (ordered, idempotent push). | `SyncEngine` |

### 1.3 Libraries

Use the latest stable versions when the project is created. All versions are managed in a Gradle version catalog.

| Concern | Choice |
|---|---|
| Language / UI | Kotlin 2.x, Jetpack Compose (BOM), Material 3 |
| DI | Hilt |
| Navigation | Navigation Compose with type-safe `@Serializable` routes |
| Local DB | Room + KSP |
| Background | WorkManager (+ Hilt worker factory) |
| Preferences | DataStore |
| Backend SDK | `supabase-kt` (Auth, Postgrest, Storage, Functions, Realtime) on the Ktor OkHttp engine |
| Serialization | kotlinx.serialization |
| Images | Coil 3 |
| Camera | CameraX |
| QR scanning | ML Kit Barcode Scanning (bundled model, works offline) |
| QR generation | ZXing `core` (generation only, no camera code) |
| Google sign-in | Credential Manager + Google ID (`signInWithIdToken` on Supabase) |
| Push | Firebase Cloud Messaging |
| Billing | Google Play Billing Library |
| Tests | JUnit, Turbine, kotlinx-coroutines-test, Room in-memory, Compose UI test; pgTAP for the database |

No analytics SDKs and no AI features.

### 1.4 Handover state machine

```
             (local only)
   DRAFT ───submit──► PENDING ──receiver accepts──► COMPLETED ──► receipt generated
                        │  │
                        │  └──receiver rejects──► REJECTED
                        ├──initiator cancels────► CANCELLED
                        └──expiry passes────────► EXPIRED
```

- `DRAFT` exists only in Room. The server never sees it.
- `submit_handover` creates `PENDING` and records the **sender acknowledgement** (inspection, accessories, photos, optional signature) in the same transaction.
- While `PENDING`, the asset's holder **does not change** (rule 5.2). A partial unique index allows only one pending handover per asset.
- `respond_to_handover(accept)` locks the asset row, re-checks every rule, ends the previous assignment, opens the new one, writes history, notifications and audit rows, and assigns the receipt number, all in one transaction.
- Accepting **with discrepancies** is still `COMPLETED`, with discrepancy rows attached and shown on the receipt. Rejecting leaves the asset with the sender.

### 1.5 Handover types and who may start them

| Type | From → To | Holder afterwards | Who can initiate |
|---|---|---|---|
| `issue` | Org stock (manager acting) → member | Receiver | manager, admin, owner |
| `transfer` | Current holder → another member | Receiver | manager+, or the current holder if the org enables peer transfers |
| `return` | Current holder → manager checking it in | Nobody (asset becomes `available`) | Current holder or manager+ |

### 1.6 Roles

| Capability | owner | admin | manager | member |
|---|:-:|:-:|:-:|:-:|
| Billing, delete organization | ✔ | | | |
| Invite/remove members, change roles, departments | ✔ | ✔ | | |
| Create/edit assets, locations | ✔ | ✔ | ✔ | |
| Issue / transfer any asset | ✔ | ✔ | ✔ | |
| Return own asset, accept/reject own handovers | ✔ | ✔ | ✔ | ✔ |
| Org-wide reports | ✔ | ✔ | ✔ | |
| See own assets and handovers | ✔ | ✔ | ✔ | ✔ |

### 1.7 Offline-first strategy

**Reads.** `PullSyncWorker` runs on app start, on pull-to-refresh, every 15 minutes while the app is in use, and after each push. It fetches every table where `updated_at > cursor` (per table, stored in Room). Soft deletes (`archived_at`) carry removals. When online, Supabase Realtime on `handovers` and `notifications` shortens latency, but it is only an accelerator and correctness never depends on it.

**Writes.** Each command writes the optimistic local row with `sync_state = PENDING` and an `OutboxEntity { id, client_id, type, payload, depends_on, attempts, last_error }`. `OutboxWorker` (network constraint, exponential backoff) drains in order:

1. Upload photos and signatures to **deterministic paths** (`{org}/{handover_client_id}/{photo_client_id}.jpg`, `upsert=false`). A "409 already exists" response counts as success, so retries are safe.
2. Call the RPC with `client_id`. If the server already has that `client_id`, it returns the existing row instead of creating a duplicate.
3. Replace the local optimistic row with the server row.

**Conflicts.** The server always wins. Example: the asset was handed to someone else while this phone was offline. The RPC fails with a typed error such as `ASSET_HAS_PENDING_HANDOVER`, the outbox item becomes `FAILED`, and the UI shows the reason with "Discard" or "Edit and resubmit". Nothing is silently dropped.

**UI honesty.** A queued handover reads **"Saved on this device — not yet recorded"**. Only a server-confirmed handover shows "Recorded". This matters legally: an offline record is not official.

Scope: Phase 1 builds the Room-first read path, local drafts and the outbox (online-only draining with retry). Phase 2 adds full offline capture of submissions and responses and hardens conflict UX.

### 1.8 Security model

- **Tenant isolation.** Every business table has `organization_id`. RLS policies call `private.is_member(org_id)` and `private.has_role(org_id, roles[])`, which are `SECURITY DEFINER STABLE` helpers over `organization_members`. No policy trusts a client-supplied org id without a membership check.
- **Writes to the ledger only through RPC.** `INSERT/UPDATE/DELETE` on `handovers`, `handover_acknowledgements`, `asset_assignments`, `asset_history`, `audit_logs` and `subscriptions` are revoked from `authenticated`. RPCs validate `auth.uid()`, role, asset state and plan limits.
- **Immutability triggers.** A `BEFORE UPDATE OR DELETE` trigger blocks changes to finalized handovers and to all append-only tables, even for the table owner through the API.
- **Audit.** A generic trigger writes `audit_logs` (actor, action, entity, before/after JSON) for every insert, update and delete on business tables.
- **QR codes** encode only `https://<app-domain>/a/<qr_token>`, where `qr_token` is a 22-character random token that is not the asset UUID and can be rotated. Resolving it requires an authenticated session and membership in the owning organization. A scan by an outsider reveals nothing.
- **Storage.** Buckets are private. Policies check that the first path segment is an org the user belongs to. Files are served via short-lived signed URLs. Signatures and receipts are insert-only (receipts are written only by the service role).
- **Receipt integrity.** `handovers.receipt_sha256` stores the hash of the stored PDF. The receipt carries a verification URL.
- **Secrets.** The Play service account, FCM key and service-role key live only in Edge Function secrets. The app ships only the anon key.

---

## 2. Project Folder Structure

Monorepo with the Android app and the Supabase project side by side, so schema and client change in the same pull request.

```
handover/
├── android/
│   ├── settings.gradle.kts
│   ├── gradle/libs.versions.toml
│   ├── build-logic/convention/          # Gradle convention plugins (android-library, feature, hilt, room)
│   ├── app/                              # Application, MainActivity, root NavHost, deep links, DI wiring
│   ├── core/
│   │   ├── model/                        # Pure Kotlin domain models & enums (no Android deps)
│   │   ├── common/                       # Result/AppError, dispatchers, clock, UUID provider
│   │   ├── designsystem/                 # Theme (colors, type, shapes), HoButton, HoTextField, StatusChip…
│   │   ├── ui/                           # Shared composables: AssetCard, MemberPicker, PhotoStrip, SignaturePad
│   │   ├── database/                     # Room DB, entities, DAOs, migrations, OutboxEntity
│   │   ├── network/                      # Supabase client, DTOs, RPC wrappers, storage uploader, error mapping
│   │   ├── data/                         # Repositories, mappers, sync (PullSyncWorker, OutboxWorker, SyncEngine)
│   │   ├── domain/                       # Use cases that carry business rules
│   │   ├── camera/                       # CameraX capture + ML Kit QR analyzer, image compression
│   │   ├── qr/                           # ZXing QR bitmap generation, printable label rendering
│   │   ├── notifications/                # FCM service, channels, device token registration
│   │   └── testing/                      # Fakes, test rules, fixtures
│   └── feature/
│       ├── onboarding/                   # Splash, Onboarding
│       ├── auth/                         # Login, Register, Forgot password, Google sign-in
│       ├── organization/                 # Org setup, join via invite
│       ├── dashboard/                    # Home
│       ├── assets/                       # List, Add/Edit, Details, QR label
│       ├── scanner/                      # QR Scanner
│       ├── handover/                     # Create wizard, Details, Inspection, Confirm/Signature, Success, History
│       ├── activity/                     # Activity feed + Notifications
│       ├── team/                         # Members, invites, departments, locations
│       ├── reports/                      # Phase 2
│       ├── profile/                      # Profile & settings
│       └── billing/                      # Subscription plans (Phase 3)
│
│   # inside each feature module:
│   #   navigation/  AssetsNavigation.kt   (routes + NavGraphBuilder extension)
│   #   ui/list/     AssetListScreen.kt, AssetListViewModel.kt, AssetListUiState.kt
│   #   ui/detail/   …
│
├── supabase/
│   ├── config.toml
│   ├── migrations/                       # Timestamped SQL: enums, tables, RLS, functions, triggers
│   ├── functions/
│   │   ├── _shared/                      # CORS, auth helpers, Supabase admin client
│   │   ├── generate-receipt/             # PDF (pdf-lib) → storage, sets receipt_path + sha256
│   │   ├── invite-member/                # Creates invite, sends email
│   │   ├── send-push/                    # Notification row → FCM
│   │   ├── verify-play-purchase/         # Phase 3: Play Developer API validation
│   │   ├── play-rtdn/                    # Phase 3: Real-time developer notifications
│   │   └── external-ack/                 # Phase 2: secure-link acknowledgement for non-users
│   ├── tests/                            # pgTAP: RLS isolation, state machine, immutability
│   └── seed.sql                          # Local development data only
│
├── docs/                                 # This proposal, ADRs, API reference
└── .github/workflows/                    # Android build + unit tests; supabase db lint + pgTAP
```

**Why multi-module?** Feature modules keep build times and ownership manageable and make "the feature can't reach into Room directly" a compile-time rule. Convention plugins keep each module's `build.gradle.kts` to a few lines. If you prefer a single-module app for speed, the same package layout works inside one module. Tell me and I'll flatten it.

---

## 3. Database Schema

PostgreSQL on Supabase. Conventions: UUID v4 primary keys (`gen_random_uuid()`), `timestamptz` everywhere, `created_at`/`updated_at` maintained by trigger, soft delete via `archived_at` where records can be retired, and `organization_id` on every tenant table (denormalized onto child tables so RLS needs no joins).

I added **three tables** beyond your list, each for a concrete need: `handover_accessories` (normalized accessory checklist), `device_tokens` (FCM push) and `organization_invitations` (invites before an account exists). `asset_categories` is deliberately left as a text column for the MVP.

### 3.1 Enums

```sql
create type member_role         as enum ('owner','admin','manager','member');
create type member_status       as enum ('active','suspended','removed');
create type invitation_status   as enum ('pending','accepted','revoked','expired');
create type asset_status        as enum ('available','assigned','maintenance','retired','lost');
create type asset_condition     as enum ('new','good','fair','poor','damaged','unusable');
create type handover_type       as enum ('issue','transfer','return');
create type handover_status     as enum ('pending','completed','rejected','cancelled','expired');
create type party_role          as enum ('sender','receiver');
create type ack_decision        as enum ('confirmed','accepted_with_discrepancies','rejected');
create type discrepancy_type    as enum ('damage','missing_accessory','wrong_item','serial_mismatch','other');
create type plan_tier           as enum ('free','pro','business','enterprise');
create type subscription_status as enum ('active','grace_period','on_hold','paused','canceled','expired');
```

### 3.2 Tables

```sql
-- ── Identity & tenancy ────────────────────────────────────────────────
create table profiles (
  id            uuid primary key references auth.users(id) on delete cascade,
  full_name     text not null check (length(full_name) between 1 and 120),
  email         text not null,
  phone         text,
  avatar_path   text,
  created_at    timestamptz not null default now(),
  updated_at    timestamptz not null default now()
);

create table organizations (
  id                    uuid primary key default gen_random_uuid(),
  name                  text not null check (length(name) between 1 and 120),
  logo_path             text,
  timezone              text not null default 'UTC',
  receipt_prefix        text not null default 'HO' check (receipt_prefix ~ '^[A-Z0-9]{1,6}$'),
  next_receipt_seq      bigint not null default 1,
  allow_peer_transfers  boolean not null default false,
  require_signature     boolean not null default false,
  pending_expiry_hours  int not null default 72 check (pending_expiry_hours between 1 and 720),
  created_by            uuid not null references profiles(id),
  created_at            timestamptz not null default now(),
  updated_at            timestamptz not null default now(),
  archived_at           timestamptz
);

create table departments (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references organizations(id) on delete cascade,
  name             text not null,
  created_at       timestamptz not null default now(),
  updated_at       timestamptz not null default now(),
  archived_at      timestamptz
);
create unique index departments_org_name_uq on departments (organization_id, lower(name)) where archived_at is null;

create table organization_members (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references organizations(id) on delete cascade,
  user_id          uuid not null references profiles(id),
  role             member_role not null default 'member',
  status           member_status not null default 'active',
  department_id    uuid references departments(id) on delete set null,
  job_title        text,
  employee_code    text,
  joined_at        timestamptz not null default now(),
  created_at       timestamptz not null default now(),
  updated_at       timestamptz not null default now(),
  unique (organization_id, user_id)
);
create index organization_members_user_idx on organization_members (user_id) where status = 'active';
create unique index organization_members_one_owner_uq on organization_members (organization_id) where role = 'owner' and status = 'active';

create table organization_invitations (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references organizations(id) on delete cascade,
  email            text not null,
  role             member_role not null default 'member' check (role <> 'owner'),
  department_id    uuid references departments(id) on delete set null,
  token_hash       text not null unique,            -- sha256 of the emailed token; raw token never stored
  status           invitation_status not null default 'pending',
  invited_by       uuid not null references organization_members(id),
  expires_at       timestamptz not null default now() + interval '7 days',
  accepted_member_id uuid references organization_members(id),
  created_at       timestamptz not null default now(),
  updated_at       timestamptz not null default now()
);
create unique index organization_invitations_pending_uq on organization_invitations (organization_id, lower(email)) where status = 'pending';

create table locations (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references organizations(id) on delete cascade,
  name             text not null,
  address          text,
  created_at       timestamptz not null default now(),
  updated_at       timestamptz not null default now(),
  archived_at      timestamptz
);
create unique index locations_org_name_uq on locations (organization_id, lower(name)) where archived_at is null;

-- ── Assets ────────────────────────────────────────────────────────────
create table assets (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references organizations(id) on delete cascade,
  client_id        uuid not null unique,             -- idempotency key from the device
  asset_tag        text not null,                    -- human-readable, e.g. "LAP-0042"
  name             text not null check (length(name) between 1 and 120),
  category         text not null,
  brand            text,
  model            text,
  serial_number    text,
  description      text,
  condition        asset_condition not null default 'good',
  status           asset_status not null default 'available',
  location_id      uuid references locations(id) on delete set null,
  department_id    uuid references departments(id) on delete set null,
  qr_token         text not null unique default private.random_token(16),
  created_by       uuid not null references organization_members(id),
  created_at       timestamptz not null default now(),
  updated_at       timestamptz not null default now(),
  archived_at      timestamptz
);
create unique index assets_org_tag_uq   on assets (organization_id, lower(asset_tag));
create index assets_org_updated_idx     on assets (organization_id, updated_at);
create index assets_org_status_idx      on assets (organization_id, status) where archived_at is null;
create index assets_org_serial_idx      on assets (organization_id, serial_number) where serial_number is not null;
create index assets_search_idx          on assets using gin (to_tsvector('simple',
                                           coalesce(name,'')||' '||coalesce(asset_tag,'')||' '||coalesce(brand,'')||' '||
                                           coalesce(model,'')||' '||coalesce(serial_number,'')));

create table asset_photos (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references organizations(id) on delete cascade,
  asset_id         uuid not null references assets(id) on delete cascade,
  storage_path     text not null unique,
  is_primary       boolean not null default false,
  created_by       uuid not null references organization_members(id),
  created_at       timestamptz not null default now()
);
create unique index asset_photos_one_primary_uq on asset_photos (asset_id) where is_primary;

-- ── Handovers (the ledger) ────────────────────────────────────────────
create table handovers (
  id                  uuid primary key default gen_random_uuid(),
  organization_id     uuid not null references organizations(id) on delete restrict,
  client_id           uuid not null unique,
  receipt_number      text,                          -- assigned at completion, e.g. "HO-2026-000123"
  type                handover_type not null,
  status              handover_status not null default 'pending',
  asset_id            uuid not null references assets(id) on delete restrict,
  sender_member_id    uuid not null references organization_members(id),
  receiver_member_id  uuid references organization_members(id),
  external_recipient  jsonb,                         -- Phase 2: {name, email, company}; exactly one receiver kind
  location_id         uuid references locations(id),
  notes               text,
  initiated_by        uuid not null references organization_members(id),
  expires_at          timestamptz not null,
  completed_at        timestamptz,
  cancelled_at        timestamptz,
  cancel_reason       text,
  receipt_path        text,
  receipt_sha256      text,
  created_at          timestamptz not null default now(),
  updated_at          timestamptz not null default now(),
  constraint handovers_one_receiver_ck check ((receiver_member_id is null) <> (external_recipient is null)),
  constraint handovers_distinct_parties_ck check (receiver_member_id is distinct from sender_member_id),
  constraint handovers_completed_ck check ((status = 'completed') = (completed_at is not null))
);
create unique index handovers_one_pending_per_asset_uq on handovers (asset_id) where status = 'pending';
create unique index handovers_receipt_uq on handovers (organization_id, receipt_number) where receipt_number is not null;
create index handovers_org_updated_idx  on handovers (organization_id, updated_at);
create index handovers_receiver_idx     on handovers (receiver_member_id, status);
create index handovers_sender_idx       on handovers (sender_member_id, status);
create index handovers_asset_idx        on handovers (asset_id, created_at desc);

create table handover_accessories (
  id                uuid primary key default gen_random_uuid(),
  organization_id   uuid not null references organizations(id) on delete restrict,
  handover_id       uuid not null references handovers(id) on delete restrict,
  name              text not null,
  quantity          int  not null default 1 check (quantity > 0),
  present_at_send   boolean not null,
  present_at_receipt boolean,                       -- null until receiver inspects
  position          int  not null default 0
);
create index handover_accessories_handover_idx on handover_accessories (handover_id);

create table handover_acknowledgements (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references organizations(id) on delete restrict,
  handover_id      uuid not null references handovers(id) on delete restrict,
  client_id        uuid not null unique,
  party            party_role not null,
  member_id        uuid references organization_members(id),   -- null only for external recipients
  user_id          uuid references auth.users(id),             -- the authenticated identity that confirmed
  decision         ack_decision not null,
  condition        asset_condition not null,                   -- the party's inspection result
  notes            text,
  signature_path   text,
  device_info      jsonb,                                      -- model, OS, app version
  acknowledged_at  timestamptz not null default now(),         -- server clock, never client-supplied
  unique (handover_id, party)
);

create table handover_photos (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references organizations(id) on delete restrict,
  handover_id      uuid not null references handovers(id) on delete restrict,
  party            party_role not null,
  storage_path     text not null unique,
  caption          text,
  uploaded_by      uuid not null references organization_members(id),
  created_at       timestamptz not null default now()
);
create index handover_photos_handover_idx on handover_photos (handover_id);

create table handover_discrepancies (
  id                 uuid primary key default gen_random_uuid(),
  organization_id    uuid not null references organizations(id) on delete restrict,
  handover_id        uuid not null references handovers(id) on delete restrict,
  acknowledgement_id uuid not null references handover_acknowledgements(id) on delete restrict,
  type               discrepancy_type not null,
  description        text not null,
  accessory_id       uuid references handover_accessories(id),
  photo_id           uuid references handover_photos(id),
  reported_by        uuid not null references organization_members(id),
  created_at         timestamptz not null default now(),
  resolved_at        timestamptz,                    -- resolution is the only allowed update
  resolved_by        uuid references organization_members(id),
  resolution_note    text
);
create index handover_discrepancies_open_idx on handover_discrepancies (organization_id) where resolved_at is null;

-- ── Custody & history ─────────────────────────────────────────────────
create table asset_assignments (
  id                  uuid primary key default gen_random_uuid(),
  organization_id     uuid not null references organizations(id) on delete restrict,
  asset_id            uuid not null references assets(id) on delete restrict,
  member_id           uuid not null references organization_members(id),
  start_handover_id   uuid not null references handovers(id),
  end_handover_id     uuid references handovers(id),
  started_at          timestamptz not null,
  ended_at            timestamptz,
  check (ended_at is null or ended_at >= started_at)
);
create unique index asset_assignments_one_active_uq on asset_assignments (asset_id) where ended_at is null;  -- rule: one active assignment
create index asset_assignments_member_active_idx on asset_assignments (member_id) where ended_at is null;

create table asset_history (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references organizations(id) on delete restrict,
  asset_id         uuid not null references assets(id) on delete restrict,
  event            text not null,     -- created | updated | handover_requested | handover_completed |
                                      -- handover_rejected | handover_cancelled | returned | status_changed | archived
  actor_member_id  uuid references organization_members(id),
  handover_id      uuid references handovers(id),
  details          jsonb not null default '{}',
  occurred_at      timestamptz not null default now()
);
create index asset_history_asset_idx on asset_history (asset_id, occurred_at desc);
create index asset_history_org_idx   on asset_history (organization_id, occurred_at desc);

-- ── Notifications ─────────────────────────────────────────────────────
create table notifications (
  id                   uuid primary key default gen_random_uuid(),
  organization_id      uuid not null references organizations(id) on delete cascade,
  recipient_member_id  uuid not null references organization_members(id) on delete cascade,
  type                 text not null,   -- handover_request | handover_completed | handover_rejected |
                                        -- handover_cancelled | handover_expiring | return_request
  title                text not null,
  body                 text not null,
  data                 jsonb not null default '{}',   -- {handover_id, asset_id}
  read_at              timestamptz,
  pushed_at            timestamptz,
  created_at           timestamptz not null default now()
);
create index notifications_recipient_idx on notifications (recipient_member_id, created_at desc);
create index notifications_unread_idx    on notifications (recipient_member_id) where read_at is null;

create table device_tokens (
  id          uuid primary key default gen_random_uuid(),
  user_id     uuid not null references profiles(id) on delete cascade,
  fcm_token   text not null unique,
  platform    text not null default 'android',
  app_version text,
  updated_at  timestamptz not null default now()
);

-- ── Audit & billing ───────────────────────────────────────────────────
create table audit_logs (
  id               bigint generated always as identity primary key,
  organization_id  uuid,                 -- no FK: the audit trail outlives what it describes
  actor_user_id    uuid,
  action           text not null,       -- insert | update | delete | rpc:<name>
  entity_type      text not null,
  entity_id        uuid,
  before           jsonb,
  after            jsonb,
  created_at       timestamptz not null default now()
);
create index audit_logs_org_idx    on audit_logs (organization_id, created_at desc);
create index audit_logs_entity_idx on audit_logs (entity_type, entity_id);

create table subscriptions (
  id                    uuid primary key default gen_random_uuid(),
  organization_id       uuid not null unique references organizations(id) on delete cascade,
  tier                  plan_tier not null default 'free',
  status                subscription_status not null default 'active',
  provider              text not null default 'none',     -- none | google_play | manual
  product_id            text,
  purchase_token        text,                             -- readable by service role only (column privileges)
  purchased_by          uuid references profiles(id),
  current_period_end    timestamptz,
  created_at            timestamptz not null default now(),
  updated_at            timestamptz not null default now()
);
```

### 3.3 Database-enforced rules (beyond constraints)

| Rule from brief | Enforcement |
|---|---|
| One active assignment per asset | `asset_assignments_one_active_uq` partial unique index |
| Pending handover doesn't change holder | Holder changes only inside `respond_to_handover(accept)`. One pending per asset via `handovers_one_pending_per_asset_uq`. |
| Only authorized users initiate | Role and holder checks inside `submit_handover`. Direct table writes revoked. |
| No silent edits of completed records | `BEFORE UPDATE/DELETE` triggers: finalized `handovers` immutable. Acknowledgements, photos, accessories, history and audit are append-only. Discrepancies allow only setting the `resolved_*` columns. |
| Audit everything important | Generic `audit_trigger()` on business tables plus explicit `rpc:*` entries |
| Org isolation | RLS on every table, `organization_id` everywhere, pgTAP tests for cross-tenant reads and writes |
| Offline without duplication | `client_id unique` on assets, handovers and acknowledgements. RPCs return the existing row on replay. |
| Plan limits | `BEFORE INSERT` trigger on `assets` checks `private.plan_limit(org,'assets')` |
| Pending expiry | `pg_cron` job every 15 minutes sets expired handovers to `expired` and notifies the sender |

### 3.4 RLS outline

| Table | SELECT | INSERT/UPDATE/DELETE |
|---|---|---|
| organizations | members | owner/admin update via RPC only |
| organization_members, departments, locations | members | admin+ (members: RPC only) |
| assets, asset_photos | members (members see all assets, so scanning any QR works) | manager+ insert/update; no hard delete (archive) |
| handovers + children | manager+ see all in org; members see handovers where they are a party | **RPC only** |
| asset_assignments, asset_history | manager+ all; members for assets they hold or held | **RPC/trigger only** |
| notifications | recipient only | recipient may set `read_at` only |
| audit_logs | owner/admin | none (trigger only) |
| subscriptions | members (tier/status columns) | none (Edge Function with service role) |
| device_tokens | own rows | own rows |

---

## 4. API Design

Three surfaces, chosen by need:

- **PostgREST** for reads and simple, rule-free CRUD (assets, departments, locations, profile). All under RLS.
- **RPC (Postgres functions)** for every state transition. They are transactional, `SECURITY DEFINER` with `search_path` pinned, and validate `auth.uid()`.
- **Edge Functions** only for work that needs secrets or external services: email, FCM, PDF rendering, Google Play, unauthenticated external links.

### 4.1 Error contract

RPCs raise `P0001` with a machine-readable code in `MESSAGE` and human detail in `DETAIL`. The Android `network` module maps codes to a sealed `AppError`.

```
NOT_AUTHORIZED            ASSET_NOT_FOUND            ASSET_HAS_PENDING_HANDOVER
ASSET_NOT_AVAILABLE       SENDER_NOT_HOLDER          RECEIVER_NOT_ACTIVE_MEMBER
HANDOVER_NOT_PENDING      HANDOVER_EXPIRED           NOT_HANDOVER_PARTY
SIGNATURE_REQUIRED        PLAN_LIMIT_REACHED         INVITATION_INVALID
```

### 4.2 RPC functions

| Function | Caller | Purpose / key checks | Returns |
|---|---|---|---|
| `create_organization(p_name, p_timezone, p_department_names text[])` | any signed-in user | Creates org, owner membership, free subscription, default location | `organizations` row |
| `accept_invitation(p_token text)` | invitee | Hashes the token, matches the pending invite and the caller's email, creates membership | `organization_members` row |
| `update_member(p_member_id, p_role, p_department_id, p_status)` | admin+ | Cannot demote last owner. Removing a member with assets held → `MEMBER_HOLDS_ASSETS`. | member row |
| `resolve_qr(p_token text)` | member | Looks up the asset in the caller's orgs only | `{asset_id, organization_id}` or `ASSET_NOT_FOUND` |
| `submit_handover(p jsonb)` | per §1.5 | Idempotent on `client_id`. Locks the asset (`FOR UPDATE`) and validates type rules, holder, receiver membership and the signature policy. Inserts handover (`pending`), sender acknowledgement, accessories and photo refs. Writes history, notification and audit rows. | handover with children |
| `respond_to_handover(p jsonb)` | receiver | Idempotent on ack `client_id`. Re-locks the asset and checks pending/not expired. On accept: ends the previous assignment, opens a new one (unless return), sets asset status, condition and location, assigns the receipt number, sets `completed`. On reject: `rejected`. Inserts discrepancies. Fires the receipt webhook. | handover with children |
| `cancel_handover(p_handover_id, p_reason)` | initiator or manager+ | Only while `pending` | handover |
| `resolve_discrepancy(p_id, p_note)` | manager+ | Sets resolution fields once | discrepancy |
| `dashboard_summary(p_org_id)` | member (scoped by role) | Totals by status, pending counts, my-actions count, 20 most recent history events | jsonb |
| `report_assets / report_members / report_departments / report_handovers(p_org_id, p_filters jsonb)` | manager+ (Phase 2) | Aggregations with date range and department filters | `setof record` |
| `sync_changes(p_org_id, p_since jsonb)` *(optional)* | member | One round-trip incremental pull across tables if per-table PostgREST calls prove too chatty | jsonb |

`submit_handover` payload:

```json
{
  "client_id": "8f1c…",
  "organization_id": "…",
  "type": "issue",
  "asset_id": "…",
  "sender_member_id": "…",
  "receiver_member_id": "…",
  "location_id": "…",
  "notes": "Charger cable slightly frayed",
  "sender_ack": {
    "client_id": "…",
    "condition": "good",
    "notes": "…",
    "signature_path": "org/…/sig.png",
    "device_info": {"model": "Pixel 8", "os": "Android 15", "app_version": "1.0.0"}
  },
  "accessories": [{"name": "Charger", "quantity": 1, "present_at_send": true}],
  "photo_paths": ["org/…/p1.jpg"]
}
```

### 4.3 PostgREST (direct) usage

- `GET /assets?organization_id=eq.{org}&updated_at=gt.{cursor}&order=updated_at.asc&limit=500` (the same pull pattern for every synced table)
- `POST /assets` (manager+) with `Prefer: resolution=ignore-duplicates` on `client_id`; `PATCH /assets?id=eq.{id}` (archive via `archived_at`)
- `POST /asset_photos`, `POST/PATCH /departments`, `/locations`, `PATCH /profiles?id=eq.{me}`
- `PATCH /notifications?id=eq.{id}` `{read_at}` (column-level grant)
- `POST/DELETE /device_tokens`

### 4.4 Edge Functions

| Function | Trigger | Does |
|---|---|---|
| `generate-receipt` | DB webhook when `handovers.status` becomes `completed` or `rejected` | Renders the PDF (pdf-lib): org branding, receipt no., asset, parties, both inspections, accessories table, discrepancies, signatures, photo thumbnails, timestamps, verification URL. Uploads to `receipts/{org}/{handover}.pdf`, sets `receipt_path` + `receipt_sha256`, notifies parties. Retry-safe. |
| `invite-member` | App (admin+) | Creates invitation with a hashed token and emails a deep link `https://<domain>/invite/{token}` |
| `send-push` | DB webhook on `notifications` insert | Sends FCM to the recipient's `device_tokens`, prunes dead tokens, sets `pushed_at` |
| `external-ack` *(Phase 2)* | Public link + email OTP | Signed, single-use, expiring link that lets a non-user review and acknowledge via a minimal web page. It calls an internal variant of `respond_to_handover`. |
| `verify-play-purchase` *(Phase 3)* | App after a purchase | Validates the token with the Play Developer API, acknowledges, updates `subscriptions` |
| `play-rtdn` *(Phase 3)* | Pub/Sub push | Handles renewals, cancellations, grace period |

### 4.5 Storage buckets (all private)

| Bucket | Path | Write | Read |
|---|---|---|---|
| `asset-photos` | `{org}/{asset}/{uuid}.jpg` | manager+ | members |
| `handover-photos` | `{org}/{handover_client_id}/{uuid}.jpg` | handover parties (insert only) | parties + manager+ |
| `signatures` | `{org}/{handover_client_id}/{party}.png` | signer (insert only) | parties + manager+ |
| `receipts` | `{org}/{handover_id}.pdf` | service role only | parties + manager+ |
| `org-branding` | `{org}/logo.png` | owner/admin | members |

Images are compressed on the device to max 1600px at JPEG 80 before upload, and EXIF location data is stripped.

---

## 5. Screen Navigation

### 5.1 Graph

```
Splash ──(first launch)──► Onboarding ──► Auth
   │                                        │ Login ⇄ Register ⇄ Forgot password
   │                                        ▼
   ├──(signed in, no org)─────────────► Organization Setup (Create org | Join with invite)
   │                                        ▼
   └──(signed in, has org)────────────► MAIN (bottom navigation)

MAIN
├── Home (Dashboard)            top bar: [org switcher] [🔔 Notifications] · FAB: Scan
│     ├── Notifications
│     └── tap stat/card ─► filtered Assets / Handovers
├── Assets                      search, filters (status, category, location) · FAB: Add / Scan
│     ├── Add / Edit Asset
│     └── Asset Details ── QR label (share/print) · History · [Hand over] · [Return]
├── Handovers                   tabs: Needs my action | In progress | Completed
│     └── Handover Details ── Receipt (PDF viewer / share)
├── Activity                    org feed (manager+) / my feed · Notifications filter
└── Profile
      ├── Team Management ── Members · Invite · Departments · Locations
      ├── Settings ── handover policy, receipt prefix, notifications, sign out
      └── Subscription Plans

GLOBAL (full-screen, no bottom bar)
  QR Scanner ─► Asset Details  (or "not in your organization")
  Create Handover wizard:
     1 Asset (preselected when started from asset/scan)
     2 Receiver (recent people first, search) + location
     3 Inspection (condition, accessories prefilled from last handover, photos, notes)
     4 Review & Confirm (optional/required signature)  ─► Handover Success (Share receipt later)
  Respond flow (receiver): Handover Details ─► Inspection ─► Confirm/Signature or Reject ─► Success
```

### 5.2 Deep links

- `https://<domain>/a/{qr_token}` → resolve → Asset Details (the QR content, also opens from the system camera)
- `https://<domain>/h/{handover_id}` → Handover Details (push notifications, emails)
- `https://<domain>/invite/{token}` → Auth (if needed) → accept invitation

### 5.3 The "under one minute" path

Scan QR → Asset Details → **Hand over** → pick person (recents on top) → condition and accessories are prefilled, so tap *Looks the same* or adjust and snap one photo → **Confirm** → done. That is four screens and about six taps. The receiver gets a push → review → **Accept** → done.

### 5.4 Design system

Tokens: Navy `#172B4D` (primary text, top bars), Blue `#3977D5` (primary actions), Background `#F7F8FA`, Surface `#FFFFFF`, Success `#1F8A5B`, Warning `#B7791F`, Error `#C53030` (exact green/amber/red to be checked for AA contrast). An 8-pt spacing grid, Inter or system Roboto, 12dp card radius, 48dp touch targets. Status always shows text with a color chip, never color alone. Light theme first, with dark theme tokens defined from the start.

---

## 6. Development Roadmap

### Adjustments to the brief, for your approval

1. **Basic invitations move into Phase 1.** Receiver confirmation needs a second person in the org. Full team management (departments, role editing, removal) stays in Phase 2.
2. **Returns move into Phase 1.** A return is a handover with `type = 'return'`, so it costs very little once the handover engine exists, and an MVP that can't take an asset back is incomplete.
3. **Offline-first architecture from Phase 1, full offline submission in Phase 2.** Room-as-source-of-truth and the outbox must exist from the start. Retrofitting them later means a rewrite.
4. **Receipts are server-generated** (Edge Function), not built on the device.

### Phase 1 — MVP (milestones, each reviewed before the next)

| # | Milestone | Deliverables |
|---|---|---|
| M0 | Foundations | Repo, Gradle convention plugins, module skeleton, design system and theme, CI (build, lint, unit tests), Supabase project, base migrations (enums, tenancy tables, RLS helpers, audit trigger), pgTAP harness |
| M1 | Auth and organization | Splash, Onboarding, email register/login/reset, Google sign-in, profile, create org, invite by email and accept, session handling |
| M2 | Assets and QR | Asset tables and RLS, Room entities, pull sync, Assets list/search/filters, Add/Edit with photos, Asset Details, QR generation and share/print label, Scanner, deep link resolution |
| M3 | Handover engine (backend) | Handover tables, `submit_handover` / `respond_to_handover` / `cancel_handover`, immutability triggers, expiry job, pgTAP tests for every rule in §3.3 |
| M4 | Handover flows (app) | Create wizard, Inspection, Signature pad, Handover Details, receiver Accept/Reject with discrepancies, Return flow, Success screen, outbox with retry |
| M5 | Receipts, history, dashboard | `generate-receipt` function, PDF viewing and sharing, asset history timeline, Handovers tab, Dashboard, basic in-app notifications list |
| M6 | MVP hardening | Error and empty states, accessibility pass, Play pre-launch, release signing, privacy policy, Data Safety form |

### Phase 2 — Business features

Push notifications (FCM), full team management (departments, roles, suspension), full offline capture and submission with conflict UX, reports (asset, employee, department, handover) with CSV/PDF export, discrepancy resolution workflow, external recipient secure-link acknowledgement (web page + email OTP).

### Phase 3 — Commercial expansion

Google Play Billing subscriptions with server verification and RTDN, plan limit enforcement UI, custom branding on receipts, web dashboard, advanced analytics, integrations (CSV import first, then API/webhooks).

### Definition of done (every milestone)

Builds in CI. Unit tests for ViewModels, repositories and use cases. pgTAP tests for new SQL. RLS cross-tenant test for every new table. No mock or placeholder functionality. Screens handle loading, empty, error and offline states.

---

## 7. Open Questions

Until these are answered, the code uses the recommended option for each: optional signature (org setting), managers accept returns, application ID `com.handover.app` (placeholder: change it before the first Play upload), minSdk 26, and placeholder free-tier limits of 25 assets and 3 members.

1. **Sender signature:** is the sender's authenticated submission enough as their acknowledgement, with a drawn signature optional and on by org setting? *(Recommended.)*
2. **Who confirms a return:** must a manager accept every return, or can an org choose "holder's return is final"? *(Recommended: manager accepts; this is what makes it a two-party record.)*
3. **App identity:** application ID (e.g. `com.<yourcompany>.handover`), the domain for QR/deep links, and minimum SDK. *(Recommended minSdk 26, Android 8.0, which covers about 97% of devices.)*
4. **Supabase:** do you already have a project and region, or should the setup be fully scripted from `supabase/migrations`?
5. **Multi-organization users:** should a person be able to belong to more than one organization (for example, contractors)? The schema supports it. The question is whether the MVP shows an org switcher.
6. **Free-tier limits:** the concrete numbers (e.g. 25 assets, 3 members) so they can be seeded in `private.plan_limit`.
