-- Phase 2 reports: report_assets, report_members, report_departments, report_handovers,
-- open_discrepancies and my_activity. Fixtures are built through the real RPCs.
begin;
create extension if not exists pgtap with schema extensions;
select plan(100);

-- ── Fixture ───────────────────────────────────────────────────────────────────
-- Org R (America/New_York, peer transfers on): Olivia owner, Mia manager (Ops), Bob and Carol members
-- (IT), Dan member (no department). Org S: Zed owner, Yara member. Org E: Erin owner, nothing else.
create temp table vars (k text primary key, v jsonb);
create temp table sink (v jsonb);   -- swallows fixture RPC results so they are not printed
grant all on vars, sink to authenticated;

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-000000001301', 'olivia@r.test', '{"full_name":"Olivia Owner"}'),
  ('00000000-0000-0000-0000-000000001302', 'mia@r.test',    '{"full_name":"Mia Manager"}'),
  ('00000000-0000-0000-0000-000000001303', 'bob@r.test',    '{"full_name":"Bob Member"}'),
  ('00000000-0000-0000-0000-000000001304', 'carol@r.test',  '{"full_name":"Carol Member"}'),
  ('00000000-0000-0000-0000-000000001305', 'dan@r.test',    '{"full_name":"Dan Member"}'),
  ('00000000-0000-0000-0000-000000001311', 'zed@s.test',    '{"full_name":"Zed Other"}'),
  ('00000000-0000-0000-0000-000000001312', 'yara@s.test',   '{"full_name":"Yara Other"}'),
  ('00000000-0000-0000-0000-000000001321', 'erin@e.test',   '{"full_name":"Erin Empty"}');

insert into public.organizations (id, name, created_by, timezone, allow_peer_transfers) values
  ('13000000-0000-0000-0000-000000000001', 'Org R', '00000000-0000-0000-0000-000000001301', 'America/New_York', true),
  ('13000000-0000-0000-0000-000000000002', 'Org S', '00000000-0000-0000-0000-000000001311', 'UTC', false),
  ('13000000-0000-0000-0000-000000000003', 'Org E', '00000000-0000-0000-0000-000000001321', 'UTC', false);

insert into public.departments (id, organization_id, name, archived_at) values
  ('13d00000-0000-0000-0000-000000000001', '13000000-0000-0000-0000-000000000001', 'IT', null),
  ('13d00000-0000-0000-0000-000000000002', '13000000-0000-0000-0000-000000000001', 'Ops', null),
  ('13d00000-0000-0000-0000-000000000003', '13000000-0000-0000-0000-000000000001', 'Old', now()),
  ('13d00000-0000-0000-0000-000000000011', '13000000-0000-0000-0000-000000000002', 'S Dept', null);

insert into public.locations (id, organization_id, name) values
  ('13c00000-0000-0000-0000-000000000001', '13000000-0000-0000-0000-000000000001', 'HQ'),
  ('13c00000-0000-0000-0000-000000000002', '13000000-0000-0000-0000-000000000001', 'Depot'),
  ('13c00000-0000-0000-0000-000000000011', '13000000-0000-0000-0000-000000000002', 'S Office');

insert into public.organization_members (id, organization_id, user_id, role, department_id) values
  ('13e00000-0000-0000-0000-000000001301', '13000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000001301', 'owner', null),
  ('13e00000-0000-0000-0000-000000001302', '13000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000001302', 'manager', '13d00000-0000-0000-0000-000000000002'),
  ('13e00000-0000-0000-0000-000000001303', '13000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000001303', 'member', '13d00000-0000-0000-0000-000000000001'),
  ('13e00000-0000-0000-0000-000000001304', '13000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000001304', 'member', '13d00000-0000-0000-0000-000000000001'),
  ('13e00000-0000-0000-0000-000000001305', '13000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000001305', 'member', null),
  ('13e00000-0000-0000-0000-000000001311', '13000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000001311', 'owner', null),
  ('13e00000-0000-0000-0000-000000001312', '13000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000001312', 'member', '13d00000-0000-0000-0000-000000000011'),
  ('13e00000-0000-0000-0000-000000001321', '13000000-0000-0000-0000-000000000003', '00000000-0000-0000-0000-000000001321', 'owner', null);

-- Helpers. as_user(suffix) switches the JWT; ho(...) builds a submit payload; hid/aid look up ids.
create function pg_temp.as_user(u text) returns void language sql as $f$
  select set_config('request.jwt.claims',
    '{"sub":"00000000-0000-0000-0000-00000000' || u || '","role":"authenticated"}', true)
$f$;
create function pg_temp.aid(tag text) returns uuid language sql security definer as $f$
  select id from public.assets where asset_tag = tag
$f$;
create function pg_temp.hid(c text) returns uuid language sql security definer as $f$
  select id from public.handovers where client_id = ('13a00000-0000-0000-0000-0000000000' || c)::uuid
$f$;
create function pg_temp.ho(c text, org text, typ text, tag text, sender text, receiver text, extra jsonb default '{}')
returns jsonb language sql as $f$
  select jsonb_build_object(
    'client_id', '13a00000-0000-0000-0000-0000000000' || c,
    'organization_id', '13000000-0000-0000-0000-00000000000' || org,
    'type', typ,
    'asset_id', pg_temp.aid(tag),
    'sender_member_id', '13e00000-0000-0000-0000-00000000' || sender,
    'receiver_member_id', '13e00000-0000-0000-0000-00000000' || receiver,
    'sender_ack', jsonb_build_object('client_id', '13b00000-0000-0000-0000-0000000000' || c, 'condition', 'good')
  ) || extra
$f$;
create function pg_temp.resp(c text, decision text, extra jsonb default '{}')
returns jsonb language sql as $f$
  select jsonb_build_object('handover_id', pg_temp.hid(c),
    'client_id', '13f00000-0000-0000-0000-0000000000' || c, 'decision', decision, 'condition', 'good') || extra
$f$;
grant execute on function pg_temp.as_user(text), pg_temp.aid(text), pg_temp.hid(text),
  pg_temp.ho(text, text, text, text, text, text, jsonb), pg_temp.resp(text, text, jsonb) to authenticated;

set local role authenticated;

-- Assets (Olivia). LAP-1 IT/HQ, LAP-2, PHN-1 Ops, MON-1 Depot, DRL-1 retired, OLD-1 archived.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001301","role":"authenticated"}';
insert into sink select public.create_asset(x) from (values
  ('{"client_id":"13ac0000-0000-0000-0000-000000000001","organization_id":"13000000-0000-0000-0000-000000000001","asset_tag":"LAP-1","name":"Laptop one","category":"Laptop","department_id":"13d00000-0000-0000-0000-000000000001","location_id":"13c00000-0000-0000-0000-000000000001"}'::jsonb),
  ('{"client_id":"13ac0000-0000-0000-0000-000000000002","organization_id":"13000000-0000-0000-0000-000000000001","asset_tag":"LAP-2","name":"Laptop two","category":"laptop"}'),
  ('{"client_id":"13ac0000-0000-0000-0000-000000000003","organization_id":"13000000-0000-0000-0000-000000000001","asset_tag":"PHN-1","name":"Phone","category":"Phone","department_id":"13d00000-0000-0000-0000-000000000002"}'),
  ('{"client_id":"13ac0000-0000-0000-0000-000000000004","organization_id":"13000000-0000-0000-0000-000000000001","asset_tag":"MON-1","name":"Monitor","category":"Display","location_id":"13c00000-0000-0000-0000-000000000002"}'),
  ('{"client_id":"13ac0000-0000-0000-0000-000000000005","organization_id":"13000000-0000-0000-0000-000000000001","asset_tag":"DRL-1","name":"Drill","category":"Tools"}'),
  ('{"client_id":"13ac0000-0000-0000-0000-000000000006","organization_id":"13000000-0000-0000-0000-000000000001","asset_tag":"OLD-1","name":"Old thing","category":"Tools"}')
) v(x);
update public.assets set status = 'retired' where id = pg_temp.aid('DRL-1');
update public.assets set archived_at = now() where id = pg_temp.aid('OLD-1');

-- Handovers in Org R:
--  01 Olivia issues LAP-1 to Bob, confirmed       02 Olivia issues LAP-2 to Carol, accepted with a discrepancy
--  03 Olivia issues PHN-1 to Bob, rejected        04 Olivia issues PHN-1 to Dan, cancelled by Olivia
--  05 Mia issues MON-1 to Dan at Depot, pending   06 Bob returns LAP-1 to Mia, confirmed
--  07 Carol transfers LAP-2 to Dan, confirmed
insert into sink select public.submit_handover(pg_temp.ho('01', '1', 'issue', 'LAP-1', '1301', '1303'));
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001303","role":"authenticated"}';
insert into sink select public.respond_to_handover(pg_temp.resp('01', 'confirmed'));

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001301","role":"authenticated"}';
insert into sink select public.submit_handover(pg_temp.ho('02', '1', 'issue', 'LAP-2', '1301', '1304'));
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001304","role":"authenticated"}';
insert into sink select public.respond_to_handover(pg_temp.resp('02', 'accepted_with_discrepancies',
  '{"discrepancies":[{"type":"damage","description":"Cracked hinge"}]}'));

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001301","role":"authenticated"}';
insert into sink select public.submit_handover(pg_temp.ho('03', '1', 'issue', 'PHN-1', '1301', '1303'));
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001303","role":"authenticated"}';
insert into sink select public.respond_to_handover(pg_temp.resp('03', 'rejected', '{"notes":"Not mine"}'));

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001301","role":"authenticated"}';
insert into sink select public.submit_handover(pg_temp.ho('04', '1', 'issue', 'PHN-1', '1301', '1305'));
insert into sink select public.cancel_handover(pg_temp.hid('04'), 'Wrong person');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001302","role":"authenticated"}';
insert into sink select public.submit_handover(pg_temp.ho('05', '1', 'issue', 'MON-1', '1302', '1305',
  '{"location_id":"13c00000-0000-0000-0000-000000000002"}'));

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001303","role":"authenticated"}';
insert into sink select public.submit_handover(pg_temp.ho('06', '1', 'return', 'LAP-1', '1303', '1302'));
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001302","role":"authenticated"}';
insert into sink select public.respond_to_handover(pg_temp.resp('06', 'confirmed'));

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001304","role":"authenticated"}';
insert into sink select public.submit_handover(pg_temp.ho('07', '1', 'transfer', 'LAP-2', '1304', '1305'));
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001305","role":"authenticated"}';
insert into sink select public.respond_to_handover(pg_temp.resp('07', 'confirmed'));

-- Org S: Zed issues the van to Yara, confirmed.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001311","role":"authenticated"}';
insert into sink select public.create_asset('{"client_id":"13ac0000-0000-0000-0000-000000000011","organization_id":"13000000-0000-0000-0000-000000000002","asset_tag":"VAN-1","name":"Van","category":"Vehicles"}');
insert into sink select public.submit_handover(pg_temp.ho('11', '2', 'issue', 'VAN-1', '1311', '1312'));
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001312","role":"authenticated"}';
insert into sink select public.respond_to_handover(pg_temp.resp('11', 'confirmed'));

-- Today in Org R's time zone, for date filters.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001302","role":"authenticated"}';
insert into vars values ('today', to_jsonb((now() at time zone 'America/New_York')::date));
create function pg_temp.today(days int default 0) returns text language sql as $f$
  select ((select v #>> '{}' from vars where k = 'today')::date + days)::text
$f$;
grant execute on function pg_temp.today(int) to authenticated;

-- ══ Privileges and security mode ══
select ok(not has_function_privilege('anon', 'public.report_assets(uuid, jsonb)', 'EXECUTE'), 'anon cannot run report_assets');
select ok(not has_function_privilege('anon', 'public.report_members(uuid, jsonb)', 'EXECUTE'), 'anon cannot run report_members');
select ok(not has_function_privilege('anon', 'public.report_departments(uuid, jsonb)', 'EXECUTE'), 'anon cannot run report_departments');
select ok(not has_function_privilege('anon', 'public.report_handovers(uuid, jsonb)', 'EXECUTE'), 'anon cannot run report_handovers');
select ok(not has_function_privilege('anon', 'public.open_discrepancies(uuid)', 'EXECUTE'), 'anon cannot run open_discrepancies');
select ok(not has_function_privilege('anon', 'public.my_activity(uuid, int)', 'EXECUTE'), 'anon cannot run my_activity');
select ok(not has_function_privilege('authenticated', 'private.report_filter(uuid, jsonb, text[], text[])', 'EXECUTE'),
  'clients cannot call the filter helper');
select is((select prosecdef from pg_proc where oid = 'public.my_activity(uuid, int)'::regprocedure), false,
  'my_activity runs as the caller (RLS applies)');
select is((select prosecdef from pg_proc where oid = 'public.report_assets(uuid, jsonb)'::regprocedure), true,
  'report_assets is SECURITY DEFINER');

-- ══ Role gating and isolation ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001303","role":"authenticated"}';
select throws_ok($$select * from public.report_assets('13000000-0000-0000-0000-000000000001')$$,
  'P0001', 'NOT_AUTHORIZED', 'a member cannot run report_assets');
select throws_ok($$select * from public.report_members('13000000-0000-0000-0000-000000000001')$$,
  'P0001', 'NOT_AUTHORIZED', 'a member cannot run report_members');
select throws_ok($$select * from public.report_departments('13000000-0000-0000-0000-000000000001')$$,
  'P0001', 'NOT_AUTHORIZED', 'a member cannot run report_departments');
select throws_ok($$select * from public.report_handovers('13000000-0000-0000-0000-000000000001')$$,
  'P0001', 'NOT_AUTHORIZED', 'a member cannot run report_handovers');
select throws_ok($$select * from public.open_discrepancies('13000000-0000-0000-0000-000000000001')$$,
  'P0001', 'NOT_AUTHORIZED', 'a member cannot list open discrepancies');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001311","role":"authenticated"}';
select throws_ok($$select * from public.report_assets('13000000-0000-0000-0000-000000000001')$$,
  'P0001', 'NOT_AUTHORIZED', 'the owner of another organization cannot report on Org R');
select throws_ok($$select * from public.my_activity('13000000-0000-0000-0000-000000000001')$$,
  'P0001', 'NOT_AUTHORIZED', 'my_activity needs membership of the organization');
set local request.jwt.claims = '{"role":"authenticated"}';
select throws_ok($$select * from public.report_handovers('13000000-0000-0000-0000-000000000001')$$,
  'P0001', 'NOT_AUTHORIZED', 'a caller without a user id is refused');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001311","role":"authenticated"}';
select results_eq($$select asset_tag from public.report_assets('13000000-0000-0000-0000-000000000002')$$,
  $$values ('VAN-1')$$, 'Org S sees only its own assets');
select is((select count(*)::int from public.report_handovers('13000000-0000-0000-0000-000000000002')), 1,
  'Org S sees only its own handovers');
select is((select count(*)::int from public.report_members('13000000-0000-0000-0000-000000000002')), 2,
  'Org S sees only its own members');

-- ══ Filter validation ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001302","role":"authenticated"}';
select throws_ok($$select * from public.report_assets('13000000-0000-0000-0000-000000000001', '[]')$$,
  'P0001', 'VALIDATION_FAILED', 'p_filters must be an object');
select throws_ok($$select * from public.report_assets('13000000-0000-0000-0000-000000000001', '{"colour":"red"}')$$,
  'P0001', 'VALIDATION_FAILED', 'unknown filter keys are rejected');
select throws_ok($$select * from public.report_handovers('13000000-0000-0000-0000-000000000001', '{"from":"yesterday"}')$$,
  'P0001', 'VALIDATION_FAILED', 'from must be YYYY-MM-DD');
select throws_ok($$select * from public.report_handovers('13000000-0000-0000-0000-000000000001', '{"to":"2026-02-30"}')$$,
  'P0001', 'VALIDATION_FAILED', 'impossible dates are rejected');
select throws_ok($$select * from public.report_handovers('13000000-0000-0000-0000-000000000001', '{"from":20260101}')$$,
  'P0001', 'VALIDATION_FAILED', 'a numeric date is rejected');
select throws_ok($$select * from public.report_handovers('13000000-0000-0000-0000-000000000001', '{"from":"2026-03-02","to":"2026-03-01"}')$$,
  'P0001', 'VALIDATION_FAILED', 'from after to is rejected');
select throws_ok($$select * from public.report_assets('13000000-0000-0000-0000-000000000001', '{"department_id":"13d00000-0000-0000-0000-000000000011"}')$$,
  'P0001', 'VALIDATION_FAILED', 'a department of another organization is rejected');
select throws_ok($$select * from public.report_assets('13000000-0000-0000-0000-000000000001', '{"location_id":"not-a-uuid"}')$$,
  'P0001', 'VALIDATION_FAILED', 'a malformed location id is rejected');
select throws_ok($$select * from public.report_assets('13000000-0000-0000-0000-000000000001', '{"status":"pending"}')$$,
  'P0001', 'VALIDATION_FAILED', 'status must be an asset status in report_assets');
select throws_ok($$select * from public.report_handovers('13000000-0000-0000-0000-000000000001', '{"status":"assigned"}')$$,
  'P0001', 'VALIDATION_FAILED', 'status must be a handover status in report_handovers');
select throws_ok($$select * from public.report_handovers('13000000-0000-0000-0000-000000000001', '{"type":"loan"}')$$,
  'P0001', 'VALIDATION_FAILED', 'type must be a handover type');
select throws_ok($$select * from public.report_departments('13000000-0000-0000-0000-000000000001', '{"status":"active"}')$$,
  'P0001', 'VALIDATION_FAILED', 'report_departments has no status filter');
select throws_ok($$select * from public.report_assets('13000000-0000-0000-0000-000000000001', '{"category":"   "}')$$,
  'P0001', 'VALIDATION_FAILED', 'a blank category is rejected');
select throws_ok($$select * from public.report_assets('13000000-0000-0000-0000-000000000001', '{"include_archived":"yes"}')$$,
  'P0001', 'VALIDATION_FAILED', 'include_archived must be a boolean');
select lives_ok($$select * from public.report_assets('13000000-0000-0000-0000-000000000001', null)$$,
  'null filters mean no filters');
select lives_ok($$select * from public.report_assets('13000000-0000-0000-0000-000000000001', '{"from":null,"category":null}')$$,
  'JSON null filter values are ignored');

-- ══ report_assets ══
select results_eq($$select asset_tag from public.report_assets('13000000-0000-0000-0000-000000000001')$$,
  $$values ('DRL-1'), ('LAP-1'), ('LAP-2'), ('MON-1'), ('PHN-1')$$, 'all non-archived assets, ordered by tag');
select results_eq(
  $$select status::text, holder_name, holder_department, days_with_current_holder, handovers_in_range, open_discrepancies
    from public.report_assets('13000000-0000-0000-0000-000000000001') where asset_tag = 'LAP-2'$$,
  $$values ('assigned', 'Dan Member', null::text, 0, 2, 1)$$,
  'LAP-2: held by Dan since today, two moves, one open discrepancy');
select results_eq(
  $$select status::text, holder_member_id, handovers_in_range, last_handover_at is not null, location, department
    from public.report_assets('13000000-0000-0000-0000-000000000001') where asset_tag = 'LAP-1'$$,
  $$values ('available', null::uuid, 2, true, 'HQ', 'IT')$$,
  'LAP-1: returned, no holder, issue and return counted');
select results_eq(
  $$select handovers_in_range, last_handover_at from public.report_assets('13000000-0000-0000-0000-000000000001')
    where asset_tag = 'PHN-1'$$,
  $$values (0, null::timestamptz)$$, 'rejected and cancelled handovers are not moves');
select is((select held_since from public.report_assets('13000000-0000-0000-0000-000000000001') where asset_tag = 'LAP-2'),
  now(), 'held_since is the start of the open assignment');
select results_eq($$select asset_tag from public.report_assets('13000000-0000-0000-0000-000000000001', '{"category":" LAPTOP "}')$$,
  $$values ('LAP-1'), ('LAP-2')$$, 'category matches case-insensitively after trimming');
select results_eq($$select asset_tag from public.report_assets('13000000-0000-0000-0000-000000000001', '{"status":"retired"}')$$,
  $$values ('DRL-1')$$, 'status filter');
select results_eq($$select asset_tag from public.report_assets('13000000-0000-0000-0000-000000000001', '{"department_id":"13d00000-0000-0000-0000-000000000001"}')$$,
  $$values ('LAP-1')$$, 'department filter uses the asset''s department');
select results_eq($$select asset_tag from public.report_assets('13000000-0000-0000-0000-000000000001', '{"location_id":"13c00000-0000-0000-0000-000000000002"}')$$,
  $$values ('MON-1')$$, 'location filter');
select is((select count(*)::int from public.report_assets('13000000-0000-0000-0000-000000000001', '{"include_archived":true}')), 6,
  'include_archived adds archived assets');
select is((select sum(handovers_in_range)::int from public.report_assets('13000000-0000-0000-0000-000000000001',
  jsonb_build_object('from', pg_temp.today(1)))), 0, 'a range starting tomorrow counts no moves');
select is((select sum(handovers_in_range)::int from public.report_assets('13000000-0000-0000-0000-000000000001',
  jsonb_build_object('from', pg_temp.today(), 'to', pg_temp.today()))), 4, 'today''s range counts all four moves');
select is((select count(*)::int from public.report_assets('13000000-0000-0000-0000-000000000001',
  jsonb_build_object('to', pg_temp.today(-1)))), 5, 'a date range never hides assets');

-- ══ report_members ══
select results_eq(
  $$select full_name, assets_held, handovers_sent, handovers_received, pending_actions, rejected_count, discrepancies_reported
    from public.report_members('13000000-0000-0000-0000-000000000001') order by full_name$$,
  $$values ('Bob Member', 0, 1, 1, 0, 1, 0),
           ('Carol Member', 0, 1, 1, 0, 0, 1),
           ('Dan Member', 1, 0, 1, 1, 0, 0),
           ('Mia Manager', 0, 1, 1, 0, 0, 0),
           ('Olivia Owner', 0, 4, 0, 0, 0, 0)$$,
  'per-member counts');
select is((select last_activity_at from public.report_members('13000000-0000-0000-0000-000000000001') where full_name = 'Dan Member'),
  now(), 'last_activity_at is the latest event the member caused');
select is((select email from public.report_members('13000000-0000-0000-0000-000000000001') where full_name = 'Bob Member'),
  'bob@r.test', 'managers see member emails');
select results_eq(
  $$select full_name from public.report_members('13000000-0000-0000-0000-000000000001', '{"department_id":"13d00000-0000-0000-0000-000000000001"}')$$,
  $$values ('Bob Member'), ('Carol Member')$$, 'department filter');
select is((select count(*)::int from public.report_members('13000000-0000-0000-0000-000000000001', '{"status":"suspended"}')), 0,
  'status filter');
select results_eq(
  $$select sum(handovers_sent)::int, sum(handovers_received)::int, sum(rejected_count)::int, sum(discrepancies_reported)::int,
           sum(assets_held)::int, sum(pending_actions)::int
    from public.report_members('13000000-0000-0000-0000-000000000001', jsonb_build_object('from', pg_temp.today(1)))$$,
  $$values (0, 0, 0, 0, 1, 1)$$, 'the range scopes activity counts but not holdings or pending actions');

-- ══ report_departments ══
select results_eq(
  $$select department, members, assets_held, handovers_in_range, open_discrepancies
    from public.report_departments('13000000-0000-0000-0000-000000000001')$$,
  $$values ('IT'::text, 2, 0, 5, 1), ('Ops', 1, 0, 2, 0), (null, 2, 1, 6, 1)$$,
  'per-department figures, archived departments hidden, a no-department row last');
select results_eq(
  $$select department, members, handovers_in_range from public.report_departments('13000000-0000-0000-0000-000000000001',
      '{"department_id":"13d00000-0000-0000-0000-000000000003"}')$$,
  $$values ('Old'::text, 0, 0)$$, 'an archived department can be asked for explicitly');
select is((select sum(handovers_in_range)::int from public.report_departments('13000000-0000-0000-0000-000000000001',
  jsonb_build_object('from', pg_temp.today(1)))), 0, 'the range scopes handovers');

-- ══ report_handovers ══
select is((select count(*)::int from public.report_handovers('13000000-0000-0000-0000-000000000001')), 7, 'all seven handovers');
select results_eq(
  $$select status::text, receipt_number is not null, duration_to_confirm_minutes, receiver_decision::text,
           discrepancy_count, open_discrepancy_count, sender_name, receiver_name
    from public.report_handovers('13000000-0000-0000-0000-000000000001') where handover_id = pg_temp.hid('02')$$,
  $$values ('completed', true, 0.00::numeric, 'accepted_with_discrepancies', 1, 1, 'Olivia Owner', 'Carol Member')$$,
  'a completed handover with its receipt, decision and discrepancies');
select results_eq(
  $$select status::text, receipt_number, duration_to_confirm_minutes, finalized_at = now(), receiver_decision::text
    from public.report_handovers('13000000-0000-0000-0000-000000000001') where handover_id = pg_temp.hid('03')$$,
  $$values ('rejected', null::text, null::numeric, true, 'rejected')$$, 'a rejected handover');
select results_eq(
  $$select status::text, finalized_at = now(), completed_at from public.report_handovers('13000000-0000-0000-0000-000000000001')
    where handover_id = pg_temp.hid('04')$$,
  $$values ('cancelled', true, null::timestamptz)$$, 'a cancelled handover is finalised at cancellation');
select results_eq(
  $$select status::text, finalized_at, location from public.report_handovers('13000000-0000-0000-0000-000000000001')
    where handover_id = pg_temp.hid('05')$$,
  $$values ('pending', null::timestamptz, 'Depot')$$, 'a pending handover is not finalised');
select is((select count(*)::int from public.report_handovers('13000000-0000-0000-0000-000000000001', '{"status":"completed"}')), 4,
  'status filter');
select is((select count(*)::int from public.report_handovers('13000000-0000-0000-0000-000000000001', '{"type":"issue"}')), 5,
  'type filter');
select is((select count(*)::int from public.report_handovers('13000000-0000-0000-0000-000000000001', '{"category":"phone"}')), 2,
  'category filter uses the asset category');
select is((select count(*)::int from public.report_handovers('13000000-0000-0000-0000-000000000001', '{"department_id":"13d00000-0000-0000-0000-000000000001"}')), 5,
  'department filter matches either party');
select results_eq(
  $$select handover_id from public.report_handovers('13000000-0000-0000-0000-000000000001', '{"location_id":"13c00000-0000-0000-0000-000000000002"}')$$,
  $$select pg_temp.hid('05')$$, 'location filter uses the handover location');
select is((select count(*)::int from public.report_handovers('13000000-0000-0000-0000-000000000001',
  jsonb_build_object('from', pg_temp.today(), 'to', pg_temp.today()))), 7, 'today (org time zone) includes everything');
select is((select count(*)::int from public.report_handovers('13000000-0000-0000-0000-000000000001',
  jsonb_build_object('to', pg_temp.today(-1)))), 0, 'a range ending yesterday includes nothing');
select is((select count(*)::int from public.report_handovers('13000000-0000-0000-0000-000000000001',
  jsonb_build_object('from', pg_temp.today(1)))), 0, 'a range starting tomorrow includes nothing');

-- ══ open_discrepancies ══
select results_eq(
  $$select type::text, description, reported_by_name, asset_tag, sender_name, receiver_name, handover_status::text, age_days
    from public.open_discrepancies('13000000-0000-0000-0000-000000000001')$$,
  $$values ('damage', 'Cracked hinge', 'Carol Member', 'LAP-2', 'Olivia Owner', 'Carol Member', 'completed', 0)$$,
  'the open discrepancy with its context');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001311","role":"authenticated"}';
select is((select count(*)::int from public.open_discrepancies('13000000-0000-0000-0000-000000000002')), 0,
  'Org S has no open discrepancies');

-- ══ my_activity ══
create function pg_temp.act(u text) returns table (event text, handover_id uuid, my_role text, counterparty text)
language plpgsql as $f$
begin
  perform pg_temp.as_user(u);
  return query select a.event, a.handover_id, a.my_role, a.counterparty_name
               from public.my_activity('13000000-0000-0000-0000-000000000001') a;
end;
$f$;
grant execute on function pg_temp.act(text) to authenticated;

select results_eq(
  $$select event, handover_id, my_role, counterparty from pg_temp.act('1303') order by handover_id, event$$,
  $$select * from (values
      ('handover_completed', pg_temp.hid('01'), 'receiver', 'Olivia Owner'),
      ('handover_requested', pg_temp.hid('01'), 'receiver', 'Olivia Owner'),
      ('handover_rejected',  pg_temp.hid('03'), 'receiver', 'Olivia Owner'),
      ('handover_requested', pg_temp.hid('03'), 'receiver', 'Olivia Owner'),
      ('handover_requested', pg_temp.hid('06'), 'sender', 'Mia Manager'),
      ('returned',           pg_temp.hid('06'), 'sender', 'Mia Manager')) v(e, h, r, c)
    order by h, e$$,
  'Bob sees the lifecycle of his own handovers only');
select is((select count(*)::int from pg_temp.act('1305')), 5, 'Dan sees his five handover events (04, 05, 07)');
select is((select count(*)::int from pg_temp.act('1305') a where a.handover_id = pg_temp.hid('04') and a.event = 'handover_cancelled'), 1,
  'a member sees the cancellation of a handover addressed to them');
select is((select count(*)::int from pg_temp.act('1301') a where a.handover_id = pg_temp.hid('05')), 0,
  'the owner''s activity excludes handovers they had no part in');
select is((select count(*)::int from pg_temp.act('1301') a where a.event = 'created'), 6,
  'the owner''s activity includes the assets they created');
select is((select count(*)::int from pg_temp.act('1301') a where a.event = 'status_changed' and a.handover_id is not null), 0,
  'asset side effects of handovers are left out');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001303","role":"authenticated"}';
select is((select count(*)::int from public.my_activity('13000000-0000-0000-0000-000000000001', 2)), 2, 'p_limit caps the rows');
select throws_ok($$select * from public.my_activity('13000000-0000-0000-0000-000000000001', 0)$$,
  'P0001', 'VALIDATION_FAILED', 'p_limit below 1 is rejected');
select throws_ok($$select * from public.my_activity('13000000-0000-0000-0000-000000000001', 201)$$,
  'P0001', 'VALIDATION_FAILED', 'p_limit above 200 is rejected');
select results_eq(
  $$select asset_tag, actor_name, handover_type::text, receipt_number is not null from public.my_activity('13000000-0000-0000-0000-000000000001')
    where event = 'handover_completed'$$,
  $$values ('LAP-1', 'Bob Member', 'issue', true)$$, 'rows carry asset, actor and handover context');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001312","role":"authenticated"}';
select is((select count(*)::int from public.my_activity('13000000-0000-0000-0000-000000000002')), 2,
  'Yara (Org S) sees her two events and nothing from Org R');

-- ══ Discrepancy workflow: resolving empties the queue ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001302","role":"authenticated"}';
select lives_ok($$select public.resolve_discrepancy(
    (select discrepancy_id from public.open_discrepancies('13000000-0000-0000-0000-000000000001')), 'Hinge replaced')$$,
  'a manager resolves the discrepancy');
select is((select count(*)::int from public.open_discrepancies('13000000-0000-0000-0000-000000000001')), 0, 'the queue is empty');
select is((select open_discrepancies from public.report_assets('13000000-0000-0000-0000-000000000001') where asset_tag = 'LAP-2'), 0,
  'report_assets no longer counts it');
select results_eq(
  $$select discrepancy_count, open_discrepancy_count from public.report_handovers('13000000-0000-0000-0000-000000000001')
    where handover_id = pg_temp.hid('02')$$,
  $$values (1, 0)$$, 'report_handovers keeps the total and drops the open count');
select is((select sum(open_discrepancies)::int from public.report_departments('13000000-0000-0000-0000-000000000001')), 0,
  'report_departments no longer counts it');

-- ══ Empty organization ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001321","role":"authenticated"}';
select is((select count(*)::int from public.report_assets('13000000-0000-0000-0000-000000000003')), 0, 'empty org: no assets');
select is((select count(*)::int from public.report_handovers('13000000-0000-0000-0000-000000000003')), 0, 'empty org: no handovers');
select is((select count(*)::int from public.open_discrepancies('13000000-0000-0000-0000-000000000003')), 0, 'empty org: no discrepancies');
select results_eq(
  $$select department_id, members, assets_held, handovers_in_range, open_discrepancies
    from public.report_departments('13000000-0000-0000-0000-000000000003')$$,
  $$values (null::uuid, 1, 0, 0, 0)$$, 'empty org: only the no-department row with the owner');
select results_eq(
  $$select handovers_sent, last_activity_at from public.report_members('13000000-0000-0000-0000-000000000003')$$,
  $$values (0, null::timestamptz)$$, 'empty org: the owner with no activity');
select is((select count(*)::int from public.my_activity('13000000-0000-0000-0000-000000000003')), 0, 'empty org: no activity');

-- ══ Indexes ══
select has_index('public', 'handovers', 'handovers_org_created_idx', 'handovers (organization_id, created_at) index');
select has_index('public', 'handovers', 'handovers_org_completed_idx', 'completed handovers by organization index');
select has_index('public', 'asset_assignments', 'asset_assignments_org_active_idx', 'open assignments by organization index');
select has_index('public', 'handover_discrepancies', 'handover_discrepancies_org_created_idx', 'discrepancies by organization index');
select has_index('public', 'asset_history', 'asset_history_actor_idx', 'history by actor index');

select * from finish();
rollback;
