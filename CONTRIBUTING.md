# Contributing to Handover

Thank you for your interest in Handover. This document explains how to propose changes and the
rules every change must respect. By taking part you agree to follow the
[Code of Conduct](CODE_OF_CONDUCT.md).

Handover is in early development (see the [roadmap](README.md#roadmap)). Before starting on
anything larger than a small fix, please open an issue so the change can be discussed against the
design in [docs/HANDOVER_PROPOSAL.md](docs/HANDOVER_PROPOSAL.md).

## Reporting bugs and requesting features

- **Bugs:** open an issue with the *Bug report* form.
- **Features:** open an issue with the *Feature request* form. Handover is deliberately a focused
  utility for recording transfers of physical items, not an asset-management suite or ERP, so
  requests are weighed against that scope.
- **Security vulnerabilities:** do **not** open a public issue. Follow [SECURITY.md](SECURITY.md).

## Workflow

1. Fork the repository (or create a branch if you have write access).
2. Create a branch from `main` using the naming scheme below.
3. Make focused commits with clear messages.
4. Run the builds and tests locally.
5. Open a pull request against `main` and complete the checklist in the template.

### Branch naming

Use `<type>/<short-description>` in lowercase, with hyphens:

| Prefix | Use for |
|---|---|
| `feat/` | New functionality, e.g. `feat/asset-qr-label` |
| `fix/` | Bug fixes, e.g. `fix/outbox-retry-order` |
| `docs/` | Documentation only |
| `refactor/` | Code changes that neither fix a bug nor add a feature |
| `test/` | Adding or improving tests |
| `build/`, `ci/` | Build system, dependencies, CI workflows |
| `chore/` | Maintenance that fits nowhere else |

Milestone work may use the milestone in the name, e.g. `feat/m1-auth`.

### Commit messages

Follow the [Conventional Commits](https://www.conventionalcommits.org/) style:

```
<type>(<optional scope>): <summary in the imperative, max ~72 chars>

<optional body: what and why, wrapped at 72 characters>

<optional footer: Refs #123, BREAKING CHANGE: ...>
```

- Types: `feat`, `fix`, `docs`, `refactor`, `test`, `build`, `ci`, `chore`, `perf`.
- Scopes are optional; useful ones are `android`, `db`, `ci`, or a module name such as
  `core-database`.
- Examples: `feat(db): add submit_handover RPC`, `fix(android): keep outbox order after retry`.

## Code style

- **Kotlin:** follow the official
  [Kotlin coding conventions](https://kotlinlang.org/docs/coding-conventions.html)
  (`kotlin.code.style=official`). Formatting basics (UTF-8, LF line endings, 4-space indent,
  140-column limit for Kotlin) are defined in [.editorconfig](.editorconfig); make sure your editor
  honours it.
- **Compose:** stateless composables with state hoisted to a `ViewModel`; one `Screen` and
  `ViewModel` per route; `UiState` flows down and events flow up. Use the components and tokens in
  `core:designsystem` rather than raw Material values. Status is always shown with text, never
  colour alone.
- **Modules:** feature modules must not reach into Room or the network layer directly; go through
  repositories. Keep `core:model` pure Kotlin.
- **SQL:** lowercase keywords, 2-space indent, schema-qualified names (`public.`, `private.`). One
  new timestamped file per migration in `supabase/migrations/`; never edit a migration that has
  already been merged.
- **Dependencies:** add versions only to `android/gradle/libs.versions.toml`. No analytics SDKs.

## Building and testing

### Android

Requirements: JDK 17 or newer, Android SDK platform 37.2. Copy
`android/local.properties.example` to `android/local.properties` first.

```bash
cd android
./gradlew assembleDebug testDebugUnitTest :core:model:test lintDebug   # what CI runs
./gradlew connectedDebugAndroidTest                                    # instrumented tests (device or emulator)
```

### Database

Requirements: Supabase CLI and Docker.

```bash
supabase start                                       # local stack
supabase db lint --level warning --fail-on warning   # what CI runs
supabase test db                                     # pgTAP tests
```

## Design rules contributors must respect

These come from the technical design and are enforced in review. A pull request that breaks one
of them will not be merged, even if it works.

1. **The server is the only authority on transfer state.** Only Postgres functions (RPC) may move
   a handover to `completed`, change who holds an asset, or write history. The app may draft,
   capture and queue, nothing more.
2. **Clients never write ledger tables directly.** `handovers`, `handover_acknowledgements`,
   `asset_assignments`, `asset_history`, `audit_logs` and `subscriptions` are written only by RPCs,
   triggers or Edge Functions. Do not grant `insert`/`update`/`delete` on them to `authenticated`.
3. **Every new table needs row-level security and a cross-tenant pgTAP test.** It must have
   `organization_id` (if it is tenant data), RLS enabled, explicit grants, and a test proving a
   user of one organization can neither read nor write another organization's rows.
4. **Records are append-only.** Finalized handovers, acknowledgements, photos, history and audit
   rows are never updated or deleted. Corrections are new records. Enforce this with triggers, not
   only app code.
5. **Writes are idempotent on `client_id`.** Every client-originated write carries a
   client-generated UUID, and server functions return the existing row when they see a known
   `client_id`.
6. **Room is the single source of truth for the UI.** Screens read from Room; the network fills
   Room and drains the outbox.
7. **No mock or placeholder functionality.** Do not ship fake data, stubbed buttons or screens
   that pretend to work. If something is not ready, leave it out.
8. **Secrets stay on the server.** The app ships only the Supabase anon key. Service-role keys and
   other secrets belong in Edge Function secrets, never in the app or the repository.

## Pull request checklist

Before requesting review, confirm that:

- [ ] The change is focused and linked to an issue where one exists.
- [ ] Android: `./gradlew assembleDebug testDebugUnitTest :core:model:test lintDebug` passes.
- [ ] Database: `supabase test db` passes (if SQL changed).
- [ ] New logic has unit tests (ViewModels, repositories, use cases) or pgTAP tests (SQL).
- [ ] Every new table has RLS and a cross-tenant pgTAP test.
- [ ] No direct client writes to ledger tables; state changes go through RPC.
- [ ] New client writes carry a `client_id` and are idempotent.
- [ ] Screens handle loading, empty, error and offline states.
- [ ] No mock or placeholder functionality, and no secrets committed.
- [ ] Documentation and [CHANGELOG.md](CHANGELOG.md) are updated where relevant.

## License

By contributing, you agree that your contributions will be licensed under the
[MIT License](LICENSE).
