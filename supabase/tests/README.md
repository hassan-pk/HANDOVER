# Database tests

pgTAP tests for the schema, row-level security and triggers. Each file runs in a transaction and
rolls back, so tests never leave data behind.

```bash
supabase start        # local stack (needs Docker)
supabase test db      # runs every *.test.sql in tests/database
```

Every new table needs, at minimum, a test proving that a user of one organization can neither read
nor write another organization's rows.
