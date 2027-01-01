# Documentation

| Document | Contents |
|---|---|
| [ARCHITECTURE.md](ARCHITECTURE.md) | Concise architecture overview: principles, system diagram, Android layers, sync, handover lifecycle, security model |
| [testing.md](testing.md) | Test pipeline: unit, Robolectric, pgTAP, Deno, web, and the emulator E2E job with Maestro flows; PASSED / FAILED / NOT RUN reporting |
| [web.md](web.md) | Web dashboard: pages, configuration, deployment |
| [api/](api) | API reference by area: assets, handovers, receipts, team, import/export, branding, account deletion, push, reports, billing |
| [android/](android) | Android guides: UI kit, assets and sync, handover flows, motion system |
| [release/](release) | Releasing and the Play Store checklist |
| [legal/](legal) | Privacy policy, terms of service, data safety (drafts with owner placeholders) |
| [ops/email.md](ops/email.md) | Owner setup for email: Resend (invitation emails), Supabase Auth SMTP, Vault and function secrets, Android App Links |
| [ops/move-to-frankfurt.md](ops/move-to-frankfurt.md) | Moving the backend from Singapore to an EU region: steps, script, going back |
| [HANDOVER_PROPOSAL.md](HANDOVER_PROPOSAL.md) | Full technical design: architecture, database schema, RLS, API (RPC, PostgREST, Edge Functions, Storage), navigation, roadmap M0 to M6, open questions |

## Proposal quick links

- [1. Technical architecture](HANDOVER_PROPOSAL.md#1-technical-architecture)
- [2. Project folder structure](HANDOVER_PROPOSAL.md#2-project-folder-structure)
- [3. Database schema](HANDOVER_PROPOSAL.md#3-database-schema)
- [4. API design](HANDOVER_PROPOSAL.md#4-api-design)
- [5. Screen navigation](HANDOVER_PROPOSAL.md#5-screen-navigation)
- [6. Development roadmap](HANDOVER_PROPOSAL.md#6-development-roadmap)
- [7. Open questions](HANDOVER_PROPOSAL.md#7-open-questions)

The proposal was written before implementation started. Where the code differs in detail (for
example, helper function names in the migrations), the code and its tests are authoritative.

## Elsewhere in the repository

- [../README.md](../README.md): project overview and getting started
- [../CONTRIBUTING.md](../CONTRIBUTING.md): workflow, code style and design rules for contributors
- [../SECURITY.md](../SECURITY.md): how to report vulnerabilities
- [../CHANGELOG.md](../CHANGELOG.md): notable changes
- [../supabase/tests/README.md](../supabase/tests/README.md): database tests
