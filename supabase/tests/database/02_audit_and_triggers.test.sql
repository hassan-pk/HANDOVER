-- Profile creation on sign-up, updated_at maintenance, audit trail and its immutability.
begin;
create extension if not exists pgtap with schema extensions;
select plan(10);

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-0000000000c1', 'carol@example.com', '{"full_name":"  Carol Example "}'),
  ('00000000-0000-0000-0000-0000000000c2', 'dave.smith@example.com', '{}');

select is((select full_name from public.profiles where id = '00000000-0000-0000-0000-0000000000c1'), 'Carol Example',
  'profile is created at sign-up with the trimmed full name');
select is((select full_name from public.profiles where id = '00000000-0000-0000-0000-0000000000c2'), 'dave.smith',
  'profile falls back to the email local part');

update auth.users set email = 'carol@new.example.com' where id = '00000000-0000-0000-0000-0000000000c1';
select is((select email from public.profiles where id = '00000000-0000-0000-0000-0000000000c1'), 'carol@new.example.com',
  'profile email follows the auth email');

insert into public.organizations (id, name, created_by)
  values ('0c000000-0000-0000-0000-000000000000', 'Org C', '00000000-0000-0000-0000-0000000000c1');
insert into public.organization_members (organization_id, user_id, role)
  values ('0c000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000000c1', 'owner');
insert into public.subscriptions (organization_id, provider, purchase_token)
  values ('0c000000-0000-0000-0000-000000000000', 'google_play', 'secret-play-token');

select is(
  (select count(*)::int from public.audit_logs where organization_id = '0c000000-0000-0000-0000-000000000000' and action = 'insert'),
  3, 'inserts are audited');
select ok(
  (select bool_and(not (after ? 'purchase_token')) from public.audit_logs where entity_type = 'subscriptions'),
  'secrets are redacted from the audit trail');

-- updated_at moves and the change is audited as an update with before/after.
update public.organizations set updated_at = '2000-01-01', name = 'Org C Ltd' where id = '0c000000-0000-0000-0000-000000000000';
select ok((select updated_at > '2000-01-02' from public.organizations where id = '0c000000-0000-0000-0000-000000000000'),
  'updated_at is maintained by the database, not the client');
select is(
  (select before ->> 'name' || ' -> ' || (after ->> 'name') from public.audit_logs
   where entity_type = 'organizations' and action = 'update' order by id desc limit 1),
  'Org C -> Org C Ltd', 'updates record before and after');

-- No-op updates are not recorded.
update public.organizations set name = name where id = '0c000000-0000-0000-0000-000000000000';
select is((select count(*)::int from public.audit_logs where entity_type = 'organizations' and action = 'update'), 1,
  'no-op updates are not audited');

-- The audit log is append-only, even for the table owner.
select throws_ok('update public.audit_logs set action = ''tampered''', 'P0001', 'APPEND_ONLY', 'audit rows cannot be edited');
select throws_ok('delete from public.audit_logs', 'P0001', 'APPEND_ONLY', 'audit rows cannot be deleted');

select * from finish();
rollback;
