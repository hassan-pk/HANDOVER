-- Organization isolation and role-based permissions on tenancy tables.
begin;
create extension if not exists pgtap with schema extensions;
select plan(16);

-- Fixtures (as table owner): two organizations, A with an owner and a plain member, B with an owner.
insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-0000000000a1', 'owner-a@example.com', '{"full_name":"Olivia Owner"}'),
  ('00000000-0000-0000-0000-0000000000a2', 'member-a@example.com', '{}'),
  ('00000000-0000-0000-0000-0000000000b1', 'owner-b@example.com', '{"name":"Ben B"}');

insert into public.organizations (id, name, created_by) values
  ('0a000000-0000-0000-0000-000000000000', 'Org A', '00000000-0000-0000-0000-0000000000a1'),
  ('0b000000-0000-0000-0000-000000000000', 'Org B', '00000000-0000-0000-0000-0000000000b1');

insert into public.organization_members (organization_id, user_id, role) values
  ('0a000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000000a1', 'owner'),
  ('0a000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000000a2', 'member'),
  ('0b000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000000b1', 'owner');

insert into public.subscriptions (organization_id) values
  ('0a000000-0000-0000-0000-000000000000'), ('0b000000-0000-0000-0000-000000000000');
insert into public.departments (organization_id, name) values ('0b000000-0000-0000-0000-000000000000', 'B Secret Dept');

-- ── As the owner of A ──
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000000a1","role":"authenticated"}';

select results_eq('select name from public.organizations', $$values ('Org A')$$, 'owner of A sees only Org A');
select is_empty('select 1 from public.departments where organization_id = ''0b000000-0000-0000-0000-000000000000''',
  'owner of A cannot see departments of B');
select is((select count(*)::int from public.organization_members), 2, 'owner of A sees only the members of A');
select is((select count(*)::int from public.profiles), 2, 'owner of A sees profiles of colleagues only');
select is((select count(*)::int from public.subscriptions), 1, 'owner of A sees only the subscription of A');

select lives_ok(
  $$insert into public.departments (organization_id, name) values ('0a000000-0000-0000-0000-000000000000', 'Operations')$$,
  'owner can create a department in own organization');
select throws_ok(
  $$insert into public.departments (organization_id, name) values ('0b000000-0000-0000-0000-000000000000', 'Injected')$$,
  '42501', null, 'owner of A cannot create a department in B');

-- Updates hidden by RLS affect no rows; verified as table owner at the end.
update public.organizations set name = 'Hijacked' where id = '0b000000-0000-0000-0000-000000000000';

select throws_ok(
  $$update public.organizations set next_receipt_seq = 1000 where id = '0a000000-0000-0000-0000-000000000000'$$,
  '42501', null, 'receipt sequence cannot be changed directly');
select throws_ok(
  $$update public.organization_members set role = 'admin'$$,
  '42501', null, 'membership cannot be changed directly');
select throws_ok(
  $$select purchase_token from public.subscriptions$$,
  '42501', null, 'purchase tokens are not readable by app users');

-- ── As the plain member of A ──
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000000a2","role":"authenticated"}';

select throws_ok(
  $$insert into public.departments (organization_id, name) values ('0a000000-0000-0000-0000-000000000000', 'Sneaky')$$,
  '42501', null, 'members cannot create departments');
select throws_ok(
  $$insert into public.locations (organization_id, name) values ('0a000000-0000-0000-0000-000000000000', 'Shed')$$,
  '42501', null, 'members cannot create locations');
update public.profiles set full_name = 'Renamed' where id = '00000000-0000-0000-0000-0000000000a1';
update public.profiles set full_name = 'Max Member' where id = '00000000-0000-0000-0000-0000000000a2';

-- ── Anonymous ──
set local role anon;
set local request.jwt.claims = '{"role":"anon"}';
select throws_ok('select * from public.organizations', '42501', null, 'anonymous users cannot read organizations');

-- ── Verify the effect of the updates above, as table owner ──
reset role;
select is((select name from public.organizations where id = '0b000000-0000-0000-0000-000000000000'), 'Org B',
  'owner of A cannot rename B');
select is((select full_name from public.profiles where id = '00000000-0000-0000-0000-0000000000a1'), 'Olivia Owner',
  'members cannot edit another person''s profile');
select is((select full_name from public.profiles where id = '00000000-0000-0000-0000-0000000000a2'), 'Max Member',
  'members can edit their own profile');

select * from finish();
rollback;
