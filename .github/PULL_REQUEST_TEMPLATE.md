## Summary

<!-- What does this change do, and why? -->

Closes #

## Type of change

- [ ] Bug fix
- [ ] New feature
- [ ] Refactor
- [ ] Database migration
- [ ] Build / CI
- [ ] Documentation

## How was this tested?

<!-- Commands run, devices or emulators used, pgTAP tests added. -->

## Checklist

- [ ] Android: `./gradlew assembleDebug testDebugUnitTest :core:model:test lintDebug` passes.
- [ ] Database: `supabase test db` passes (if SQL changed).
- [ ] New logic has unit tests or pgTAP tests.
- [ ] Every new table has RLS and a cross-tenant pgTAP test.
- [ ] Transfer state changes only through server functions; no client writes to ledger tables.
- [ ] New client writes carry a `client_id` and are idempotent.
- [ ] Completed records stay append-only.
- [ ] Screens handle loading, empty, error and offline states.
- [ ] No mock or placeholder functionality, and no secrets committed.
- [ ] Documentation and `CHANGELOG.md` updated where relevant.

## Screenshots

<!-- For UI changes, before and after. Delete this section otherwise. -->
