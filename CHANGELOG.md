# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project aims to follow [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

Work in progress towards 0.1.0. Milestone M0 (foundations) is complete; M1 (authentication and
organization setup) is next. No feature screens exist yet.

### Added

- Repository documentation: README, contributing guide, code of conduct, security policy,
  changelog, architecture overview and documentation index.
- GitHub issue forms, pull request template, CODEOWNERS and Dependabot configuration.
- Technical design document ([docs/HANDOVER_PROPOSAL.md](docs/HANDOVER_PROPOSAL.md)).

#### Milestone M0: foundations

**Android**

- Gradle multi-module project with a version catalog and convention plugins in `build-logic`
  (application, library, Compose, feature, Hilt, Room, JVM library).
- Modules `app`, `core:model`, `core:common`, `core:designsystem`, `core:database`,
  `core:network` and `core:testing`.
- `app`: Hilt application, single activity and a bottom-navigation shell with five top-level
  destinations (Home, Assets, Handovers, Activity, Profile). The destinations have no screens yet.
- `core:model`: domain enums that mirror the database enums, with wire-value mapping and tests.
- `core:common`: `Outcome`, `AppError` and `RuleCode` (server error codes), injectable
  dispatchers, `Clock` and `IdGenerator` for client-side `client_id` values.
- `core:designsystem`: Material 3 theme (colours, typography, spacing, status colours, light and
  dark) and shared components (buttons, text field, status chip, surfaces, loading/empty/error
  states).
- `core:database`: Room database with an outbox for unsent writes and per-table sync cursors,
  exported schema, and an instrumented DAO test.
- `core:network`: Supabase client configuration (Auth, PostgREST, Storage, Functions) and mapping
  of server errors to `AppError`, with tests.
- `core:testing`: main-dispatcher rule and time fakes.

**Supabase**

- Enum types for roles, statuses, conditions, handover types and plans.
- `private` schema helpers: random tokens, SHA-256, `updated_at` maintenance and a trigger that
  forbids mutation of append-only tables.
- Tenancy tables: `profiles`, `organizations`, `departments`, `organization_members`,
  `organization_invitations`, `locations`, `subscriptions`; profiles are created and kept in sync
  from `auth.users`.
- Row-level security on every table, membership and role helper functions, and column-level
  grants.
- Append-only `audit_logs` written by a generic trigger on business tables, with redaction of
  sensitive columns.
- pgTAP tests for the schema, cross-tenant isolation, audit trail and triggers.

**CI**

- GitHub Actions workflow for the Android build, unit tests and lint.
- GitHub Actions workflow for database lint and pgTAP tests.

[Unreleased]: https://github.com/hassan-pk/handover/commits/main
