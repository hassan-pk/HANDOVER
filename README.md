# Handover

> Nothing changes hands without a record.

[![Android CI](https://github.com/hassan-pk/handover/actions/workflows/android.yml/badge.svg)](https://github.com/hassan-pk/handover/actions/workflows/android.yml)
[![Database CI](https://github.com/hassan-pk/handover/actions/workflows/supabase.yml/badge.svg)](https://github.com/hassan-pk/handover/actions/workflows/supabase.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF.svg?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![minSdk 26](https://img.shields.io/badge/minSdk-26-3DDC84.svg?logo=android&logoColor=white)](https://developer.android.com/about/versions/oreo)

Handover is an Android app with a Supabase backend that records every transfer of a physical item
between people: **who gave what to whom, when, and in what condition**. Both sides confirm the
transfer, and the server keeps a tamper-evident record with a receipt.

> **Project status: early development.** Milestone M0 (foundations) is complete. There are no
> feature screens yet; the app currently launches into an empty navigation shell. See the
> [roadmap](#roadmap).

## What is Handover

Handover is a focused utility, not an asset-management suite or an ERP. It answers one question
reliably: *who has this item right now, and how did it get there?*

Typical uses:

- An IT team issues a laptop to a new employee and takes it back when they leave.
- A site manager lends power tools to a crew and checks them back in at the end of the job.
- An office hands out building keys or access cards and needs to know who holds each one.
- A team passes shared equipment (cameras, test devices) from one person to the next.

## Features

Only the foundations exist today. Everything in the "Planned" column is designed in
[docs/HANDOVER_PROPOSAL.md](docs/HANDOVER_PROPOSAL.md) but **not yet implemented**.

| Area | Status | Milestone |
|---|---|---|
| Multi-module Android project, design system, CI | Done | M0 |
| Tenancy schema, row-level security, append-only audit trail, pgTAP tests | Done | M0 |
| Local outbox and sync cursors (Room) | Done (storage only, no sync workers yet) | M0 |
| Email and Google sign-in, organizations, invitations | Planned | M1 |
| Asset register with photos, QR labels and QR scanning | Planned | M2 |
| Server-side handover engine: issue, transfer, return; two-party confirmation | Planned | M3 |
| Handover flows in the app: inspection, accessories, photos, optional signature, discrepancies | Planned | M4 |
| Server-generated PDF receipts with SHA-256 hash, asset history, dashboard | Planned | M5 |
| Offline drafts with an outbox that retries safely (idempotent `client_id`) | Planned | M4 |
| Push notifications, reports, external recipients | Planned | Phase 2 |

## Architecture

The phone drafts, captures and queues; the server is the only authority on transfer state. Screens
read only from Room, the network fills Room (pull) and drains a local outbox (push).

```mermaid
flowchart LR
    subgraph Android["Android app"]
        UI["Compose UI"] --> VM["ViewModel<br/>(StateFlow UiState)"]
        VM --> Repo["Repository"]
        Repo --> Room[("Room<br/>(source of truth for UI)")]
        Repo --> Outbox[("Outbox<br/>(queued writes)")]
        Sync["Sync workers<br/>(WorkManager)"] --> Room
        Outbox --> Sync
    end

    subgraph Supabase["Supabase"]
        Auth["Auth"]
        RPC["RPC<br/>(SQL functions: every state change)"]
        REST["PostgREST<br/>(reads, simple CRUD under RLS)"]
        Storage["Storage<br/>(private buckets)"]
        Edge["Edge Functions<br/>(receipts, invites, push)"]
        PG[("PostgreSQL<br/>RLS, triggers, audit log")]
        RPC --> PG
        REST --> PG
        Edge --> PG
    end

    Sync -- "HTTPS" --> RPC
    Sync -- "HTTPS" --> REST
    Sync -- "HTTPS" --> Storage
    Repo -. "sign-in" .-> Auth
    Repo -. "invoke" .-> Edge
```

Key rules:

- **The server is the authority.** Only Postgres functions move a handover to `completed`, change
  who holds an asset, or write history. Clients never write ledger tables directly.
- **Every write carries a client-generated `client_id`**, so retries cannot create duplicates.
- **Completed records are append-only**, enforced by database triggers, not only by app code.
- **Every table is tenant-isolated** with row-level security and covered by cross-tenant tests.

A concise overview is in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md); the full design is in
[docs/HANDOVER_PROPOSAL.md](docs/HANDOVER_PROPOSAL.md).

## Tech stack

| Layer | Technology |
|---|---|
| Language | Kotlin 2.4 |
| UI | Jetpack Compose, Material 3, Navigation Compose (type-safe routes) |
| Dependency injection | Hilt |
| Local storage | Room (KSP), DataStore |
| Background work | WorkManager |
| Networking | supabase-kt (Auth, PostgREST, Storage, Functions) on Ktor OkHttp, kotlinx.serialization |
| Build | Gradle (Kotlin DSL), version catalog, convention plugins in `build-logic` |
| Android | minSdk 26, compileSdk/targetSdk 37 |
| Backend | Supabase: PostgreSQL, row-level security, Auth, Storage, Edge Functions (planned) |
| Testing | JUnit 4, Turbine, kotlinx-coroutines-test, AndroidX Test; pgTAP for the database |
| CI | GitHub Actions |

## Repository layout

```
handover/
├── android/                 Android app (Gradle multi-module project)
│   ├── app/                 Application, activity, navigation shell, DI wiring
│   ├── build-logic/         Gradle convention plugins
│   ├── core/                Shared modules (see below)
│   └── gradle/              Version catalog and wrapper
├── supabase/
│   ├── migrations/          PostgreSQL schema, RLS, functions and triggers
│   ├── tests/database/      pgTAP tests
│   └── config.toml          Local Supabase CLI settings
├── docs/                    Design documents
└── .github/                 CI workflows, issue and PR templates
```

`supabase/functions/` (Edge Functions) and `android/feature/*` modules are added in later milestones.

### Android modules

| Module | Responsibility |
|---|---|
| `app` | Application, activity, navigation shell, dependency wiring |
| `core:model` | Domain enums and models (pure Kotlin) |
| `core:common` | Errors (`AppError`, `RuleCode`), `Outcome`, dispatchers, clock and ID generation |
| `core:designsystem` | Theme (colours, type, spacing) and shared components |
| `core:database` | Room database: outbox for unsent writes, sync cursors |
| `core:network` | Supabase client and error mapping |
| `core:testing` | Test rules and fakes |

## Getting started

### Backend

Requirements: [Supabase CLI](https://supabase.com/docs/guides/cli); Docker for the local stack.

1. Create a project at [supabase.com](https://supabase.com) (or run locally with `supabase start`, which needs Docker).
2. Apply the migrations: `supabase link --project-ref <ref>` then `supabase db push`.
3. Run the database tests locally: `supabase test db`.

### Android

Requirements: Android Studio (latest stable), JDK 17 or newer (CI uses JDK 21), Android SDK platform 37.2.

1. Copy `android/local.properties.example` to `android/local.properties` and fill in `sdk.dir`,
   the Supabase URL and anon key, and the Google web client ID. Never put the service-role key in
   the app.
2. Open the `android/` folder in Android Studio and run the `app` configuration.

From the command line:

```bash
cd android
./gradlew assembleDebug                         # build
./gradlew testDebugUnitTest :core:model:test    # unit tests
./gradlew connectedDebugAndroidTest             # instrumented tests (device or emulator)
./gradlew lintDebug                             # lint
```

## Testing

| Suite | Command | Runs in CI |
|---|---|---|
| Android build, unit tests and lint | `cd android && ./gradlew assembleDebug testDebugUnitTest :core:model:test lintDebug` | Yes ([android.yml](.github/workflows/android.yml)) |
| Android instrumented tests | `cd android && ./gradlew connectedDebugAndroidTest` | No (needs a device or emulator) |
| Database lint | `supabase db lint --level warning --fail-on warning` | Yes ([supabase.yml](.github/workflows/supabase.yml)) |
| Database tests (pgTAP) | `supabase test db` | Yes ([supabase.yml](.github/workflows/supabase.yml)) |

Every new table needs, at minimum, a pgTAP test proving that a user of one organization can neither
read nor write another organization's rows. See [supabase/tests/README.md](supabase/tests/README.md).

## Roadmap

Phase 1 (MVP) is delivered in milestones, each reviewed before the next.

| Milestone | Scope | Status |
|---|---|---|
| M0 | Foundations: project structure, design system, CI, base schema, RLS, audit trail | Done |
| M1 | Authentication and organization setup | Next |
| M2 | Assets and QR codes | Planned |
| M3 | Handover engine (backend) | Planned |
| M4 | Handover flows (app) | Planned |
| M5 | Receipts, history, dashboard | Planned |
| M6 | MVP hardening | Planned |

Phase 2 (business features) and Phase 3 (commercial expansion) are outlined in
[section 6 of the proposal](docs/HANDOVER_PROPOSAL.md#6-development-roadmap).

## Contributing

Contributions are welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) and the
[Code of Conduct](CODE_OF_CONDUCT.md) first. Notable changes are listed in
[CHANGELOG.md](CHANGELOG.md).

## Security

Please do not report vulnerabilities in public issues. See [SECURITY.md](SECURITY.md).

## Documentation

- [docs/README.md](docs/README.md): documentation index
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): architecture overview
- [docs/HANDOVER_PROPOSAL.md](docs/HANDOVER_PROPOSAL.md): full technical design (schema, API, navigation, roadmap)

## License

[MIT](LICENSE) © 2026 Hassan Raza
