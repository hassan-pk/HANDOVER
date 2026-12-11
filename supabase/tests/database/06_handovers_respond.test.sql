-- M3: respond_to_handover, the issue → transfer → return lifecycle, receipts, cancel, discrepancies and expiry.
begin;
create extension if not exists pgtap with schema extensions;
select plan(95);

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

-- Org B gets a second member's view later; Org A's history starts empty of handover events.
-- ══ Step 1: Olivia issues the laptop to Bob ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a001","role":"authenticated"}';
insert into vars select 'h01', public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3', jsonb_build_object(
  'location_id', '0c000000-0000-0000-0000-00000000a001',
  'accessories', '[{"name":"Charger","present_at_send":true},{"name":"Bag","present_at_send":true}]'::jsonb)));
insert into vars select 'h01_acc1', to_jsonb(a->>'id') from vars, jsonb_array_elements(v->'accessories') a
  where k = 'h01' and a->>'name' = 'Charger';
insert into vars select 'h01_acc2', to_jsonb(a->>'id') from vars, jsonb_array_elements(v->'accessories') a
  where k = 'h01' and a->>'name' = 'Bag';

-- ══ respond_to_handover: who may respond, payload rules ══
set local request.jwt.claims = '{"role":"authenticated"}';
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed'))$$,
  'P0001', 'NOT_AUTHORIZED', 'a caller without a user id cannot respond');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a004","role":"authenticated"}';
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed'))$$,
  'P0001', 'NOT_HANDOVER_PARTY', 'another member cannot respond');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a001","role":"authenticated"}';
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed'))$$,
  'P0001', 'NOT_HANDOVER_PARTY', 'the sender cannot respond to their own handover');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000b001","role":"authenticated"}';
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed'))$$,
  'P0001', 'NOT_HANDOVER_PARTY', 'a member of another organization cannot respond');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a003","role":"authenticated"}';
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed',
    '{"handover_id":"c0000000-0000-0000-0000-0000000000ff"}'))$$,
  'P0001', 'NOT_HANDOVER_PARTY', 'an unknown handover cannot be answered');
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'maybe'))$$,
  'P0001', 'VALIDATION_FAILED', 'an unknown decision is rejected');
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed') - 'condition')$$,
  'P0001', 'VALIDATION_FAILED', 'the receiver''s condition is required');
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed',
    '{"discrepancies":[{"type":"damage","description":"Dent"}]}'))$$,
  'P0001', 'VALIDATION_FAILED', 'a confirmation cannot carry discrepancies');
select throws_ok(format($$select public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed', '{"accessories":[{"id":%s,"present_at_receipt":false}]}'))$$,
    (select v from vars where k = 'h01_acc1')),
  'P0001', 'VALIDATION_FAILED', 'a confirmation cannot report a missing accessory');
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'accepted_with_discrepancies'))$$,
  'P0001', 'VALIDATION_FAILED', 'accepting with discrepancies needs at least one');
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'rejected'))$$,
  'P0001', 'VALIDATION_FAILED', 'a rejection needs notes or a discrepancy');
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'accepted_with_discrepancies',
    '{"discrepancies":[{"type":"scratched","description":"Dent"}]}'))$$,
  'P0001', 'VALIDATION_FAILED', 'an unknown discrepancy type is rejected');
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'accepted_with_discrepancies',
    '{"discrepancies":[{"type":"damage","description":"   "}]}'))$$,
  'P0001', 'VALIDATION_FAILED', 'a discrepancy needs a description');
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'accepted_with_discrepancies',
    '{"discrepancies":[{"type":"missing_accessory","description":"x","accessory_id":"aa000000-0000-0000-0000-000000000001"}]}'))$$,
  'P0001', 'VALIDATION_FAILED', 'a discrepancy can only point at an accessory of this handover');
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed',
    '{"accessories":[{"id":"aa000000-0000-0000-0000-000000000001","present_at_receipt":true}]}'))$$,
  'P0001', 'VALIDATION_FAILED', 'an accessory of another handover is rejected');
select throws_ok(format($$select public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed', '{"accessories":[{"id":%s,"present_at_receipt":true},{"id":%s,"present_at_receipt":true}]}'))$$,
    (select v from vars where k = 'h01_acc1'), (select v from vars where k = 'h01_acc1')),
  'P0001', 'VALIDATION_FAILED', 'an accessory cannot be listed twice');
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed',
    '{"photo_paths":["0a000000-0000-0000-0000-000000000000/elsewhere/p.jpg"]}'))$$,
  'P0001', 'VALIDATION_FAILED', 'a receiver photo outside the handover folder is rejected');
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed',
    '{"signature_path":"0a000000-0000-0000-0000-000000000000/c0000000-0000-0000-0000-000000000001/sig.gif"}'))$$,
  'P0001', 'VALIDATION_FAILED', 'a signature that is not an image path is rejected');
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed',
    '{"client_id":"d0000000-0000-0000-0000-000000000001"}'))$$,
  'P0001', 'VALIDATION_FAILED', 'the sender acknowledgement''s client_id cannot be reused for the response');

reset role;
update public.organizations set require_signature = true where id = '0a000000-0000-0000-0000-000000000000';
set local role authenticated;
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed'))$$,
  'P0001', 'SIGNATURE_REQUIRED', 'accepting needs a signature when the organization requires one');
reset role;
update public.organizations set require_signature = false where id = '0a000000-0000-0000-0000-000000000000';
select is((select status::text from public.handovers where id = pg_temp.hid('01')), 'pending',
  'failed responses leave the handover pending');

-- ══ Step 2: Bob confirms ══
set local role authenticated;
insert into vars select 'r01', public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed', jsonb_build_object(
  'condition', 'fair', 'notes', 'All good',
  'signature_path', pg_temp.path('01', 'receiver.png'),
  'photo_paths', jsonb_build_array(pg_temp.path('01', 'r1.jpg')),
  'accessories', jsonb_build_array(
     jsonb_build_object('id', (select v from vars where k = 'h01_acc1'), 'present_at_receipt', true)))));

select results_eq(
  $$select v->>'status', v->>'receipt_number', (v->>'completed_at')::timestamptz from vars where k = 'r01'$$,
  $$select 'completed', 'ACME-' || to_char(now() at time zone 'Europe/London', 'YYYY') || '-000001', now()$$,
  'the handover is completed with the first receipt number of the organization (prefix-year-sequence)');
select results_eq(
  $$select a->>'party', a->>'decision', a->>'condition', a->>'user_id' from vars, jsonb_array_elements(v->'acknowledgements') a
    where k = 'r01' order by 1$$,
  $$values ('receiver', 'confirmed', 'fair', '00000000-0000-0000-0000-00000000a003'),
           ('sender', 'confirmed', 'good', '00000000-0000-0000-0000-00000000a001')$$,
  'both acknowledgements are returned');
select results_eq(
  $$select a->>'name', a->>'present_at_receipt' from vars, jsonb_array_elements(v->'accessories') a where k = 'r01'$$,
  $$values ('Charger', 'true'), ('Bag', null)$$,
  'present_at_receipt is recorded for the accessories the receiver inspected');
select is((select count(*)::int from vars, jsonb_array_elements(v->'photos') p where k = 'r01' and p->>'party' = 'receiver'),
  1, 'receiver photos are recorded');

reset role;
select results_eq(
  $$select status::text, condition::text, location_id from public.assets where id = 'aa000000-0000-0000-0000-000000000001'$$,
  $$values ('assigned', 'fair', '0c000000-0000-0000-0000-00000000a001'::uuid)$$,
  'the asset is assigned, takes the receiver''s condition and the handover location');
select results_eq(
  $$select member_id, start_handover_id, started_at, ended_at from public.asset_assignments
    where asset_id = 'aa000000-0000-0000-0000-000000000001'$$,
  $$select '0e000000-0000-0000-0000-00000000a003'::uuid, pg_temp.hid('01'), now(), null::timestamptz$$,
  'Bob holds the asset through an assignment opened by the handover');
select set_eq(
  $$select event from public.asset_history where handover_id = pg_temp.hid('01')$$,
  $$values ('handover_requested'), ('handover_completed'), ('status_changed'), ('updated')$$,
  'request, completion and the resulting asset changes are in the history, linked to the handover');
select is((select details->>'receipt_number' from public.asset_history
           where handover_id = pg_temp.hid('01') and event = 'handover_completed'),
  (select v->>'receipt_number' from vars where k = 'r01'), 'the completion event carries the receipt number');
select results_eq(
  $$select recipient_member_id, type from public.notifications where data->>'handover_id' = pg_temp.hid('01')::text
    order by created_at, type$$,
  $$values ('0e000000-0000-0000-0000-00000000a001'::uuid, 'handover_completed'),
           ('0e000000-0000-0000-0000-00000000a003'::uuid, 'handover_request')$$,
  'the sender is notified of the completion');
select is((select next_receipt_seq from public.organizations where id = '0a000000-0000-0000-0000-000000000000'), 2::bigint,
  'the organization''s receipt counter advanced');
select is((select count(*)::int from public.audit_logs where action = 'rpc:respond_to_handover' and entity_id = pg_temp.hid('01')),
  1, 'the response is audited');

-- ══ Replays of the response ══
set local role authenticated;
select is(public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed', '{"condition":"fair"}')),
  (select v from vars where k = 'r01'), 'replaying the response returns the completed handover unchanged');
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'rejected', '{"notes":"no"}'))$$,
  'P0001', 'VALIDATION_FAILED', 'a replay with a different decision is rejected');
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '02', 'confirmed'))$$,
  'P0001', 'HANDOVER_NOT_PENDING', 'a second, different response to a completed handover is refused');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a001","role":"authenticated"}';
select throws_ok($$select public.respond_to_handover(pg_temp.resp('01', '01', 'confirmed'))$$,
  'P0001', 'VALIDATION_FAILED', 'a replay of the receiver''s client_id by another user is rejected');
reset role;
select is((select next_receipt_seq from public.organizations where id = '0a000000-0000-0000-0000-000000000000'), 2::bigint,
  'replays do not consume receipt numbers');
select is((select count(*)::int from public.asset_assignments), 1, 'replays do not open assignments');

-- ══ Issue is impossible while assigned ══
set local role authenticated;
select throws_ok($$select public.submit_handover(pg_temp.ho('02', 'issue', '1', '1', '4'))$$,
  'P0001', 'ASSET_NOT_AVAILABLE', 'an assigned asset cannot be issued again');

-- ══ Step 3: Bob transfers the laptop to Carol ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a004","role":"authenticated"}';
select throws_ok($$select public.submit_handover(pg_temp.ho('02', 'transfer', '1', '4', '3'))$$,
  'P0001', 'SENDER_NOT_HOLDER', 'someone who does not hold the asset cannot transfer it');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a003","role":"authenticated"}';
select throws_ok($$select public.submit_handover(pg_temp.ho('02', 'transfer', '1', '3', '4'))$$,
  'P0001', 'NOT_AUTHORIZED', 'members cannot transfer to each other unless the organization allows it');
reset role;
update public.organizations set allow_peer_transfers = true where id = '0a000000-0000-0000-0000-000000000000';
set local role authenticated;
insert into vars select 'h02', public.submit_handover(pg_temp.ho('02', 'transfer', '1', '3', '4', jsonb_build_object(
  'accessories', '[{"name":"Charger","present_at_send":true}]'::jsonb,
  'photo_paths', jsonb_build_array(pg_temp.path('02', 'before.jpg')))));
select is((select v->>'status' from vars where k = 'h02'), 'pending', 'the holder can transfer when peer transfers are allowed');
insert into vars select 'h02_acc', to_jsonb(a->>'id') from vars, jsonb_array_elements(v->'accessories') a where k = 'h02';

reset role;
select results_eq(
  $$select a.status::text, s.member_id from public.assets a
    join public.asset_assignments s on s.asset_id = a.id and s.ended_at is null
    where a.id = 'aa000000-0000-0000-0000-000000000001'$$,
  $$values ('assigned', '0e000000-0000-0000-0000-00000000a003'::uuid)$$,
  'while the transfer is pending, Bob still holds the laptop');

-- Carol accepts with discrepancies: the charger is missing and there is a dent (with a photo).
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a004","role":"authenticated"}';
insert into vars select 'r02', public.respond_to_handover(pg_temp.resp('02', '02', 'accepted_with_discrepancies', jsonb_build_object(
  'condition', 'damaged',
  'accessories', jsonb_build_array(jsonb_build_object('id', (select v from vars where k = 'h02_acc'), 'present_at_receipt', false)),
  'discrepancies', jsonb_build_array(
     jsonb_build_object('type', 'missing_accessory', 'description', 'No charger', 'accessory_id', (select v from vars where k = 'h02_acc')),
     jsonb_build_object('type', 'damage', 'description', 'Dent on the corner', 'photo_path', pg_temp.path('02', 'dent.jpg'))))));

select results_eq(
  $$select v->>'status', v->>'receipt_number' from vars where k = 'r02'$$,
  $$select 'completed', 'ACME-' || to_char(now() at time zone 'Europe/London', 'YYYY') || '-000002'$$,
  'accepting with discrepancies completes the handover with the next receipt number');
select results_eq(
  $$select d->>'type', d->>'description', d->>'accessory_id' is not null, d->>'photo_id' is not null, d->>'reported_by', d->>'resolved_at'
    from vars, jsonb_array_elements(v->'discrepancies') d where k = 'r02' order by 1$$,
  $$values ('damage', 'Dent on the corner', false, true, '0e000000-0000-0000-0000-00000000a004', null::text),
           ('missing_accessory', 'No charger', true, false, '0e000000-0000-0000-0000-00000000a004', null::text)$$,
  'discrepancies are recorded with their accessory and photo');
select is((select p->>'storage_path' from vars, jsonb_array_elements(v->'photos') p where k = 'r02' and p->>'party' = 'receiver'),
  pg_temp.path('02', 'dent.jpg'), 'a discrepancy photo is recorded as a receiver photo');

reset role;
select results_eq(
  $$select member_id, start_handover_id, end_handover_id, ended_at is not null from public.asset_assignments
    where asset_id = 'aa000000-0000-0000-0000-000000000001' order by ended_at nulls last$$,
  $$values ('0e000000-0000-0000-0000-00000000a003'::uuid, pg_temp.hid('01'), pg_temp.hid('02'), true),
           ('0e000000-0000-0000-0000-00000000a004'::uuid, pg_temp.hid('02'), null::uuid, false)$$,
  'Bob''s assignment ended with the transfer and Carol''s began');
select is((select count(*)::int from public.asset_assignments where asset_id = 'aa000000-0000-0000-0000-000000000001' and ended_at is null),
  1, 'the asset has exactly one active assignment');
select results_eq($$select status::text, condition::text from public.assets where id = 'aa000000-0000-0000-0000-000000000001'$$,
  $$values ('assigned', 'damaged')$$, 'the asset stays assigned and records the damage');
select throws_ok($$insert into public.asset_assignments (organization_id, asset_id, member_id, start_handover_id, started_at)
  values ('0a000000-0000-0000-0000-000000000000', 'aa000000-0000-0000-0000-000000000001',
          '0e000000-0000-0000-0000-00000000a003', pg_temp.hid('01'), now())$$,
  '23505', null, 'the database itself refuses a second active assignment (one-active index)');

-- ══ resolve_discrepancy ══
insert into vars select 'disc', to_jsonb(d->>'id') from vars, jsonb_array_elements(v->'discrepancies') d
  where k = 'r02' and d->>'type' = 'damage';
set local role authenticated;
select throws_ok($$select public.resolve_discrepancy((select (v#>>'{}')::uuid from vars where k = 'disc'), 'Fixed')$$,
  'P0001', 'NOT_AUTHORIZED', 'a member cannot resolve a discrepancy');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000b001","role":"authenticated"}';
select throws_ok($$select public.resolve_discrepancy((select (v#>>'{}')::uuid from vars where k = 'disc'), 'Fixed')$$,
  'P0001', 'NOT_AUTHORIZED', 'a manager of another organization cannot resolve a discrepancy');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a002","role":"authenticated"}';
select throws_ok($$select public.resolve_discrepancy((select (v#>>'{}')::uuid from vars where k = 'disc'), '  ')$$,
  'P0001', 'VALIDATION_FAILED', 'a resolution needs a note');
select results_eq(
  $$select r->>'resolved_by', r->>'resolution_note', (r->>'resolved_at')::timestamptz
    from (select public.resolve_discrepancy((select (v#>>'{}')::uuid from vars where k = 'disc'), ' Repaired by IT ') r) x$$,
  $$values ('0e000000-0000-0000-0000-00000000a002', 'Repaired by IT', now())$$,
  'a manager resolves the discrepancy');
select throws_ok($$select public.resolve_discrepancy((select (v#>>'{}')::uuid from vars where k = 'disc'), 'Again')$$,
  'P0001', 'VALIDATION_FAILED', 'a discrepancy can be resolved only once');

-- ══ Step 4: Carol returns the laptop ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a004","role":"authenticated"}';
select throws_ok($$select public.submit_handover(pg_temp.ho('03', 'return', '1', '4', '3'))$$,
  'P0001', 'VALIDATION_FAILED', 'a return must go to a manager or above');
insert into vars select 'h03', public.submit_handover(pg_temp.ho('03', 'return', '1', '4', '2'));
select is((select count(*)::int from public.notifications where data->>'handover_id' = pg_temp.hid('03')::text), 0,
  'the sender cannot read the receiver''s notification');
reset role;
select results_eq($$select recipient_member_id, type from public.notifications where data->>'handover_id' = pg_temp.hid('03')::text$$,
  $$values ('0e000000-0000-0000-0000-00000000a002'::uuid, 'return_request')$$, 'the manager receives a return request');

-- Mia rejects the first return.
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a002","role":"authenticated"}';
insert into vars select 'r03', public.respond_to_handover(pg_temp.resp('03', '03', 'rejected', '{"notes":"Wrong laptop"}'));
select results_eq($$select v->>'status', v->>'receipt_number', v->>'completed_at' from vars where k = 'r03'$$,
  $$values ('rejected', null::text, null::text)$$, 'a rejected handover gets no receipt number');
reset role;
select results_eq(
  $$select a.status::text, s.member_id from public.assets a
    join public.asset_assignments s on s.asset_id = a.id and s.ended_at is null
    where a.id = 'aa000000-0000-0000-0000-000000000001'$$,
  $$values ('assigned', '0e000000-0000-0000-0000-00000000a004'::uuid)$$,
  'after a rejection the asset stays with the sender');
select ok(exists (select 1 from public.asset_history where handover_id = pg_temp.hid('03') and event = 'handover_rejected'),
  'the rejection is in the history');
select ok(exists (select 1 from public.notifications where data->>'handover_id' = pg_temp.hid('03')::text
                  and type = 'handover_rejected' and recipient_member_id = '0e000000-0000-0000-0000-00000000a004'),
  'the sender is notified of the rejection');
select is((select next_receipt_seq from public.organizations where id = '0a000000-0000-0000-0000-000000000000'), 3::bigint,
  'a rejection does not consume a receipt number');

-- Second return attempt; Mia confirms.
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a004","role":"authenticated"}';
insert into vars select 'h04', public.submit_handover(pg_temp.ho('04', 'return', '1', '4', '2'));
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a002","role":"authenticated"}';
insert into vars select 'r04', public.respond_to_handover(pg_temp.resp('04', '04', 'confirmed', '{"condition":"poor"}'));
select results_eq($$select v->>'status', v->>'receipt_number' from vars where k = 'r04'$$,
  $$select 'completed', 'ACME-' || to_char(now() at time zone 'Europe/London', 'YYYY') || '-000003'$$,
  'the return is completed with the next receipt number');
reset role;
select results_eq($$select status::text, condition::text from public.assets where id = 'aa000000-0000-0000-0000-000000000001'$$,
  $$values ('available', 'poor')$$, 'a returned asset is available again');
select is((select count(*)::int from public.asset_assignments where asset_id = 'aa000000-0000-0000-0000-000000000001' and ended_at is null),
  0, 'a returned asset has no holder');
select results_eq(
  $$select member_id, end_handover_id from public.asset_assignments where asset_id = 'aa000000-0000-0000-0000-000000000001'
    order by started_at, member_id$$,
  $$values ('0e000000-0000-0000-0000-00000000a003'::uuid, pg_temp.hid('02')),
           ('0e000000-0000-0000-0000-00000000a004'::uuid, pg_temp.hid('04'))$$,
  'the custody chain is Bob (until the transfer) then Carol (until the return)');
select ok(exists (select 1 from public.asset_history where handover_id = pg_temp.hid('04') and event = 'returned'),
  'the return is recorded as returned in the history');
select is((select count(*)::int from public.handovers where asset_id = 'aa000000-0000-0000-0000-000000000001'
           and receipt_number is not null), 3, 'three completed handovers, three receipts');

-- ══ Receipt numbers are per organization ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000b001","role":"authenticated"}';
insert into vars select 'hb1', public.submit_handover(jsonb_build_object(
  'client_id', 'cb000000-0000-0000-0000-000000000001', 'organization_id', '0b000000-0000-0000-0000-000000000000',
  'type', 'issue', 'asset_id', 'bb000000-0000-0000-0000-000000000001',
  'sender_member_id', '0e000000-0000-0000-0000-00000000b001', 'receiver_member_id', '0e000000-0000-0000-0000-00000000b002',
  'sender_ack', jsonb_build_object('client_id', 'db000000-0000-0000-0000-000000000001', 'condition', 'good')));
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000b002","role":"authenticated"}';
select is(public.respond_to_handover(jsonb_build_object('handover_id', (select v->>'id' from vars where k = 'hb1'),
            'client_id', 'eb000000-0000-0000-0000-000000000001', 'decision', 'confirmed', 'condition', 'good')) ->> 'receipt_number',
  'HO-' || to_char(now() at time zone 'UTC', 'YYYY') || '-000001', 'another organization has its own receipt sequence');

reset role;
update public.organizations set next_receipt_seq = 1234567 where id = '0b000000-0000-0000-0000-000000000000';
set local role authenticated;
insert into vars select 'hb2', public.submit_handover(jsonb_build_object(
  'client_id', 'cb000000-0000-0000-0000-000000000002', 'organization_id', '0b000000-0000-0000-0000-000000000000',
  'type', 'return', 'asset_id', 'bb000000-0000-0000-0000-000000000001',
  'sender_member_id', '0e000000-0000-0000-0000-00000000b002', 'receiver_member_id', '0e000000-0000-0000-0000-00000000b001',
  'sender_ack', jsonb_build_object('client_id', 'db000000-0000-0000-0000-000000000002', 'condition', 'good')));
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000b001","role":"authenticated"}';
select is(public.respond_to_handover(jsonb_build_object('handover_id', (select v->>'id' from vars where k = 'hb2'),
            'client_id', 'eb000000-0000-0000-0000-000000000002', 'decision', 'confirmed', 'condition', 'good')) ->> 'receipt_number',
  'HO-' || to_char(now() at time zone 'UTC', 'YYYY') || '-1234567', 'sequences beyond six digits are not truncated');

-- ══ cancel_handover ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a001","role":"authenticated"}';
insert into vars select 'h05', public.submit_handover(pg_temp.ho('05', 'issue', '2', '1', '4'));
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a004","role":"authenticated"}';
select throws_ok($$select public.cancel_handover(pg_temp.hid('05'), 'no')$$,
  'P0001', 'NOT_AUTHORIZED', 'the receiver cannot cancel (they reject instead)');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a003","role":"authenticated"}';
select throws_ok($$select public.cancel_handover(pg_temp.hid('05'), 'no')$$,
  'P0001', 'NOT_AUTHORIZED', 'an unrelated member cannot cancel');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000b001","role":"authenticated"}';
select throws_ok($$select public.cancel_handover(pg_temp.hid('05'), 'no')$$,
  'P0001', 'NOT_AUTHORIZED', 'an owner of another organization cannot cancel');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a002","role":"authenticated"}';
select throws_ok(format($$select public.cancel_handover(pg_temp.hid('05'), %L)$$, repeat('x', 501)),
  'P0001', 'VALIDATION_FAILED', 'a cancel reason over 500 characters is rejected');
insert into vars select 'c05', public.cancel_handover(pg_temp.hid('05'), '  Wrong person  ');
select results_eq($$select v->>'status', v->>'cancel_reason', (v->>'cancelled_at')::timestamptz from vars where k = 'c05'$$,
  $$values ('cancelled', 'Wrong person', now())$$, 'a manager can cancel a pending handover they did not start');
select throws_ok($$select public.cancel_handover(pg_temp.hid('05'), null)$$,
  'P0001', 'HANDOVER_NOT_PENDING', 'a cancelled handover cannot be cancelled again');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a004","role":"authenticated"}';
select throws_ok($$select public.respond_to_handover(pg_temp.resp('05', '05', 'confirmed'))$$,
  'P0001', 'HANDOVER_NOT_PENDING', 'a cancelled handover cannot be accepted');
reset role;
select set_eq($$select recipient_member_id from public.notifications where data->>'handover_id' = pg_temp.hid('05')::text
                and type = 'handover_cancelled'$$,
  $$values ('0e000000-0000-0000-0000-00000000a004'::uuid), ('0e000000-0000-0000-0000-00000000a001'::uuid)$$,
  'the receiver (and the sender, when someone else cancels) are notified');
select ok(exists (select 1 from public.asset_history where handover_id = pg_temp.hid('05') and event = 'handover_cancelled'
                  and actor_member_id = '0e000000-0000-0000-0000-00000000a002'),
  'the cancellation is in the history');
select is((select status::text from public.assets where id = 'aa000000-0000-0000-0000-000000000002'), 'available',
  'cancelling leaves the asset as it was');

set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a001","role":"authenticated"}';
insert into vars select 'h06', public.submit_handover(pg_temp.ho('06', 'issue', '2', '1', '4'));
select is(public.cancel_handover(pg_temp.hid('06')) ->> 'status', 'cancelled', 'the initiator can cancel their own handover');

-- ══ Re-checks on acceptance: the asset went to maintenance while the handover was pending ══
insert into vars select 'h07', public.submit_handover(pg_temp.ho('07', 'issue', '2', '1', '4'));
reset role;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a001","role":"authenticated"}';
update public.assets set status = 'maintenance' where id = 'aa000000-0000-0000-0000-000000000002';
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a004","role":"authenticated"}';
select throws_ok($$select public.respond_to_handover(pg_temp.resp('07', '07', 'confirmed'))$$,
  'P0001', 'ASSET_NOT_AVAILABLE', 'acceptance re-checks the asset''s availability');
select is(public.respond_to_handover(pg_temp.resp('07', '07', 'rejected', '{"notes":"It is broken"}')) ->> 'status', 'rejected',
  'the receiver can still reject it');

-- ══ Expiry ══
-- Overdue handovers are inserted directly: inside one test transaction now() does not move.
reset role;
insert into public.handovers (id, organization_id, client_id, type, asset_id, sender_member_id, receiver_member_id,
  initiated_by, created_at, expires_at) values
  ('f0000000-0000-0000-0000-000000000001', '0a000000-0000-0000-0000-000000000000', 'c0000000-0000-0000-0000-000000000081',
   'issue', 'aa000000-0000-0000-0000-000000000003', '0e000000-0000-0000-0000-00000000a001',
   '0e000000-0000-0000-0000-00000000a003', '0e000000-0000-0000-0000-00000000a001', now() - interval '4 days', now() - interval '1 hour'),
  ('f0000000-0000-0000-0000-000000000002', '0a000000-0000-0000-0000-000000000000', 'c0000000-0000-0000-0000-000000000082',
   'issue', 'aa000000-0000-0000-0000-000000000001', '0e000000-0000-0000-0000-00000000a001',
   '0e000000-0000-0000-0000-00000000a003', '0e000000-0000-0000-0000-00000000a001', now() - interval '4 days', now() - interval '1 hour');

set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a003","role":"authenticated"}';
select throws_ok($$select public.respond_to_handover(pg_temp.resp('81', '81', 'confirmed'))$$,
  'P0001', 'HANDOVER_EXPIRED', 'an overdue handover cannot be accepted');

-- Submitting for an asset whose pending handover is overdue expires it first.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a001","role":"authenticated"}';
select is(public.submit_handover(pg_temp.ho('08', 'issue', '1', '1', '3')) ->> 'status', 'pending',
  'an overdue pending handover does not block a new one');
reset role;
select is((select status::text from public.handovers where id = 'f0000000-0000-0000-0000-000000000002'), 'expired',
  'the overdue handover was expired on the way');

select is(private.expire_pending_handovers(), 1, 'the expiry job expires the remaining overdue handover');
select is((select status::text from public.handovers where id = 'f0000000-0000-0000-0000-000000000001'), 'expired',
  'its status is expired');
select is(private.expire_pending_handovers(), 0, 'running the job again changes nothing');
select is((select count(*)::int from public.handovers where status = 'pending' and expires_at <= now()), 0,
  'no overdue handover is left pending');
select ok(exists (select 1 from public.asset_history where handover_id = 'f0000000-0000-0000-0000-000000000001'
                  and event = 'handover_expired' and actor_member_id is null),
  'the expiry is in the history');
select ok(exists (select 1 from public.notifications where data->>'handover_id' = 'f0000000-0000-0000-0000-000000000001'
                  and type = 'handover_expired' and recipient_member_id = '0e000000-0000-0000-0000-00000000a001'),
  'the sender is told the handover expired');
select is((select status::text from public.assets where id = 'aa000000-0000-0000-0000-000000000003'), 'available',
  'expiry leaves the asset as it was');
select ok(not has_function_privilege('authenticated', 'private.expire_pending_handovers()', 'EXECUTE'),
  'app users cannot run the expiry job');

select * from finish();
rollback;
