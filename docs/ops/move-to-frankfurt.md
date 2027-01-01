# Moving the backend to Frankfurt

A Supabase project cannot change its region, so moving means a new project in Frankfurt
(`eu-central-1`) and pointing everything at it. Status: **the empty project `handover-eu` exists in Frankfurt; nothing uses it yet.** The old records are tests, so it starts fresh.

## Where things stand (1 January 2027)

The live project is in Singapore (`ap-southeast-1`), on the Free plan, and nearly empty: 3 accounts,
1 organization, 2 items, 2 completed handovers, 9 files (about 1 MB). No email provider (only
Supabase's own, 2 messages an hour), no Google sign-in, no push, no billing.

## Recommendation: start fresh, keep the old project as an archive

If those records are tests, starting fresh is the simplest and safest: nothing is copied, so nothing
can be copied wrongly, and testers sign up again. If a record matters, save its PDF receipt first.

If they must come along, do **not** improvise. Copy `auth.users` and `auth.identities`, the `public` tables and the
files with `pg_dump` and the Storage API into the prepared project, with triggers off, and compare
counts and receipt hashes. Accounts keep their ids and passwords; everyone signs in once more.

## Steps

1. **Owner decides:** start fresh or copy, and when. The Free plan allows two active projects, so the new one
   costs nothing. For real customers use the Pro plan: Free projects pause when unused and have no
   backups to restore from.
2. **Create and prepare the project** (about 15 minutes). Create `handover-eu` in `eu-central-1`, keep its
   database password in a password manager, then:

   ```bash
   node scripts/ops/setup-project.mjs --ref <new ref> --region eu-central-1 --web https://<Desk address>          # says what it would do
   node scripts/ops/setup-project.mjs --ref <new ref> --region eu-central-1 --web https://<Desk address> --apply
   ```

   The script refuses a project in another region or with data in it. It applies all migrations, creates a new
   receipt secret, sets up sign-in and deploys the functions. It needs `SUPABASE_ACCESS_TOKEN` and the Supabase CLI.
3. **Email:** set up Resend with a European sending region, and SMTP for sign-up emails ([email.md](email.md)).
   Without it, new users cannot confirm their address.
4. **Point the clients at it:** the Desk (`VITE_SUPABASE_URL`, `VITE_SUPABASE_ANON_KEY`), the website
   (`PUBLIC_SUPABASE_*`), and the GitHub secrets `SUPABASE_URL` and `SUPABASE_ANON_KEY` for the Android release.
   Testers must install a new APK: the address is part of the app.
5. **Try it for real** before telling anyone: sign up, confirm by email, create an organization, hand an item over
   between two phones, open the PDF receipt, lend an item to a guest through a signing link, and ask for early access on the
   website.
6. **Make yourself the owner of HQ:** `insert into public.platform_admins (user_id) select id from auth.users where email = '<your address>';`
7. **Switch off Singapore:** pause the old project once everything works. Delete it after 30 days, when nobody has missed anything.
   Deleting is final and takes its records and files with it.
8. **Papers:** change the data region in `docs/legal` and `docs/legal/DATA_SAFETY.md` to Frankfurt, Germany, run
   `npm run legal:sync` in `site/`, and sign Supabase's data processing agreement.

## Going back

Until step 7 the old project is untouched. To go back, point the clients at the old address again. Records made
in Frankfurt in the meantime would stay there, so decide on step 5's day, not later.

## What was tried

The script's database part ran on an empty local database twice (22 migrations, every table with row-level security,
5 private buckets), and it refuses the live project. The parts that talk to Supabase (secrets, sign-in settings, functions) have
not run yet; the first real run is step 2.
