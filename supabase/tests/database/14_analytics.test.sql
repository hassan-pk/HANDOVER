-- Phase 3 analytics: analytics_overview and its pure bucketing / percentile helpers.
-- Handover timestamps come from now() inside the RPCs and cannot be backdated (the ledger is
-- append-only), so time-dependent expectations are relative to today in the organization's time
-- zone, and bucketing, percentiles and idleness are also tested directly on fixed inputs.
begin;
create extension if not exists pgtap with schema extensions;
select plan(54);

-- ══ Pure helpers ══
select is(private.analytics_bucket_start('2026-03-02 03:00+00', 'America/New_York', 'day'), '2026-03-01'::date,
  'day bucket uses the local date (03:00 UTC is the previous evening in New York)');
select is(private.analytics_bucket_start('2026-03-02 03:00+00', 'UTC', 'day'), '2026-03-02'::date, 'day bucket in UTC');
select is(private.analytics_bucket_start('2026-03-02 03:00+00', 'America/New_York', 'week'), '2026-02-23'::date,
  'week bucket: Sunday 1 March local belongs to the week starting Monday 23 February');
select is(private.analytics_bucket_start('2026-03-02 03:00+00', 'UTC', 'week'), '2026-03-02'::date,
  'week bucket: Monday 2 March in UTC starts its own week');
select is(private.analytics_bucket_start('2026-03-01 02:00+00', 'America/New_York', 'month'), '2026-02-01'::date,
  'month bucket uses the local month');
select is(private.analytics_bucket_start('2026-02-28 20:00+00', 'Asia/Karachi', 'month'), '2026-03-01'::date,
  'a zone ahead of UTC moves the event into the next month');
select is(private.analytics_bucket_start('2026-03-08 06:30+00', 'America/New_York', 'day'), '2026-03-08'::date,
  'day bucket after the spring-forward change (01:30 EST)');
select is(private.analytics_bucket_start('2026-03-08 07:30+00', 'America/New_York', 'day'), '2026-03-08'::date,
  'day bucket across the DST gap (03:30 EDT)');
select results_eq($$select * from private.analytics_buckets('2026-01-15', '2026-03-02', 'month')$$,
  $$values ('2026-01-01'::date), ('2026-02-01'), ('2026-03-01')$$, 'month buckets cover the range');
select results_eq($$select * from private.analytics_buckets('2026-03-01', '2026-03-10', 'week')$$,
  $$values ('2026-02-23'::date), ('2026-03-02'), ('2026-03-09')$$, 'week buckets start on Mondays');
select is((select count(*)::int from private.analytics_buckets('2024-01-01', '2024-12-31', 'day')), 366,
  'a leap year has 366 day buckets');
select is((select count(*)::int from private.analytics_buckets('2026-03-01', '2026-03-01', 'day')), 1, 'a one-day range has one bucket');
select is(private.duration_percentiles(array[1, 2, 3, 4, 100]::float8[]), array[3.00, 61.60]::numeric[],
  'median and p90 interpolate like percentile_cont');
select is(private.duration_percentiles(array[10]::float8[]), array[10.00, 10.00]::numeric[], 'a single duration');
select is(private.duration_percentiles(array[5, null, 15]::float8[]), array[10.00, 14.00]::numeric[], 'nulls are ignored');
select is(private.duration_percentiles('{}'::float8[]), array[null, null]::numeric[], 'no durations give nulls');
select is(private.duration_percentiles(null), array[null, null]::numeric[], 'a null array gives nulls');

-- ══ Fixture ══
-- Org A (Asia/Karachi): Owen owner, Meg manager, Ben and Cat members. Org B: Zoe owner. Org E: Eve owner, empty.
create temp table vars (k text primary key, v jsonb);
create temp table sink (v jsonb);
grant all on vars, sink to authenticated;

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-000000001401', 'owen@a.test', '{"full_name":"Owen Owner"}'),
  ('00000000-0000-0000-0000-000000001402', 'meg@a.test',  '{"full_name":"Meg Manager"}'),
  ('00000000-0000-0000-0000-000000001403', 'ben@a.test',  '{"full_name":"Ben Member"}'),
  ('00000000-0000-0000-0000-000000001404', 'cat@a.test',  '{"full_name":"Cat Member"}'),
  ('00000000-0000-0000-0000-000000001411', 'zoe@b.test',  '{"full_name":"Zoe Other"}'),
  ('00000000-0000-0000-0000-000000001421', 'eve@e.test',  '{"full_name":"Eve Empty"}');
insert into public.organizations (id, name, created_by, timezone) values
  ('14000000-0000-0000-0000-000000000001', 'Org A', '00000000-0000-0000-0000-000000001401', 'Asia/Karachi'),
  ('14000000-0000-0000-0000-000000000002', 'Org B', '00000000-0000-0000-0000-000000001411', 'UTC'),
  ('14000000-0000-0000-0000-000000000003', 'Org E', '00000000-0000-0000-0000-000000001421', 'UTC');
insert into public.organization_members (id, organization_id, user_id, role) values
  ('14e00000-0000-0000-0000-000000001401', '14000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000001401', 'owner'),
  ('14e00000-0000-0000-0000-000000001402', '14000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000001402', 'manager'),
  ('14e00000-0000-0000-0000-000000001403', '14000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000001403', 'member'),
  ('14e00000-0000-0000-0000-000000001404', '14000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000001404', 'member'),
  ('14e00000-0000-0000-0000-000000001411', '14000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000001411', 'owner'),
  ('14e00000-0000-0000-0000-000000001421', '14000000-0000-0000-0000-000000000003', '00000000-0000-0000-0000-000000001421', 'owner');

create function pg_temp.aid(tag text) returns uuid language sql security definer as $f$
  select id from public.assets where asset_tag = tag
$f$;
create function pg_temp.hid(c text) returns uuid language sql security definer as $f$
  select id from public.handovers where client_id = ('14a00000-0000-0000-0000-0000000000' || c)::uuid
$f$;
create function pg_temp.ho(c text, typ text, tag text, sender text, receiver text)
returns jsonb language sql as $f$
  select jsonb_build_object(
    'client_id', '14a00000-0000-0000-0000-0000000000' || c,
    'organization_id', '14000000-0000-0000-0000-000000000001',
    'type', typ, 'asset_id', pg_temp.aid(tag),
    'sender_member_id', '14e00000-0000-0000-0000-00000000' || sender,
    'receiver_member_id', '14e00000-0000-0000-0000-00000000' || receiver,
    'sender_ack', jsonb_build_object('client_id', '14b00000-0000-0000-0000-0000000000' || c, 'condition', 'good'))
$f$;
create function pg_temp.resp(c text, decision text, extra jsonb default '{}')
returns jsonb language sql as $f$
  select jsonb_build_object('handover_id', pg_temp.hid(c),
    'client_id', '14f00000-0000-0000-0000-0000000000' || c, 'decision', decision, 'condition', 'good') || extra
$f$;
-- Today in Org A's zone, shifted by n days.
create function pg_temp.d(n int default 0) returns date language sql as $f$
  select (now() at time zone 'Asia/Karachi')::date + n
$f$;
grant execute on function pg_temp.aid(text), pg_temp.hid(text), pg_temp.ho(text, text, text, text, text),
  pg_temp.resp(text, text, jsonb), pg_temp.d(int) to authenticated;

set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001401","role":"authenticated"}';
-- Laptops L1-L3, phone P1, chair C1, retired R1. Six assets, five not retired.
insert into sink select public.create_asset(jsonb_build_object('client_id', c, 'organization_id', '14000000-0000-0000-0000-000000000001',
    'asset_tag', t, 'name', t, 'category', cat))
from (values ('14ac0000-0000-0000-0000-000000000001'::uuid, 'L1', 'Laptop'), ('14ac0000-0000-0000-0000-000000000002', 'L2', 'Laptop'),
             ('14ac0000-0000-0000-0000-000000000003', 'L3', 'Laptop'), ('14ac0000-0000-0000-0000-000000000004', 'P1', 'Phone'),
             ('14ac0000-0000-0000-0000-000000000005', 'C1', 'Furniture'), ('14ac0000-0000-0000-0000-000000000006', 'R1', 'Laptop')) v(c, t, cat);
update public.assets set status = 'retired' where id = pg_temp.aid('R1');

-- 01 L1 → Ben confirmed; 02 L2 → Cat accepted with discrepancies; 03 P1 → Ben rejected;
-- 04 L3 → Cat cancelled; 05 C1 → Ben confirmed; 06 Ben returns L1 to Meg, confirmed; 07 P1 → Cat, pending.
insert into sink select public.submit_handover(pg_temp.ho('01', 'issue', 'L1', '1401', '1403'));
insert into sink select public.submit_handover(pg_temp.ho('02', 'issue', 'L2', '1401', '1404'));
insert into sink select public.submit_handover(pg_temp.ho('03', 'issue', 'P1', '1401', '1403'));
insert into sink select public.submit_handover(pg_temp.ho('04', 'issue', 'L3', '1401', '1404'));
insert into sink select public.submit_handover(pg_temp.ho('05', 'issue', 'C1', '1401', '1403'));
insert into sink select public.cancel_handover(pg_temp.hid('04'), null);
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001403","role":"authenticated"}';
insert into sink select public.respond_to_handover(pg_temp.resp('01', 'confirmed'));
insert into sink select public.respond_to_handover(pg_temp.resp('03', 'rejected', '{"notes":"Not for me"}'));
insert into sink select public.respond_to_handover(pg_temp.resp('05', 'confirmed'));
insert into sink select public.submit_handover(pg_temp.ho('06', 'return', 'L1', '1403', '1402'));
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001404","role":"authenticated"}';
insert into sink select public.respond_to_handover(pg_temp.resp('02', 'accepted_with_discrepancies',
  '{"discrepancies":[{"type":"missing_accessory","description":"No charger"}]}'));
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001402","role":"authenticated"}';
insert into sink select public.respond_to_handover(pg_temp.resp('06', 'confirmed'));
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001401","role":"authenticated"}';
insert into sink select public.submit_handover(pg_temp.ho('07', 'issue', 'P1', '1401', '1404'));

-- Org B: one asset, nothing moved.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001411","role":"authenticated"}';
insert into sink select public.create_asset('{"client_id":"14ac0000-0000-0000-0000-000000000011","organization_id":"14000000-0000-0000-0000-000000000002","name":"Van","category":"Vehicles"}');

-- ══ Role gating and validation ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001403","role":"authenticated"}';
select throws_ok($$select public.analytics_overview('14000000-0000-0000-0000-000000000001', pg_temp.d(-6), pg_temp.d())$$,
  'P0001', 'NOT_AUTHORIZED', 'a member cannot see analytics');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001411","role":"authenticated"}';
select throws_ok($$select public.analytics_overview('14000000-0000-0000-0000-000000000001', pg_temp.d(-6), pg_temp.d())$$,
  'P0001', 'NOT_AUTHORIZED', 'another organization''s owner cannot see analytics');
select ok(not has_function_privilege('anon', 'public.analytics_overview(uuid, date, date, text)', 'EXECUTE'),
  'anon cannot run analytics_overview');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001402","role":"authenticated"}';
select throws_ok($$select public.analytics_overview('14000000-0000-0000-0000-000000000001', null, '2026-01-01')$$,
  'P0001', 'VALIDATION_FAILED', 'p_from is required');
select throws_ok($$select public.analytics_overview('14000000-0000-0000-0000-000000000001', '2026-02-01', '2026-01-01')$$,
  'P0001', 'VALIDATION_FAILED', 'p_from after p_to is rejected');
select throws_ok($$select public.analytics_overview('14000000-0000-0000-0000-000000000001', '2025-01-01', '2026-01-02', 'month')$$,
  'P0001', 'VALIDATION_FAILED', 'more than 366 days is rejected');
select lives_ok($$select public.analytics_overview('14000000-0000-0000-0000-000000000001', '2024-01-01', '2024-12-31', 'day')$$,
  '366 days (a leap year) is allowed');
select throws_ok($$select public.analytics_overview('14000000-0000-0000-0000-000000000001', '2026-01-01', '2026-01-31', 'year')$$,
  'P0001', 'VALIDATION_FAILED', 'unknown bucket is rejected');
select lives_ok($$select public.analytics_overview('14000000-0000-0000-0000-000000000001', '2026-01-01', '2026-01-31', ' Month ')$$,
  'bucket names are case-insensitive');

-- ══ Overview for the last three days (day buckets) ══
insert into vars select 'day', public.analytics_overview('14000000-0000-0000-0000-000000000001', pg_temp.d(-2), pg_temp.d(), 'day');

select is((select jsonb_array_length(v -> 'series') from vars where k = 'day'), 3, 'three day buckets');
select is((select v -> 'series' -> 0 from vars where k = 'day'),
  jsonb_build_object('bucket_start', pg_temp.d(-2), 'issued', 0, 'transferred', 0, 'returned', 0,
                     'rejected', 0, 'cancelled', 0, 'expired', 0),
  'earlier buckets are present and zero');
select is((select v -> 'series' -> 2 from vars where k = 'day'),
  jsonb_build_object('bucket_start', pg_temp.d(), 'issued', 3, 'transferred', 0, 'returned', 1,
                     'rejected', 1, 'cancelled', 1, 'expired', 0),
  'today''s bucket (Asia/Karachi) holds every outcome; the pending handover is not counted');
select is((select v -> 'timezone' from vars where k = 'day'), '"Asia/Karachi"'::jsonb, 'the time zone is reported');
select is((select v -> 'totals' from vars where k = 'day'),
  '{"completed":4,"rejected":1,"cancelled":1,"expired":0,"completed_with_discrepancies":1}'::jsonb, 'totals');
select is((select (v ->> 'rejection_rate')::numeric from vars where k = 'day'), 0.2000, 'rejection rate = 1 / (4 + 1)');
select is((select (v ->> 'discrepancy_rate')::numeric from vars where k = 'day'), 0.2500, 'discrepancy rate = 1 / 4');
select is((select (v ->> 'median_time_to_confirm_minutes')::numeric from vars where k = 'day'), 0.00,
  'median time to confirm (submitted and confirmed in one transaction)');
select is((select (v ->> 'p90_time_to_confirm_minutes')::numeric from vars where k = 'day'), 0.00, 'p90 time to confirm');
select is((select v -> 'top_categories_by_movement' from vars where k = 'day'),
  '[{"category":"Laptop","handovers":3},{"category":"Furniture","handovers":1}]'::jsonb,
  'categories ranked by completed handovers');
select is((select (v ->> 'utilisation_rate')::numeric from vars where k = 'day'), 0.4000,
  'utilisation = 2 assigned (L2, C1) / 5 non-retired assets');
select is((select (v ->> 'assets_idle_over_90_days')::int from vars where k = 'day'), 0, 'nothing is idle yet');

-- ══ Buckets and ranges ══
select is((select (public.analytics_overview('14000000-0000-0000-0000-000000000001', pg_temp.d(), pg_temp.d(), 'week')
                   -> 'series' -> 0 ->> 'bucket_start')::date),
  date_trunc('week', pg_temp.d()::timestamp)::date, 'the week bucket starts on the Monday of this week');
select is((select (public.analytics_overview('14000000-0000-0000-0000-000000000001', pg_temp.d(), pg_temp.d(), 'month')
                   -> 'series' -> 0 ->> 'issued')::int), 3, 'month bucket counts');
select is((select public.analytics_overview('14000000-0000-0000-0000-000000000001', pg_temp.d(-10), pg_temp.d(-1), 'day')
                  -> 'totals' ->> 'completed'), '0', 'a range ending yesterday sees nothing');
select is((select public.analytics_overview('14000000-0000-0000-0000-000000000001', pg_temp.d(-10), pg_temp.d(-1), 'day')
                  -> 'rejection_rate'), 'null'::jsonb, 'no responses: the rejection rate is null');
select is((select public.analytics_overview('14000000-0000-0000-0000-000000000001', pg_temp.d(-10), pg_temp.d(-1), 'day')
                  -> 'median_time_to_confirm_minutes'), 'null'::jsonb, 'no completions: the median is null');
select is((select (public.analytics_overview('14000000-0000-0000-0000-000000000001', pg_temp.d(1), pg_temp.d(5), 'day')
                   ->> 'utilisation_rate')::numeric), 0.4000, 'utilisation is point-in-time, whatever the range');

-- ══ Idle assets (helper with a chosen "as of" instant; private, so called as the table owner) ══
reset role;
select ok(not has_function_privilege('authenticated', 'private.idle_asset_count(uuid, timestamptz, int)', 'EXECUTE'),
  'clients cannot call the idle helper');
select is(private.idle_asset_count('14000000-0000-0000-0000-000000000001', now() + interval '91 days', 90), 5,
  'in 91 days every non-retired asset has been idle for over 90 days');
select is(private.idle_asset_count('14000000-0000-0000-0000-000000000001', now() + interval '89 days', 90), 0,
  'in 89 days none has');
select is(private.idle_asset_count('14000000-0000-0000-0000-000000000002', now() + interval '91 days', 90), 1,
  'idle counts are per organization');
set local role authenticated;

-- ══ Isolation and the empty organization ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001411","role":"authenticated"}';
insert into vars select 'b', public.analytics_overview('14000000-0000-0000-0000-000000000002', pg_temp.d(-2), pg_temp.d(), 'day');
select is((select v -> 'totals' ->> 'completed' from vars where k = 'b'), '0', 'Org B sees none of Org A''s handovers');
select is((select (v ->> 'utilisation_rate')::numeric from vars where k = 'b'), 0.0000, 'Org B: one asset, none assigned');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001421","role":"authenticated"}';
insert into vars select 'e', public.analytics_overview('14000000-0000-0000-0000-000000000003', '2026-01-01', '2026-03-31', 'month');
select is((select v -> 'series' from vars where k = 'e'),
  '[{"bucket_start":"2026-01-01","issued":0,"transferred":0,"returned":0,"rejected":0,"cancelled":0,"expired":0},
    {"bucket_start":"2026-02-01","issued":0,"transferred":0,"returned":0,"rejected":0,"cancelled":0,"expired":0},
    {"bucket_start":"2026-03-01","issued":0,"transferred":0,"returned":0,"rejected":0,"cancelled":0,"expired":0}]'::jsonb,
  'empty org: zero-filled series');
select is((select jsonb_build_array(v -> 'median_time_to_confirm_minutes', v -> 'p90_time_to_confirm_minutes',
                                    v -> 'rejection_rate', v -> 'discrepancy_rate', v -> 'utilisation_rate')
           from vars where k = 'e'),
  '[null, null, null, null, null]'::jsonb, 'empty org: no medians, rates or utilisation');
select is((select v -> 'top_categories_by_movement' from vars where k = 'e'), '[]'::jsonb, 'empty org: no categories');
select is((select (v ->> 'assets_idle_over_90_days')::int from vars where k = 'e'), 0, 'empty org: nothing idle');

select * from finish();
rollback;
