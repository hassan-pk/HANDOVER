-- M3: immutability, receipts, RLS visibility and cross-organization isolation, notifications, dashboard and storage.
begin;
create extension if not exists pgtap with schema extensions;
select plan(98);

-- ── Fixture (shared by the 05–07 handover test files) ─────────────────────────
-- Org A (receipt prefix ACME): Olivia owner, Mia manager, Bob and Carol members, Sam suspended.
-- Org B (prefix HO): Zed owner, Yara member. Member ids end in the same digits as the user ids.
-- Assets in A: 1 Laptop, 2 Phone, 3 Monitor (available), 4 Drill (maintenance), 5 Old laptop
-- (archived), 6 Projector (retired). Asset in B: Van.
create temp table vars (k text primary key, v jsonb);
grant all on vars to authenticated, service_role;

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-00000000a001', 'olivia@a.test', '{"full_name":"Olivia Owner"}'),
  ('00000000-0000-0000-0000-00000000a002', 'mia@a.test',    '{"full_name":"Mia Manager"}'),
  ('00000000-0000-0000-0000-00000000a003', 'bob@a.test',    '{"full_name":"Bob Member"}'),
  ('00000000-0000-0000-0000-00000000a004', 'carol@a.test',  '{"full_name":"Carol Member"}'),
  ('00000000-0000-0000-0000-00000000a005', 'sam@a.test',    '{"full_name":"Sam Suspended"}'),
  ('00000000-0000-0000-0000-00000000b001', 'zed@b.test',    '{"full_name":"Zed Other"}'),
  ('00000000-0000-0000-0000-00000000b002', 'yara@b.test',   '{"full_name":"Yara Other"}');

insert into public.organizations (id, name, created_by, receipt_prefix, timezone) values
  ('0a000000-0000-0000-0000-000000000000', 'Org A', '00000000-0000-0000-0000-00000000a001', 'ACME', 'Europe/London'),
  ('0b000000-0000-0000-0000-000000000000', 'Org B', '00000000-0000-0000-0000-00000000b001', 'HO', 'UTC');

insert into public.organization_members (id, organization_id, user_id, role, status) values
  ('0e000000-0000-0000-0000-00000000a001', '0a000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-00000000a001', 'owner', 'active'),
  ('0e000000-0000-0000-0000-00000000a002', '0a000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-00000000a002', 'manager', 'active'),
  ('0e000000-0000-0000-0000-00000000a003', '0a000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-00000000a003', 'member', 'active'),
  ('0e000000-0000-0000-0000-00000000a004', '0a000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-00000000a004', 'member', 'active'),
  ('0e000000-0000-0000-0000-00000000a005', '0a000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-00000000a005', 'member', 'suspended'),
  ('0e000000-0000-0000-0000-00000000b001', '0b000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-00000000b001', 'owner', 'active'),
  ('0e000000-0000-0000-0000-00000000b002', '0b000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-00000000b002', 'member', 'active');

insert into public.locations (id, organization_id, name, archived_at) values
  ('0c000000-0000-0000-0000-00000000a001', '0a000000-0000-0000-0000-000000000000', 'Warehouse', null),
  ('0c000000-0000-0000-0000-00000000a002', '0a000000-0000-0000-0000-000000000000', 'Old site', now()),
  ('0c000000-0000-0000-0000-00000000b001', '0b000000-0000-0000-0000-000000000000', 'B office', null);

-- Assets are created by a manager of their organization (the M2 insert trigger requires one).
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a001","role":"authenticated"}';
insert into public.assets (id, client_id, organization_id, asset_tag, name, category) values
  ('aa000000-0000-0000-0000-000000000001', 'ac000000-0000-0000-0000-000000000001', '0a000000-0000-0000-0000-000000000000', 'LAP-1', 'Laptop', 'IT'),
  ('aa000000-0000-0000-0000-000000000002', 'ac000000-0000-0000-0000-000000000002', '0a000000-0000-0000-0000-000000000000', 'PHN-1', 'Phone', 'IT'),
  ('aa000000-0000-0000-0000-000000000003', 'ac000000-0000-0000-0000-000000000003', '0a000000-0000-0000-0000-000000000000', 'MON-1', 'Monitor', 'IT'),
  ('aa000000-0000-0000-0000-000000000004', 'ac000000-0000-0000-0000-000000000004', '0a000000-0000-0000-0000-000000000000', 'DRL-1', 'Drill', 'Tools'),
  ('aa000000-0000-0000-0000-000000000005', 'ac000000-0000-0000-0000-000000000005', '0a000000-0000-0000-0000-000000000000', 'LAP-0', 'Old laptop', 'IT'),
  ('aa000000-0000-0000-0000-000000000006', 'ac000000-0000-0000-0000-000000000006', '0a000000-0000-0000-0000-000000000000', 'PRJ-1', 'Projector', 'AV');
update public.assets set status = 'maintenance' where id = 'aa000000-0000-0000-0000-000000000004';
update public.assets set archived_at = now() where id = 'aa000000-0000-0000-0000-000000000005';
update public.assets set status = 'retired' where id = 'aa000000-0000-0000-0000-000000000006';
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000b001","role":"authenticated"}';
insert into public.assets (id, client_id, organization_id, asset_tag, name, category) values
  ('bb000000-0000-0000-0000-000000000001', 'bc000000-0000-0000-0000-000000000001', '0b000000-0000-0000-0000-000000000000', 'VAN-1', 'Van', 'Vehicles');
set local request.jwt.claims = '';

-- Handover client ids are c0000000-…-0000000000NN; sender ack client ids d0…NN; receiver ack client ids e0…NN.
-- pg_temp.ho(NN, type, asset digit, sender digit, receiver digit[, extra]) builds an Org A submit payload.
create function pg_temp.ho(c text, typ text, asset text, sender text, receiver text, extra jsonb default '{}')
returns jsonb language sql as $f$
  select jsonb_build_object(
    'client_id', 'c0000000-0000-0000-0000-0000000000' || c,
    'organization_id', '0a000000-0000-0000-0000-000000000000',
    'type', typ,
    'asset_id', 'aa000000-0000-0000-0000-00000000000' || asset,
    'sender_member_id', '0e000000-0000-0000-0000-00000000a00' || sender,
    'receiver_member_id', '0e000000-0000-0000-0000-00000000a00' || receiver,
    'sender_ack', jsonb_build_object('client_id', 'd0000000-0000-0000-0000-0000000000' || c, 'condition', 'good')
  ) || extra
$f$;

-- Storage path inside handover NN's folder in Org A.
create function pg_temp.path(c text, file text)
returns text language sql as $f$
  select '0a000000-0000-0000-0000-000000000000/c0000000-0000-0000-0000-0000000000' || c || '/' || file
$f$;

-- Server id of handover NN (looked up as the table owner, whatever role is active).
create function pg_temp.hid(c text)
returns uuid language sql security definer as $f$
  select id from public.handovers where client_id = ('c0000000-0000-0000-0000-0000000000' || c)::uuid
$f$;

-- respond_to_handover payload for handover NN with receiver ack client id e0…RR.
create function pg_temp.resp(c text, r text, decision text, extra jsonb default '{}')
returns jsonb language sql as $f$
  select jsonb_build_object(
    'handover_id', pg_temp.hid(c),
    'client_id', 'e0000000-0000-0000-0000-0000000000' || r,
    'decision', decision,
    'condition', 'good'
  ) || extra
$f$;

-- ══ Scenario ══
-- H01: Olivia → Bob, laptop, completed with one discrepancy.  H02: Olivia → Carol, phone, pending.
-- HB:  Zed → Yara in Org B, pending.
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a001","role":"authenticated"}';
insert into vars select 'h01', public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3', jsonb_build_object(
  'accessories', '[{"name":"Charger","present_at_send":true}]'::jsonb,
  'photo_paths', jsonb_build_array(pg_temp.path('01', 'p1.jpg')))));
insert into vars select 'h02', public.submit_handover(pg_temp.ho('02', 'issue', '2', '1', '4',
  jsonb_build_object('photo_paths', jsonb_build_array(pg_temp.path('02', 'p1.jpg')))));
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a003","role":"authenticated"}';
insert into vars select 'r01', public.respond_to_handover(pg_temp.resp('01', '01', 'accepted_with_discrepancies',
  '{"discrepancies":[{"type":"damage","description":"Scratch"}]}'));
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000b001","role":"authenticated"}';
insert into vars select 'hb', public.submit_handover(jsonb_build_object(
  'client_id', 'cb000000-0000-0000-0000-000000000001', 'organization_id', '0b000000-0000-0000-0000-000000000000',
  'type', 'issue', 'asset_id', 'bb000000-0000-0000-0000-000000000001',
  'sender_member_id', '0e000000-0000-0000-0000-00000000b001', 'receiver_member_id', '0e000000-0000-0000-0000-00000000b002',
  'sender_ack', jsonb_build_object('client_id', 'db000000-0000-0000-0000-000000000001', 'condition', 'good')));
reset role;

-- ══ Privileges ══
select is(
  (select array_agg(f order by f) from unnest(array[
     'public.submit_handover(jsonb)', 'public.respond_to_handover(jsonb)', 'public.cancel_handover(uuid, text)',
     'public.resolve_discrepancy(uuid, text)', 'public.mark_notifications_read(uuid[])', 'public.dashboard_summary(uuid)']) f
   where has_function_privilege('anon', f, 'EXECUTE')),
  null, 'anonymous users cannot call any handover RPC');
select ok(
  (select bool_and(has_function_privilege('authenticated', f, 'EXECUTE')) from unnest(array[
     'public.submit_handover(jsonb)', 'public.respond_to_handover(jsonb)', 'public.cancel_handover(uuid, text)',
     'public.resolve_discrepancy(uuid, text)', 'public.mark_notifications_read(uuid[])', 'public.dashboard_summary(uuid)']) f),
  'signed-in users can call the handover RPCs');
select is(
  (select array_agg(t order by t) from unnest(array['handovers', 'handover_accessories', 'handover_acknowledgements',
     'handover_photos', 'handover_discrepancies', 'asset_assignments', 'notifications', 'asset_history']) t
   where has_table_privilege('authenticated', 'public.' || t, 'INSERT, UPDATE, DELETE, TRUNCATE')
      or has_any_column_privilege('authenticated', 'public.' || t, 'INSERT, UPDATE')
      or not has_table_privilege('authenticated', 'public.' || t, 'SELECT')),
  null, 'app users can only read the ledger tables; every write goes through RPCs');
select is(
  (select array_agg(t order by t) from unnest(array['handovers', 'handover_accessories', 'handover_acknowledgements',
     'handover_photos', 'handover_discrepancies', 'asset_assignments', 'notifications']) t
   where has_table_privilege('service_role', 'public.' || t, 'INSERT, DELETE, TRUNCATE')),
  null, 'the service role cannot insert or delete ledger rows');
select ok(not has_function_privilege('authenticated', 'private.handover_json(uuid)', 'EXECUTE')
          and not has_function_privilege('authenticated', 'private.expire_handovers(uuid)', 'EXECUTE')
          and not has_function_privilege('authenticated', 'private.notify(uuid, uuid, text, text, text, jsonb)', 'EXECUTE'),
  'internal helpers are not callable by app users');

-- ══ Immutability (as the table owner, who bypasses grants and RLS) ══
select throws_ok($$update public.handovers set notes = 'edited' where id = pg_temp.hid('01')$$,
  'P0001', 'APPEND_ONLY', 'a completed handover cannot be edited');
select throws_ok($$update public.handovers set status = 'cancelled', cancelled_at = now(), completed_at = null,
    receipt_number = null where id = pg_temp.hid('01')$$,
  'P0001', 'APPEND_ONLY', 'a completed handover cannot change status');
select throws_ok($$delete from public.handovers where id = pg_temp.hid('01')$$,
  'P0001', 'APPEND_ONLY', 'a completed handover cannot be deleted');
select throws_ok($$delete from public.handovers where id = pg_temp.hid('02')$$,
  'P0001', 'APPEND_ONLY', 'a pending handover cannot be deleted');
select throws_ok($$update public.handovers set status = 'cancelled', cancelled_at = now() where id = pg_temp.hid('02')$$,
  'P0001', 'APPEND_ONLY', 'a pending handover changes only inside the handover RPCs');
select throws_ok($q$do $d$ begin
    perform set_config('handover.internal', 'on', true);
    update public.handovers set receiver_member_id = '0e000000-0000-0000-0000-00000000a003' where id = pg_temp.hid('02');
  end $d$ $q$,
  'P0001', 'APPEND_ONLY', 'the parties of a handover never change, even inside the RPCs');
select throws_ok($$update public.handover_acknowledgements set condition = 'new'$$,
  'P0001', 'APPEND_ONLY', 'acknowledgements cannot be edited');
select throws_ok($$delete from public.handover_acknowledgements$$,
  'P0001', 'APPEND_ONLY', 'acknowledgements cannot be deleted');
select throws_ok($$update public.handover_photos set caption = 'x'$$,
  'P0001', 'APPEND_ONLY', 'handover photos cannot be edited');
select throws_ok($$delete from public.handover_photos$$,
  'P0001', 'APPEND_ONLY', 'handover photos cannot be deleted');
select throws_ok($q$do $d$ begin
    perform set_config('handover.internal', 'on', true);
    update public.handover_accessories set present_at_receipt = false where handover_id = pg_temp.hid('01');
  end $d$ $q$,
  'P0001', 'APPEND_ONLY', 'accessories of a completed handover cannot be changed');
select throws_ok($$update public.handover_accessories set name = 'Other' where handover_id = pg_temp.hid('01')$$,
  'P0001', 'APPEND_ONLY', 'accessory names cannot be changed');
select throws_ok($$delete from public.handover_accessories$$,
  'P0001', 'APPEND_ONLY', 'accessories cannot be deleted');
select throws_ok($$update public.handover_discrepancies set description = 'Nothing'$$,
  'P0001', 'APPEND_ONLY', 'a discrepancy''s report cannot be edited');
select throws_ok($$update public.handover_discrepancies set resolved_at = now()$$,
  'P0001', 'APPEND_ONLY', 'a resolution needs the resolver');
select throws_ok($$delete from public.handover_discrepancies$$,
  'P0001', 'APPEND_ONLY', 'discrepancies cannot be deleted');
select lives_ok($$update public.handover_discrepancies set resolved_at = now(),
    resolved_by = '0e000000-0000-0000-0000-00000000a002', resolution_note = 'ok'$$,
  'recording a resolution is the one allowed discrepancy update');
select throws_ok($$update public.handover_discrepancies set resolution_note = 'changed my mind'$$,
  'P0001', 'APPEND_ONLY', 'a resolution cannot be changed');
select throws_ok($$update public.asset_assignments set ended_at = now(), end_handover_id = pg_temp.hid('02')$$,
  'P0001', 'APPEND_ONLY', 'assignments end only through a handover');
select throws_ok($$update public.asset_assignments set member_id = '0e000000-0000-0000-0000-00000000a004'$$,
  'P0001', 'APPEND_ONLY', 'an assignment''s holder cannot be changed');
select throws_ok($$delete from public.asset_assignments$$,
  'P0001', 'APPEND_ONLY', 'assignments cannot be deleted');
select throws_ok($$update public.asset_history set details = '{}' where handover_id is not null$$,
  'P0001', 'APPEND_ONLY', 'handover history cannot be edited');
select throws_ok($$delete from public.asset_history where handover_id is not null$$,
  'P0001', 'APPEND_ONLY', 'handover history cannot be deleted');
select throws_ok($$update public.notifications set title = 'Changed'$$,
  'P0001', 'APPEND_ONLY', 'notification content cannot be changed');
select throws_ok($$insert into public.asset_history (organization_id, asset_id, event, handover_id)
    values ('0a000000-0000-0000-0000-000000000000', 'aa000000-0000-0000-0000-000000000001', 'x', gen_random_uuid())$$,
  '23503', null, 'asset history can only point at an existing handover');

-- ══ Receipt file: set once, by the service role only ══
select throws_ok(format($$update public.handovers set receipt_path = %L where id = pg_temp.hid('01')$$,
    '0a000000-0000-0000-0000-000000000000/' || pg_temp.hid('01') || '.pdf'),
  'P0001', 'APPEND_ONLY', 'even the table owner cannot attach a receipt');
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a001","role":"authenticated"}';
select throws_ok($$update public.handovers set receipt_path = 'x' where id = pg_temp.hid('01')$$,
  '42501', null, 'app users cannot attach a receipt');
set local role service_role;
set local request.jwt.claims = '{"role":"service_role"}';
select throws_ok(format($$update public.handovers set receipt_path = %L where id = pg_temp.hid('02')$$,
    '0a000000-0000-0000-0000-000000000000/' || pg_temp.hid('02') || '.pdf'),
  'P0001', 'APPEND_ONLY', 'a pending handover has no receipt');
select throws_ok($$update public.handovers set receipt_path = 'elsewhere.pdf' where id = pg_temp.hid('01')$$,
  '23514', null, 'the receipt path is {org}/{handover_id}.pdf');
select throws_ok($$update public.handovers set notes = 'x' where id = pg_temp.hid('01')$$,
  '42501', null, 'the service role can write no other column');
select lives_ok(format($$update public.handovers set receipt_path = %L, receipt_sha256 = %L where id = pg_temp.hid('01')$$,
    '0a000000-0000-0000-0000-000000000000/' || pg_temp.hid('01') || '.pdf', repeat('ab', 32)),
  'the receipt generator attaches the receipt');
select throws_ok(format($$update public.handovers set receipt_sha256 = %L where id = pg_temp.hid('01')$$, repeat('cd', 32)),
  'P0001', 'APPEND_ONLY', 'an attached receipt cannot be replaced');
select lives_ok($$update public.notifications set pushed_at = now() where recipient_member_id = '0e000000-0000-0000-0000-00000000a003'$$,
  'the push sender records delivery');
select throws_ok($$update public.notifications set pushed_at = now() + interval '1 minute'
    where recipient_member_id = '0e000000-0000-0000-0000-00000000a003'$$,
  'P0001', 'APPEND_ONLY', 'delivery is recorded once');
reset role;
select results_eq($$select receipt_path, receipt_sha256, updated_at = now() from public.handovers where id = pg_temp.hid('01')$$,
  $$select '0a000000-0000-0000-0000-000000000000/' || pg_temp.hid('01') || '.pdf', repeat('ab', 32), true$$,
  'the receipt reference is stored and updated_at moves for sync');

-- ══ Visibility (RLS) ══
set local role authenticated;
-- Bob: receiver of H01 only.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a003","role":"authenticated"}';
select set_eq($$select id from public.handovers$$, $$select pg_temp.hid('01')$$, 'a member sees only handovers they are party to');
select is((select count(*)::int from public.handover_acknowledgements where handover_id <> pg_temp.hid('01')), 0,
  'a member sees no acknowledgements of other handovers');
select is((select count(*)::int from public.handover_acknowledgements), 2, 'a party sees both acknowledgements');
select is((select count(*)::int from public.handover_photos where handover_id <> pg_temp.hid('01')), 0,
  'a member sees no photos of other handovers');
select is((select count(*)::int from public.handover_accessories), 1, 'a party sees the accessories');
select is((select count(*)::int from public.handover_discrepancies), 1, 'a party sees the discrepancies');
select set_eq($$select member_id from public.asset_assignments$$, $$values ('0e000000-0000-0000-0000-00000000a003'::uuid)$$,
  'a member sees the custody of assets they hold');
select is((select count(*)::int from public.notifications where recipient_member_id <> '0e000000-0000-0000-0000-00000000a003'), 0,
  'a member sees only their own notifications');
select is((select count(*)::int from public.asset_history where handover_id = pg_temp.hid('02')), 0,
  'a member does not see the history events of other people''s handovers');
select ok((select count(*) from public.asset_history where handover_id is null and asset_id = 'aa000000-0000-0000-0000-000000000002') > 0,
  'a member still sees events that are not about a handover');

-- Carol: receiver of H02 only.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a004","role":"authenticated"}';
select set_eq($$select id from public.handovers$$, $$select pg_temp.hid('02')$$, 'another member sees only their own handover');
select is((select count(*)::int from public.handover_discrepancies) + (select count(*)::int from public.asset_assignments)
          + (select count(*)::int from public.handover_accessories),
  0, 'a member who never held the laptop sees none of its custody, accessories or discrepancies');
select is((select count(*)::int from public.asset_history where handover_id = pg_temp.hid('01')), 0,
  'and none of its handover events');
select is((select count(*)::int from public.asset_history where handover_id = pg_temp.hid('02')), 1,
  'a party sees their handover''s events');

-- Mia (manager, not a party): the whole organization, nothing of Org B.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a002","role":"authenticated"}';
select set_eq($$select id from public.handovers$$, $$select pg_temp.hid('01') union select pg_temp.hid('02')$$,
  'a manager sees every handover of the organization and none of others');
select ok((select count(*) = 1 from public.handover_discrepancies) and (select count(*) = 1 from public.asset_assignments)
          and (select count(*) = 3 from public.handover_acknowledgements),
  'a manager sees all custody, acknowledgements and discrepancies of the organization');
select is((select count(*)::int from public.notifications), 0, 'a manager does not read other people''s notifications');

-- Sam (suspended) sees nothing.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a005","role":"authenticated"}';
select is((select count(*)::int from public.handovers) + (select count(*)::int from public.notifications)
          + (select count(*)::int from public.asset_assignments), 0, 'a suspended member sees nothing');

-- Zed (owner of Org B) sees nothing of Org A in any new table.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000b001","role":"authenticated"}';
select is((select count(*)::int from public.handovers where organization_id = '0a000000-0000-0000-0000-000000000000'), 0,
  'cross-org: handovers are isolated');
select is((select count(*)::int from public.handover_accessories where organization_id = '0a000000-0000-0000-0000-000000000000'), 0,
  'cross-org: accessories are isolated');
select is((select count(*)::int from public.handover_acknowledgements where organization_id = '0a000000-0000-0000-0000-000000000000'), 0,
  'cross-org: acknowledgements are isolated');
select is((select count(*)::int from public.handover_photos where organization_id = '0a000000-0000-0000-0000-000000000000'), 0,
  'cross-org: photos are isolated');
select is((select count(*)::int from public.handover_discrepancies where organization_id = '0a000000-0000-0000-0000-000000000000'), 0,
  'cross-org: discrepancies are isolated');
select is((select count(*)::int from public.asset_assignments where organization_id = '0a000000-0000-0000-0000-000000000000'), 0,
  'cross-org: assignments are isolated');
select is((select count(*)::int from public.notifications where organization_id = '0a000000-0000-0000-0000-000000000000'), 0,
  'cross-org: notifications are isolated');
select is((select count(*)::int from public.asset_history where organization_id = '0a000000-0000-0000-0000-000000000000'), 0,
  'cross-org: asset history is isolated');
select set_eq($$select id from public.handovers$$, $$select (v->>'id')::uuid from vars where k = 'hb'$$,
  'an owner sees their own organization''s handovers');
select throws_ok($$select public.respond_to_handover(pg_temp.resp('02', '99', 'confirmed'))$$,
  'P0001', 'NOT_HANDOVER_PARTY', 'cross-org: cannot respond');
select throws_ok($$select public.cancel_handover(pg_temp.hid('02'), null)$$,
  'P0001', 'NOT_AUTHORIZED', 'cross-org: cannot cancel');
select throws_ok($$select public.dashboard_summary('0a000000-0000-0000-0000-000000000000')$$,
  'P0001', 'NOT_AUTHORIZED', 'cross-org: no dashboard');

-- ══ Notifications are marked read only by their recipient ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a003","role":"authenticated"}';
select throws_ok($$update public.notifications set read_at = now()$$, '42501', null,
  'notifications are not updated directly; use mark_notifications_read');
select is(public.mark_notifications_read(array(select id from public.notifications)
                                         || 'f0000000-0000-0000-0000-0000000000ff'::uuid), 1,
  'the recipient marks their notification read');
reset role;
insert into vars select 'olivia_notif', to_jsonb(id::text) from public.notifications
  where recipient_member_id = '0e000000-0000-0000-0000-00000000a001' limit 1;
set local role authenticated;
select is(public.mark_notifications_read(array[(select (v#>>'{}')::uuid from vars where k = 'olivia_notif')]), 0,
  'someone else''s notification is not marked');
select is(public.mark_notifications_read(array(select id from public.notifications)), 0, 'marking twice changes nothing');
reset role;
select ok((select read_at is null from public.notifications where id = (select (v#>>'{}')::uuid from vars where k = 'olivia_notif'))
          and (select bool_and(read_at = now()) from public.notifications where recipient_member_id = '0e000000-0000-0000-0000-00000000a003'),
  'only the recipient''s notification has read_at');
set local role authenticated;
set local request.jwt.claims = '{"role":"authenticated"}';
select throws_ok($$select public.mark_notifications_read('{}')$$, 'P0001', 'NOT_AUTHORIZED',
  'a caller without a user id cannot mark notifications');

-- ══ dashboard_summary ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a005","role":"authenticated"}';
select throws_ok($$select public.dashboard_summary('0a000000-0000-0000-0000-000000000000')$$,
  'P0001', 'NOT_AUTHORIZED', 'a suspended member gets no dashboard');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a003","role":"authenticated"}';
insert into vars select 'dash_bob', public.dashboard_summary('0a000000-0000-0000-0000-000000000000');
select results_eq(
  $$select (v->>'total_assets')::int, (v->>'available')::int, (v->>'assigned')::int, (v->>'maintenance')::int,
           (v->>'pending_handovers')::int, (v->>'my_pending_actions')::int, (v->>'my_assets')::int
    from vars where k = 'dash_bob'$$,
  $$values (5, 2, 1, 1, 1, 0, 1)$$,
  'a member gets organization-wide counts and their own pending actions');
select set_eq($$select (r->>'id')::uuid from vars, jsonb_array_elements(v->'recent') r where k = 'dash_bob'$$,
  $$select id from public.asset_history$$,
  'a member''s recent events are exactly the history rows RLS lets them read');
select ok((select bool_and(r ? 'asset_name' and r ? 'event' and r ? 'occurred_at')
           from vars, jsonb_array_elements(v->'recent') r where k = 'dash_bob'),
  'recent events carry the asset name');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a004","role":"authenticated"}';
select is((public.dashboard_summary('0a000000-0000-0000-0000-000000000000') ->> 'my_pending_actions')::int, 1,
  'the receiver of a pending handover has one pending action');
select is((select count(*)::int from jsonb_array_elements(public.dashboard_summary('0a000000-0000-0000-0000-000000000000') -> 'recent') r
           where r->>'handover_id' = pg_temp.hid('01')::text), 0,
  'another member''s handover events stay out of the dashboard');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a002","role":"authenticated"}';
select is((select count(distinct r->>'handover_id')::int
           from jsonb_array_elements(public.dashboard_summary('0a000000-0000-0000-0000-000000000000') -> 'recent') r
           where r->>'handover_id' is not null), 2,
  'a manager''s dashboard shows every handover''s events');

-- ══ Storage ══
reset role;
select results_eq(
  $$select id, public, file_size_limit from storage.buckets where id in ('handover-photos', 'signatures', 'receipts') order by id$$,
  $$values ('handover-photos'::text, false, 5242880::bigint), ('receipts', false, 10485760::bigint), ('signatures', false, 1048576::bigint)$$,
  'handover buckets are private with size limits');
select is(
  (select count(*)::int from pg_policies where schemaname = 'storage' and tablename = 'objects' and cmd in ('UPDATE', 'DELETE', 'ALL')
     and (coalesce(qual, '') || coalesce(with_check, '')) ~ '(handover-photos|signatures|receipts)'),
  0, 'no policy lets app users change or delete handover evidence or receipts');
select is(
  (select count(*)::int from pg_policies where schemaname = 'storage' and tablename = 'objects' and cmd = 'INSERT'
     and with_check ~ 'receipts'),
  0, 'no policy lets app users write receipts');

set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a003","role":"authenticated"}';
select lives_ok(format($$insert into storage.objects (bucket_id, name) values ('handover-photos', %L)$$, pg_temp.path('01', 'bob.jpg')),
  'a member uploads a photo into a handover folder of their organization');
select lives_ok(format($$insert into storage.objects (bucket_id, name) values ('signatures', %L)$$, pg_temp.path('01', 'receiver.png')),
  'a member uploads a signature');
select lives_ok(format($$insert into storage.objects (bucket_id, name) values ('handover-photos', %L)$$, pg_temp.path('77', 'draft.jpg')),
  'a member uploads for a handover that is not submitted yet (offline outbox)');
select throws_ok($$insert into storage.objects (bucket_id, name)
    values ('handover-photos', '0b000000-0000-0000-0000-000000000000/cb000000-0000-0000-0000-000000000001/x.jpg')$$,
  '42501', null, 'a member cannot upload into another organization''s folder');
select throws_ok($$insert into storage.objects (bucket_id, name)
    values ('handover-photos', '0a000000-0000-0000-0000-000000000000/not-a-uuid/x.jpg')$$,
  '42501', null, 'the second folder must be a handover client_id');
select throws_ok(format($$insert into storage.objects (bucket_id, name) values ('handover-photos', %L)$$, pg_temp.path('01', 'a/b.jpg')),
  '42501', null, 'no deeper folders');
select throws_ok(format($$insert into storage.objects (bucket_id, name) values ('receipts', %L)$$,
    '0a000000-0000-0000-0000-000000000000/' || pg_temp.hid('01') || '.pdf'),
  '42501', null, 'app users cannot write receipts');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a005","role":"authenticated"}';
select throws_ok(format($$insert into storage.objects (bucket_id, name) values ('handover-photos', %L)$$, pg_temp.path('01', 'sam.jpg')),
  '42501', null, 'a suspended member cannot upload');

-- The receipt generator writes receipts; Carol's evidence for H02 exists too.
reset role;
insert into storage.objects (bucket_id, name) values
  ('receipts', '0a000000-0000-0000-0000-000000000000/' || pg_temp.hid('01') || '.pdf'),
  ('handover-photos', pg_temp.path('02', 'p1.jpg')),
  ('receipts', '0b000000-0000-0000-0000-000000000000/' || pg_temp.hid('02') || '.pdf');  -- wrong org prefix on purpose

set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a003","role":"authenticated"}';
select set_eq($$select name from storage.objects where bucket_id in ('handover-photos', 'signatures', 'receipts')$$,
  $$values (pg_temp.path('01', 'bob.jpg')), (pg_temp.path('01', 'receiver.png')),
           ('0a000000-0000-0000-0000-000000000000/' || pg_temp.hid('01') || '.pdf')$$,
  'a party reads their handover''s files and receipt, nothing else (not even their own unsubmitted upload)');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a004","role":"authenticated"}';
select set_eq($$select name from storage.objects where bucket_id in ('handover-photos', 'signatures', 'receipts')$$,
  $$values (pg_temp.path('02', 'p1.jpg'))$$,
  'another member reads only their own handover''s files');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a002","role":"authenticated"}';
select is((select count(*)::int from storage.objects where bucket_id in ('handover-photos', 'signatures', 'receipts')), 5,
  'a manager reads every handover file and receipt of the organization');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000b001","role":"authenticated"}';
select is((select count(*)::int from storage.objects where bucket_id in ('handover-photos', 'signatures', 'receipts')), 1,
  'cross-org: another organization''s owner reads none of these files (only the object filed under their own org)');

select * from finish();
rollback;
