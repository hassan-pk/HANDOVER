# Handover

> Nothing changes hands without a record.

[![Android CI](https://github.com/hassan-pk/handover/actions/workflows/android.yml/badge.svg)](https://github.com/hassan-pk/handover/actions/workflows/android.yml)
[![Database CI](https://github.com/hassan-pk/handover/actions/workflows/supabase.yml/badge.svg)](https://github.com/hassan-pk/handover/actions/workflows/supabase.yml)
[![Web CI](https://github.com/hassan-pk/handover/actions/workflows/web.yml/badge.svg)](https://github.com/hassan-pk/handover/actions/workflows/web.yml)
[![Android E2E](https://github.com/hassan-pk/handover/actions/workflows/android-e2e.yml/badge.svg)](https://github.com/hassan-pk/handover/actions/workflows/android-e2e.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.5-7F52FF.svg?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![minSdk 26](https://img.shields.io/badge/minSdk-26-3DDC84.svg?logo=android&logoColor=white)](https://developer.android.com/about/versions/oreo)

Handover is an Android app with a Supabase backend that records every transfer of a physical item
between people: **who gave what to whom, when, and in what condition**. Both sides confirm the
transfer, and the server keeps a tamper-evident record with a receipt.

> **Project status: MVP feature-complete, in device testing.** Milestones M0 to M5 and the Phase 2
> and Phase 3 backend features are implemented and merged. Testers install optimized "preview"
> APKs; the app is not on Google Play yet. See the [roadmap](#roadmap) and
> [what still needs the owner](#before-launch).

## What is Handover

Handover is a focused utility, not an asset-management suite or an ERP. It answers one question
reliably: *who has this item right now, and how did it get there?*

Typical uses:

- An IT team issues a laptop to a new employee and takes it back when they leave.
- A site manager lends power tools to a crew and checks them back in at the end of the job.
- An office hands out building keys or access cards and needs to know who holds each one.
- A team passes shared equipment (cameras, test devices) from one person to the next.

## Features

| Area | Status |
|---|---|
| Email sign-up and sign-in, organizations, departments, roles | Done |
| Invitations: emailed link, web landing page, one-step join (set a password and you're in), App Links | Done; emails need an email provider ([setup](docs/ops/email.md)) |
| Asset register with photos, QR labels (share and print) and an in-app QR scanner | Done |
| Handover engine: issue, transfer, return; receiver accepts or rejects; conflicts and expiry | Done |
| Handover flows in the app: inspection, condition, photos, notes, problems, drawn or typed signature | Done |
| Server-generated PDF receipts with a SHA-256 hash; asset history | Done |
| Offline-first: Room database, outbox with idempotent `client_id`, background sync | Done |
| Web dashboard: assets, handovers, team, reports, import/export, branding, labels | Done ([live](https://handover-web-brown.vercel.app)) |
| Account deletion (keeps the ledger, anonymizes the person) | Done |
| App design in light and dark, large text, screen reader support | Done ([UI kit](docs/android/ui-kit.md)) |
| Physically based motion system, with a reduced-motion mode | Done ([docs](docs/android/motion.md)) |
| Push notifications | Server side built; the Android app does not receive push yet. |
| Paid plans with Google Play Billing | Built; needs a Play Console account to deploy |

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
| Language | Kotlin 2.5 |
| UI | Jetpack Compose, Material 3, Navigation Compose (type-safe routes) |
| Dependency injection | Hilt |
| Local storage | Room (KSP), DataStore |
| Background work | WorkManager |
| Networking | supabase-kt (Auth, PostgREST, Storage, Functions) on Ktor OkHttp, kotlinx.serialization |
| Build | Gradle (Kotlin DSL), version catalog, convention plugins in `build-logic` |
| Android | minSdk 26, compileSdk/targetSdk 37 |
| Backend | Supabase: PostgreSQL, row-level security, Auth, Storage, Edge Functions |
| Testing | JUnit 4, Turbine, kotlinx-coroutines-test, Robolectric, AndroidX Test, Maestro; pgTAP for the database |
| CI | GitHub Actions |

## Repository layout

```
handover/
├── android/                 Android app (Gradle multi-module project)
│   ├── app/                 Application, activity, navigation, DI wiring, build types
│   ├── build-logic/         Gradle convention plugins
│   ├── core/                Shared modules (see below)
│   ├── feature/             Feature modules (see below)
│   └── gradle/              Version catalog and wrapper
├── supabase/
│   ├── migrations/          PostgreSQL schema, RLS, RPCs, triggers, cron
│   ├── functions/           Edge Functions (Deno): receipts, invitations, account deletion, push, billing
│   ├── tests/database/      pgTAP tests
│   └── config.toml          Local Supabase CLI settings
├── web/                     Web dashboard (React, Vite, TypeScript, Tailwind), deployed on Vercel
├── .maestro/                End-to-end UI flows (Maestro)
├── scripts/e2e/             Emulator E2E pipeline: local stack, seeding, runners, report
├── docs/                    Design, API, Android, testing, operations and release documents
├── store/                   Play Store listing text
└── .github/                 CI workflows, issue and PR templates
```

### Android modules

| Module | Responsibility |
|---|---|
| `app` | Application, activity, navigation, dependency wiring |
| `core:model` | Domain models and enums (pure Kotlin) |
| `core:common` | Errors (`AppError`, `RuleCode`), `Outcome`, dispatchers, clock and ID generation |
| `core:designsystem` | Theme, components and the motion system (springs, transitions) |
| `core:ui` | Shared screen pieces: handover thread, printed receipt, signature pad, condition scale, messages |
| `core:database` | Room database: entities, DAOs, outbox, sync cursors, migrations |
| `core:network` | Supabase client, remote data sources and error mapping |
| `core:data` | Repositories, outbox processing, pull sync, WorkManager scheduling |
| `core:camera` | CameraX preview, QR scanning (ML Kit), QR generation, labels, photo capture |
| `core:testing` | Test rules and fakes |
| `feature:onboarding`, `feature:auth` | First-run screens, sign-up, sign-in, password reset |
| `feature:organization` | Create organization, invite, join, members |
| `feature:assets` | Asset list, details, add and edit, QR labels |
| `feature:scanner` | Full-screen QR scanner and `handover://a/<token>` links |
| `feature:handover` | Create, respond to and view handovers; history; success screen |
| `feature:profile` | Profile, settings, account deletion |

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
./gradlew assembleDebug                         # debug build (slow at runtime; for development)
./gradlew assemblePreview                       # optimized tester build (R8, debug-signed)
./gradlew testDebugUnitTest :core:model:test    # unit tests
./gradlew connectedDebugAndroidTest             # instrumented tests (device or emulator)
./gradlew lintDebug                             # lint
```

## Testing

| Suite | Command | Runs in CI |
|---|---|---|
| Android build, unit and Robolectric tests, lint | `cd android && ./gradlew assembleDebug testDebugUnitTest :core:model:test lintDebug` | Yes ([android.yml](.github/workflows/android.yml)) |
| Android end to end: instrumented tests and Maestro flows on an emulator, against a local Supabase stack, using the preview build | see [docs/testing.md](docs/testing.md) | Yes ([android-e2e.yml](.github/workflows/android-e2e.yml)) |
| Database lint | `supabase db lint --level warning --fail-on warning` | Yes ([supabase.yml](.github/workflows/supabase.yml)) |
| Database tests (pgTAP) | `supabase test db` | Yes ([supabase.yml](.github/workflows/supabase.yml)) |
| Edge Functions | `cd supabase/functions && deno task check && deno test` | Yes ([supabase.yml](.github/workflows/supabase.yml)) |
| Web lint, typecheck, tests, build | `cd web && npm run lint && npm run typecheck && npm test && npm run build` | Yes ([web.yml](.github/workflows/web.yml)) |

A test counts as passed only when a test report lists it as passing; a successful compile is never
counted. The E2E job summary marks every test PASSED, FAILED or NOT RUN, and uploads screenshots,
logcat and backend logs.

Every new table needs, at minimum, a pgTAP test proving that a user of one organization can neither
read nor write another organization's rows. See [supabase/tests/README.md](supabase/tests/README.md).

## Roadmap

| Milestone | Scope | Status |
|---|---|---|
| M0 | Foundations: project structure, design system, CI, base schema, RLS, audit trail | Done |
| M1 | Authentication and organization setup | Done |
| M2 | Assets and QR codes | Done |
| M3 | Handover engine (backend) | Done |
| M4 | Handover flows (app) | Done |
| M5 | Receipts, history, web dashboard | Done |
| M6 | MVP hardening: automated E2E testing, performance, polish | In progress |
| Phase 2 | Team management, push notifications, reports | Done, except push: server side built; the Android app does not receive push yet. |
| Phase 3 | Import/export, branding, billing | Done (billing needs Play Console) |

### Before launch

These need the project owner and cannot be done from the repository:

- An email provider for invitation and sign-up emails ([docs/ops/email.md](docs/ops/email.md)).
- A release signing key and the final application ID; their fingerprints go into
  `web/config/android-app-links.json` for App Links.
- A Firebase project (push notifications) and a Google Play Console account (billing, release).
- Final legal texts ([docs/legal](docs/legal)) and the Play listing ([store/listing](store/listing)).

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
- [docs/testing.md](docs/testing.md): test pipeline, Maestro flows, running E2E locally
- [docs/web.md](docs/web.md): web dashboard
- [docs/release/RELEASING.md](docs/release/RELEASING.md): building and publishing releases

## License

[MIT](LICENSE) © 2026 Hassan Raza
