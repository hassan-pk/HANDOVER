-- Phase 3: custom branding (organizations.brand_color / logo_path, org-branding bucket, Pro gating).
begin;
create extension if not exists pgtap with schema extensions;
select plan(50);

-- ── Fixtures (as table owner) ──
-- Org P (pro): owner p1, admin p2, member p3. Org F (free): owner f1. Org Q (pro): owner q1.
-- Org D: was pro and set branding, then the subscription expired. Org N: no subscription row. Owner f1.
insert into auth.users (id, email) values
  ('00000000-0000-0000-0000-0000000009a1', 'brand-owner-p@example.com'),
  ('00000000-0000-0000-0000-0000000009a2', 'brand-admin-p@example.com'),
  ('00000000-0000-0000-0000-0000000009a3', 'brand-member-p@example.com'),
  ('00000000-0000-0000-0000-0000000009f1', 'brand-owner-f@example.com'),
  ('00000000-0000-0000-0000-0000000009b1', 'brand-owner-q@example.com');

insert into public.organizations (id, name, created_by) values
  ('a9000000-0000-0000-0000-000000000000', 'Org P', '00000000-0000-0000-0000-0000000009a1'),
  ('f9000000-0000-0000-0000-000000000000', 'Org F', '00000000-0000-0000-0000-0000000009f1'),
  ('b9000000-0000-0000-0000-000000000000', 'Org Q', '00000000-0000-0000-0000-0000000009b1'),
  ('d9000000-0000-0000-0000-000000000000', 'Org D', '00000000-0000-0000-0000-0000000009f1'),
  ('e9000000-0000-0000-0000-000000000000', 'Org N', '00000000-0000-0000-0000-0000000009f1');
insert into public.organization_members (organization_id, user_id, role) values
  ('a9000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000009a1', 'owner'),
  ('a9000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000009a2', 'admin'),
  ('a9000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000009a3', 'member'),
  ('f9000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000009f1', 'owner'),
  ('b9000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000009b1', 'owner'),
  ('d9000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000009f1', 'owner'),
  ('e9000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000009f1', 'owner');
insert into public.subscriptions (organization_id, tier, status) values
  ('a9000000-0000-0000-0000-000000000000', 'pro', 'active'),
  ('f9000000-0000-0000-0000-000000000000', 'free', 'active'),
  ('b9000000-0000-0000-0000-000000000000', 'pro', 'active'),
  ('d9000000-0000-0000-0000-000000000000', 'pro', 'active');
update public.organizations set brand_color = '#112233', logo_path = 'd9000000-0000-0000-0000-000000000000/logo.png'
  where id = 'd9000000-0000-0000-0000-000000000000';
update public.subscriptions set status = 'expired' where organization_id = 'd9000000-0000-0000-0000-000000000000';
insert into storage.objects (bucket_id, name) values ('org-branding', 'd9000000-0000-0000-0000-000000000000/logo.png');

-- ══ Schema, tiers, bucket ══
select has_column('public', 'organizations', 'brand_color', 'organizations.brand_color exists');
select ok(has_column_privilege('authenticated', 'public.organizations', 'brand_color', 'UPDATE'),
  'authenticated may update brand_color (RLS limits it to owners and admins)');
select ok(not has_function_privilege('anon', 'public.organization_branding(uuid)', 'EXECUTE'),
  'anon cannot execute organization_branding');
select is(private.effective_tier('a9000000-0000-0000-0000-000000000000'), 'pro'::public.plan_tier, 'active pro is pro');
select is(private.effective_tier('d9000000-0000-0000-0000-000000000000'), 'free'::public.plan_tier, 'expired pro is free');
select is(private.effective_tier('e9000000-0000-0000-0000-000000000000'), 'free'::public.plan_tier, 'no subscription is free');
update public.subscriptions set status = 'grace_period' where organization_id = 'b9000000-0000-0000-0000-000000000000';
select is(private.effective_tier('b9000000-0000-0000-0000-000000000000'), 'pro'::public.plan_tier, 'grace period keeps pro');
select results_eq(
  $$select public, file_size_limit, allowed_mime_types from storage.buckets where id = 'org-branding'$$,
  $$values (false, 1048576::bigint, array['image/png', 'image/jpeg', 'image/webp'])$$,
  'org-branding is private, 1 MB, PNG/JPEG/WebP only (no SVG)');
select is((select count(*)::int from pg_policies where schemaname = 'storage' and tablename = 'objects'
           and policyname = 'org_branding_objects_update' and cmd = 'UPDATE'), 1,
  'logos can be replaced in place (update policy exists)');
select ok(not exists (select 1 from storage.buckets where id = 'org-branding' and 'image/svg+xml' = any (allowed_mime_types)),
  'SVG logos are not accepted');

-- ══ Free plan: setting branding is refused ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000009f1","role":"authenticated"}';
select throws_ok(
  $$update public.organizations set brand_color = '#1A73E8' where id = 'f9000000-0000-0000-0000-000000000000'$$,
  'P0001', 'PLAN_FEATURE_UNAVAILABLE', 'free plan cannot set a brand colour');
select throws_ok(
  $$update public.organizations set logo_path = 'f9000000-0000-0000-0000-000000000000/logo.png' where id = 'f9000000-0000-0000-0000-000000000000'$$,
  'P0001', 'PLAN_FEATURE_UNAVAILABLE', 'free plan cannot set a logo');
select throws_ok(
  $$update public.organizations set brand_color = '#1A73E8' where id = 'e9000000-0000-0000-0000-000000000000'$$,
  'P0001', 'PLAN_FEATURE_UNAVAILABLE', 'an organization without a subscription cannot set branding');
select throws_ok(
  $$update public.organizations set brand_color = '#445566' where id = 'd9000000-0000-0000-0000-000000000000'$$,
  'P0001', 'PLAN_FEATURE_UNAVAILABLE', 'a lapsed plan cannot change its branding');
select lives_ok(
  $$update public.organizations set name = 'Org D renamed' where id = 'd9000000-0000-0000-0000-000000000000'$$,
  'other settings stay editable while old branding is kept after a downgrade');
select lives_ok(
  $$update public.organizations set brand_color = '#112233', logo_path = 'd9000000-0000-0000-0000-000000000000/logo.png'
    where id = 'd9000000-0000-0000-0000-000000000000'$$,
  're-saving unchanged branding values is not a change');
select lives_ok(
  $$update public.organizations set brand_color = null where id = 'd9000000-0000-0000-0000-000000000000'$$,
  'free plan can clear the brand colour');
select lives_ok(
  $$update public.organizations set logo_path = '' where id = 'd9000000-0000-0000-0000-000000000000'$$,
  'free plan can clear the logo (blank becomes null)');
select results_eq(
  $$select brand_color, logo_path from public.organizations where id = 'd9000000-0000-0000-0000-000000000000'$$,
  $$values (null::text, null::text)$$,
  'branding is cleared');

-- Storage on a free plan.
set local storage.allow_delete_query = 'true';
select throws_ok(
  $$insert into storage.objects (bucket_id, name) values ('org-branding', 'f9000000-0000-0000-0000-000000000000/logo.png')$$,
  '42501', null, 'free plan cannot upload a logo');
select lives_ok(
  $$delete from storage.objects where bucket_id = 'org-branding' and name = 'd9000000-0000-0000-0000-000000000000/logo.png'$$,
  'a downgraded owner can delete the old logo');
reset role;
select is((select count(*)::int from storage.objects where name like 'd9000000%'), 0, 'the old logo is gone');
set local role authenticated;

-- ══ Pro plan ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000009a1","role":"authenticated"}';
select lives_ok(
  $$update public.organizations set brand_color = ' #1a73e8 ' where id = 'a9000000-0000-0000-0000-000000000000'$$,
  'pro owner sets a brand colour');
select is((select brand_color from public.organizations where id = 'a9000000-0000-0000-0000-000000000000'), '#1A73E8',
  'the colour is trimmed and stored in upper case');
select throws_ok(
  $$update public.organizations set brand_color = '#12345' where id = 'a9000000-0000-0000-0000-000000000000'$$,
  'P0001', 'VALIDATION_FAILED', 'a 5-digit colour is rejected');
select throws_ok(
  $$update public.organizations set brand_color = 'red' where id = 'a9000000-0000-0000-0000-000000000000'$$,
  'P0001', 'VALIDATION_FAILED', 'a colour name is rejected');
select throws_ok(
  $$update public.organizations set brand_color = '#GGHHII' where id = 'a9000000-0000-0000-0000-000000000000'$$,
  'P0001', 'VALIDATION_FAILED', 'non-hex digits are rejected');

select lives_ok(
  $$update public.organizations set logo_path = 'a9000000-0000-0000-0000-000000000000/logo.png' where id = 'a9000000-0000-0000-0000-000000000000'$$,
  'pro owner sets the logo path');
select throws_ok(
  $$update public.organizations set logo_path = 'b9000000-0000-0000-0000-000000000000/logo.png' where id = 'a9000000-0000-0000-0000-000000000000'$$,
  'P0001', 'VALIDATION_FAILED', 'a logo in another organization''s folder is rejected');
select throws_ok(
  $$update public.organizations set logo_path = 'a9000000-0000-0000-0000-000000000000/logo.svg' where id = 'a9000000-0000-0000-0000-000000000000'$$,
  'P0001', 'VALIDATION_FAILED', 'an SVG logo path is rejected');
select throws_ok(
  $$update public.organizations set logo_path = 'a9000000-0000-0000-0000-000000000000/brand/logo.png' where id = 'a9000000-0000-0000-0000-000000000000'$$,
  'P0001', 'VALIDATION_FAILED', 'a nested logo path is rejected');
select throws_ok(
  $$update public.organizations set logo_path = 'https://example.com/logo.png' where id = 'a9000000-0000-0000-0000-000000000000'$$,
  'P0001', 'VALIDATION_FAILED', 'a URL is not a logo path');

-- Admin may edit, member may not, other organizations may not.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000009a2","role":"authenticated"}';
select lives_ok(
  $$update public.organizations set brand_color = '#00AA00' where id = 'a9000000-0000-0000-0000-000000000000'$$,
  'pro admin sets the brand colour');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000009a3","role":"authenticated"}';
update public.organizations set brand_color = '#FF0000' where id = 'a9000000-0000-0000-0000-000000000000';
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000009b1","role":"authenticated"}';
update public.organizations set brand_color = '#0000FF' where id = 'a9000000-0000-0000-0000-000000000000';
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000009a3","role":"authenticated"}';
select is((select brand_color from public.organizations where id = 'a9000000-0000-0000-0000-000000000000'), '#00AA00',
  'members and other organizations cannot change the brand colour (RLS)');

-- ══ organization_branding ══
select is(public.organization_branding('a9000000-0000-0000-0000-000000000000') - 'organization_id',
  '{"tier":"pro","enabled":true,"logo_path":"a9000000-0000-0000-0000-000000000000/logo.png","brand_color":"#00AA00"}'::jsonb,
  'members read the effective branding of a pro organization');
select throws_ok($$select public.organization_branding('f9000000-0000-0000-0000-000000000000')$$,
  'P0001', 'NOT_AUTHORIZED', 'non-members cannot read another organization''s branding');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000009f1","role":"authenticated"}';
select is(public.organization_branding('f9000000-0000-0000-0000-000000000000') ->> 'enabled', 'false',
  'branding is disabled on the free plan');

-- ══ Storage policies (pro) ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000009a2","role":"authenticated"}';
select lives_ok(
  $$insert into storage.objects (bucket_id, name) values ('org-branding', 'a9000000-0000-0000-0000-000000000000/logo.png')$$,
  'pro admin uploads the logo into the organization folder');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000009a1","role":"authenticated"}';
select lives_ok(
  $$insert into storage.objects (bucket_id, name) values ('org-branding', 'a9000000-0000-0000-0000-000000000000/logo.webp')$$,
  'pro owner uploads a WebP logo');
select throws_ok(
  $$insert into storage.objects (bucket_id, name) values ('org-branding', 'a9000000-0000-0000-0000-000000000000/banner.png')$$,
  '42501', null, 'only logo.<ext> can be uploaded');
select throws_ok(
  $$insert into storage.objects (bucket_id, name) values ('org-branding', 'a9000000-0000-0000-0000-000000000000/logo.svg')$$,
  '42501', null, 'an SVG object name is refused');
select throws_ok(
  $$insert into storage.objects (bucket_id, name) values ('org-branding', 'b9000000-0000-0000-0000-000000000000/logo.png')$$,
  '42501', null, 'cannot upload into another organization''s folder');
select throws_ok(
  $$insert into storage.objects (bucket_id, name) values ('org-branding', 'not-a-uuid/logo.png')$$,
  '42501', null, 'a malformed folder is denied');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000009a3","role":"authenticated"}';
select throws_ok(
  $$insert into storage.objects (bucket_id, name) values ('org-branding', 'a9000000-0000-0000-0000-000000000000/logo.jpg')$$,
  '42501', null, 'members cannot upload a logo');
select is((select count(*)::int from storage.objects where bucket_id = 'org-branding'), 2, 'members can read their organization''s logos');
delete from storage.objects where bucket_id = 'org-branding';
select is((select count(*)::int from storage.objects where bucket_id = 'org-branding'), 2, 'members cannot delete logos');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000009b1","role":"authenticated"}';
select is((select count(*)::int from storage.objects where bucket_id = 'org-branding'), 0, 'other organizations cannot read the logos');
delete from storage.objects where bucket_id = 'org-branding';

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000009a2","role":"authenticated"}';
select is((select count(*)::int from storage.objects where bucket_id = 'org-branding'), 2, 'other organizations cannot delete the logos');
select lives_ok(
  $$delete from storage.objects where bucket_id = 'org-branding' and name like '%/logo.webp'$$,
  'admin deletes a logo');
select is((select count(*)::int from storage.objects where bucket_id = 'org-branding'), 1, 'one logo is left');

select * from finish();
rollback;
