# Handover

> Nothing changes hands without a record.

Handover records every transfer of a physical item between people: who gave what to whom, when,
and in what condition. Both sides confirm the transfer, and a receipt is generated automatically.

The full technical design is in [docs/HANDOVER_PROPOSAL.md](docs/HANDOVER_PROPOSAL.md).

## Repository layout

| Path | Contents |
|---|---|
| `android/` | Android app: Kotlin, Jetpack Compose, Material 3, Hilt, Room, WorkManager |
| `supabase/migrations/` | PostgreSQL schema, row-level security, functions and triggers |
| `supabase/tests/` | pgTAP tests for the database |
| `supabase/functions/` | Edge Functions (receipts, invitations, push, billing) |
| `docs/` | Design documents |

## Getting started

### Backend

1. Create a project at [supabase.com](https://supabase.com) (or run locally with `supabase start`, which needs Docker).
2. Apply the migrations: `supabase link --project-ref <ref>` then `supabase db push`.
3. Run the database tests locally: `supabase test db`.

### Android

Requirements: Android Studio (latest stable), JDK 17 or newer, Android SDK platform 37.2.

1. Copy `android/local.properties.example` to `android/local.properties` and fill in `sdk.dir`,
   the Supabase URL and anon key, and the Google web client ID.
2. Open the `android/` folder in Android Studio and run the `app` configuration.

From the command line:

```bash
cd android
./gradlew assembleDebug          # build
./gradlew testDebugUnitTest :core:model:test   # unit tests
./gradlew connectedDebugAndroidTest           # instrumented tests (device or emulator)
./gradlew lintDebug              # lint
```

## Android modules

| Module | Responsibility |
|---|---|
| `app` | Application, activity, navigation shell, dependency wiring |
| `core:model` | Domain enums and models (pure Kotlin) |
| `core:common` | Errors (`AppError`, `RuleCode`), `Outcome`, dispatchers, clock and ID generation |
| `core:designsystem` | Theme (colours, type, spacing) and shared components |
| `core:database` | Room database: outbox for unsent writes, sync cursors |
| `core:network` | Supabase client and error mapping |
| `core:testing` | Test rules and fakes |

Feature modules (`feature:*`) are added milestone by milestone.

## Status

| Milestone | Scope | State |
|---|---|---|
| M0 | Foundations: project structure, design system, CI, base schema, RLS, audit trail | Done |
| M1 | Authentication and organization setup | Next |
| M2 | Assets and QR codes | |
| M3 | Handover engine (backend) | |
| M4 | Handover flows (app) | |
| M5 | Receipts, history, dashboard | |
| M6 | MVP hardening | |
