# Custom branding API (Phase 3)

An organization's logo and brand colour, shown on PDF receipts and in the web dashboard. Custom
branding is a **Pro plan feature** (Pro, Business and Enterprise). The source of truth is
`supabase/migrations/20261216000001_import_branding.sql`. Its pgTAP tests are in
`supabase/tests/database/09_branding.test.sql`.

Errors use the format described in [assets.md](assets.md#errors).

## Columns on `organizations`

| Column | Type | Readable | Update | Notes |
|---|---|---|---|---|
| `logo_path` | text | members | owner/admin | Object name in the `org-branding` bucket: `{organization_id}/logo.png`, `.jpg`, `.jpeg` or `.webp` (lower-case extension). Any other value raises `VALIDATION_FAILED`. Blank becomes `null`. |
| `brand_color` | text | members | owner/admin | `#RRGGBB` hex colour, for example `#1A73E8`. Trimmed and stored in upper case. Any other value raises `VALIDATION_FAILED`. Blank becomes `null`. |

Update with `PATCH /rest/v1/organizations?id=eq.{org}`. The existing `organizations_update` policy
limits updates to owners and admins. For anyone else the update matches 0 rows and does not raise.

## Plan gating

The effective plan tier is the subscription's tier while its status is `active` or `grace_period`,
otherwise `free` (the same rule as the plan limits).

- **Setting** `logo_path` or `brand_color` to a new non-null value on an organization whose effective
  tier is `free` raises `PLAN_FEATURE_UNAVAILABLE` (`details`: "Custom branding requires the Pro plan.").
  This is enforced by a trigger, so it applies to every caller, the service role included.
- **Clearing** them (setting `null` or blank) is always allowed.
- **After a downgrade** the stored values are kept, so they come back if the organization upgrades
  again, and other settings stay editable. They must not be shown while the plan is free: renderers
  use `organization_branding` below, which reports `enabled: false`.

Uploading or replacing a logo file also needs a paid tier (storage policy). Deleting one does not, so a
downgraded organization can clean up.

## RPC: `organization_branding(p_organization_id uuid) → jsonb`

`POST /rest/v1/rpc/organization_branding` with `{"p_organization_id":"uuid"}`. Members only (otherwise
`NOT_AUTHORIZED`).

```json
{"organization_id":"uuid","tier":"pro","enabled":true,"logo_path":"uuid/logo.png","brand_color":"#1A73E8"}
```

Show the logo and colour only when `enabled` is `true`. Otherwise use the default Handover styling.
The receipt generator (service role) applies the same rule: branding is used only while the
effective tier is not `free`.

## Storage: bucket `org-branding`

- Private bucket. Size limit **1 MB**. Allowed MIME types: `image/png`, `image/jpeg`, `image/webp`.
- **SVG is not allowed.** An SVG file can contain script and external references; served to the web
  dashboard it would be a stored cross-site-scripting vector, and it cannot be embedded safely in a PDF
  without rasterizing. Convert vector logos to PNG on the client.
- Object name: exactly `{organization_id}/logo.png`, `logo.jpg`, `logo.jpeg` or `logo.webp`. Any other
  name is refused.

| Operation | Who |
|---|---|
| Read (download / signed URL) | Active members of the organization in the first path segment |
| Upload (insert) | Owner or admin of that organization, while the plan is Pro or higher |
| Replace (update / upsert) | Owner or admin, while the plan is Pro or higher |
| Delete | Owner or admin, on any plan |

### Uploading or replacing a logo

The path is fixed, so a logo is **replaced in place**: upload with `upsert: true` (`x-upsert: true`),
which needs the update policy. Then set `organizations.logo_path` to the same object name. If the
extension changes (for example from `logo.png` to `logo.webp`), set the new `logo_path` and delete the
old object.

1. Resize on the client (for example, at most 512 px on the long side) and keep the file under 1 MB.
2. `POST /storage/v1/object/org-branding/{org}/logo.png` with `x-upsert: true`.
3. `PATCH /rest/v1/organizations?id=eq.{org}` with `{"logo_path":"{org}/logo.png"}`.

Because replacing a logo keeps its name, clients must not cache it by path alone. Use the object's
`updated_at` (or ETag) from the Storage API as a cache key, and show it through short-lived signed URLs.

### Removing a logo

`PATCH` `{"logo_path":null}`, then delete the object.
