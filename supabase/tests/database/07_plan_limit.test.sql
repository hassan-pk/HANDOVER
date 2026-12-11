-- Plan limits: lapsed or missing subscriptions fall back to the free tier, never to unlimited.
begin;
create extension if not exists pgtap with schema extensions;
select plan(6);

insert into auth.users (id, email) values ('00000000-0000-0000-0000-0000000000f1', 'plan@example.com');
insert into public.organizations (id, name, created_by) values
  ('0f000000-0000-0000-0000-000000000001', 'Org Plan', '00000000-0000-0000-0000-0000000000f1'),
  ('0f000000-0000-0000-0000-000000000002', 'Org No Subscription', '00000000-0000-0000-0000-0000000000f1');
insert into public.subscriptions (organization_id, tier, status)
  values ('0f000000-0000-0000-0000-000000000001', 'pro', 'active');

select is(private.plan_limit('0f000000-0000-0000-0000-000000000001', 'assets'), 250, 'active pro plan: 250 assets');

update public.subscriptions set status = 'grace_period' where organization_id = '0f000000-0000-0000-0000-000000000001';
select is(private.plan_limit('0f000000-0000-0000-0000-000000000001', 'members'), 10, 'grace period keeps the paid limits');

update public.subscriptions set status = 'expired' where organization_id = '0f000000-0000-0000-0000-000000000001';
select is(private.plan_limit('0f000000-0000-0000-0000-000000000001', 'assets'), 25, 'expired plan falls back to free assets');
select is(private.plan_limit('0f000000-0000-0000-0000-000000000001', 'members'), 3, 'expired plan falls back to free members');

select is(private.plan_limit('0f000000-0000-0000-0000-000000000002', 'assets'), 25, 'no subscription row means free limits');

update public.subscriptions set tier = 'enterprise', status = 'active' where organization_id = '0f000000-0000-0000-0000-000000000001';
select is(private.plan_limit('0f000000-0000-0000-0000-000000000001', 'assets'), null, 'active enterprise plan is unlimited');

select * from finish();
rollback;
