-- M3: submit_handover — validation, authorization, asset and receiver rules, idempotency.
begin;
create extension if not exists pgtap with schema extensions;
select plan(60);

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

-- ══ Authentication and payload shape ══
set local role authenticated;
set local request.jwt.claims = '{"role":"authenticated"}';
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3'))$$,
  'P0001', 'NOT_AUTHORIZED', 'a caller without a user id cannot submit');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a001","role":"authenticated"}';
select throws_ok($$select public.submit_handover('[]'::jsonb)$$, 'P0001', 'VALIDATION_FAILED', 'payload must be an object');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3') - 'client_id')$$,
  'P0001', 'VALIDATION_FAILED', 'client_id is required');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3', '{"asset_id":"not-a-uuid"}'))$$,
  'P0001', 'VALIDATION_FAILED', 'asset_id must be a UUID');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'lend', '1', '1', '3'))$$,
  'P0001', 'VALIDATION_FAILED', 'unknown type is rejected');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3') - 'sender_ack')$$,
  'P0001', 'VALIDATION_FAILED', 'sender_ack is required');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3',
    '{"sender_ack":{"client_id":"d0000000-0000-0000-0000-000000000001","condition":"shiny"}}'))$$,
  'P0001', 'VALIDATION_FAILED', 'unknown sender condition is rejected');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3',
    '{"accessories":[{"name":"Charger"}]}'))$$,
  'P0001', 'VALIDATION_FAILED', 'an accessory needs present_at_send');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3',
    '{"accessories":[{"name":"Charger","present_at_send":true,"quantity":0}]}'))$$,
  'P0001', 'VALIDATION_FAILED', 'an accessory quantity must be positive');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3',
    '{"accessories":[{"name":"  ","present_at_send":true}]}'))$$,
  'P0001', 'VALIDATION_FAILED', 'an accessory needs a name');
select throws_ok(format($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3', '{"photo_paths":[%s]}'))$$,
    to_jsonb('0a000000-0000-0000-0000-000000000000/c0000000-0000-0000-0000-000000000099/p1.jpg'::text)),
  'P0001', 'VALIDATION_FAILED', 'a photo path in another handover''s folder is rejected');
select throws_ok(format($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3', '{"photo_paths":[%s]}'))$$,
    to_jsonb('0b000000-0000-0000-0000-000000000000/c0000000-0000-0000-0000-000000000001/p1.jpg'::text)),
  'P0001', 'VALIDATION_FAILED', 'a photo path in another organization''s folder is rejected');
select throws_ok(format($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3', '{"photo_paths":[%s]}'))$$,
    to_jsonb(pg_temp.path('01', '../x/p1.jpg'))),
  'P0001', 'VALIDATION_FAILED', 'a photo path with sub-folders is rejected');
select throws_ok(format($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3', '{"photo_paths":[%s, %s]}'))$$,
    to_jsonb(pg_temp.path('01', 'p1.jpg')), to_jsonb(pg_temp.path('01', 'p1.jpg'))),
  'P0001', 'VALIDATION_FAILED', 'duplicate photo paths are rejected');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3',
    '{"sender_ack":{"client_id":"d0000000-0000-0000-0000-000000000001","condition":"good","signature_path":"sig.png"}}'))$$,
  'P0001', 'VALIDATION_FAILED', 'a signature outside the handover folder is rejected');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3',
    '{"location_id":"0c000000-0000-0000-0000-00000000b001"}'))$$,
  'P0001', 'VALIDATION_FAILED', 'a location of another organization is rejected');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3',
    '{"location_id":"0c000000-0000-0000-0000-00000000a002"}'))$$,
  'P0001', 'VALIDATION_FAILED', 'an archived location is rejected');
select throws_ok(format($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3', '{"notes":%s}'))$$,
    to_jsonb(repeat('x', 2001))),
  'P0001', 'VALIDATION_FAILED', 'notes over 2000 characters are rejected');

-- ══ Who may submit ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000b001","role":"authenticated"}';
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3'))$$,
  'P0001', 'NOT_AUTHORIZED', 'a member of another organization cannot submit');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a005","role":"authenticated"}';
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'transfer', '1', '5', '3'))$$,
  'P0001', 'NOT_AUTHORIZED', 'a suspended member cannot submit');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a003","role":"authenticated"}';
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3'))$$,
  'P0001', 'NOT_AUTHORIZED', 'the caller cannot submit on behalf of another sender');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '3', '4'))$$,
  'P0001', 'NOT_AUTHORIZED', 'a member cannot issue from stock');

-- ══ Asset rules ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a001","role":"authenticated"}';
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '9', '1', '3'))$$,
  'P0001', 'ASSET_NOT_FOUND', 'an unknown asset is not found');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3',
    '{"asset_id":"bb000000-0000-0000-0000-000000000001"}'))$$,
  'P0001', 'ASSET_NOT_FOUND', 'an asset of another organization is not found');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '4', '1', '3'))$$,
  'P0001', 'ASSET_NOT_AVAILABLE', 'an asset in maintenance cannot be handed over');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '5', '1', '3'))$$,
  'P0001', 'ASSET_NOT_AVAILABLE', 'an archived asset cannot be handed over');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '6', '1', '3'))$$,
  'P0001', 'ASSET_NOT_AVAILABLE', 'a retired asset cannot be handed over');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'transfer', '1', '1', '3'))$$,
  'P0001', 'SENDER_NOT_HOLDER', 'an unassigned asset cannot be transferred');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'return', '1', '1', '2'))$$,
  'P0001', 'SENDER_NOT_HOLDER', 'an unassigned asset cannot be returned');

-- ══ Receiver rules ══
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '1'))$$,
  'P0001', 'RECEIVER_NOT_ACTIVE_MEMBER', 'the receiver cannot be the sender');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '5'))$$,
  'P0001', 'RECEIVER_NOT_ACTIVE_MEMBER', 'a suspended member cannot receive');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3',
    '{"receiver_member_id":"0e000000-0000-0000-0000-00000000b002"}'))$$,
  'P0001', 'RECEIVER_NOT_ACTIVE_MEMBER', 'a member of another organization cannot receive');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '9'))$$,
  'P0001', 'RECEIVER_NOT_ACTIVE_MEMBER', 'an unknown receiver is rejected');

-- ══ Signature policy ══
reset role;
update public.organizations set require_signature = true where id = '0a000000-0000-0000-0000-000000000000';
set local role authenticated;
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3'))$$,
  'P0001', 'SIGNATURE_REQUIRED', 'a signature is required when the organization says so');
reset role;
update public.organizations set require_signature = false where id = '0a000000-0000-0000-0000-000000000000';
select is((select count(*)::int from public.handovers), 0, 'no failed submission left a handover behind');

-- ══ A successful issue: Olivia → Bob, laptop ══
set local role authenticated;
insert into vars select 'h01', public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3', jsonb_build_object(
  'location_id', '0c000000-0000-0000-0000-00000000a001',
  'notes', '  Charger cable slightly frayed  ',
  'sender_ack', jsonb_build_object('client_id', 'd0000000-0000-0000-0000-000000000001', 'condition', 'fair',
     'notes', 'Scratch on lid', 'signature_path', pg_temp.path('01', 'sender.png'),
     'device_info', '{"model":"Pixel 8","os":"Android 15","app_version":"1.0.0"}'::jsonb),
  'accessories', '[{"name":" Charger ","quantity":1,"present_at_send":true},{"name":"Sleeve","present_at_send":false}]'::jsonb,
  'photo_paths', jsonb_build_array(pg_temp.path('01', 'p1.jpg'), pg_temp.path('01', 'p2.JPEG'))
)));

select results_eq(
  $$select v->>'status', v->>'type', v->>'notes', v->>'receipt_number', v->>'sender_member_id', v->>'receiver_member_id',
           v->>'initiated_by', v->>'location_id' from vars where k = 'h01'$$,
  $$values ('pending', 'issue', 'Charger cable slightly frayed', null::text, '0e000000-0000-0000-0000-00000000a001',
            '0e000000-0000-0000-0000-00000000a003', '0e000000-0000-0000-0000-00000000a001', '0c000000-0000-0000-0000-00000000a001')$$,
  'submit returns the pending handover with trimmed notes, the parties and no receipt number');
select is((select (v->>'expires_at')::timestamptz from vars where k = 'h01'), now() + interval '72 hours',
  'the handover expires after the organization''s pending_expiry_hours');
select results_eq(
  $$select a->>'name', (a->>'quantity')::int, (a->>'present_at_send')::boolean, a->>'present_at_receipt', (a->>'position')::int
    from vars, jsonb_array_elements(v->'accessories') a where k = 'h01'$$,
  $$values ('Charger', 1, true, null::text, 0), ('Sleeve', 1, false, null::text, 1)$$,
  'accessories are recorded in order with defaults and trimmed names');
select results_eq(
  $$select a->>'party', a->>'decision', a->>'condition', a->>'notes', a->>'user_id', a->>'member_id', a->>'client_id',
           a->'device_info'->>'model', (a->>'acknowledged_at')::timestamptz = now()
    from vars, jsonb_array_elements(v->'acknowledgements') a where k = 'h01'$$,
  $$values ('sender', 'confirmed', 'fair', 'Scratch on lid', '00000000-0000-0000-0000-00000000a001',
            '0e000000-0000-0000-0000-00000000a001', 'd0000000-0000-0000-0000-000000000001', 'Pixel 8', true)$$,
  'the sender acknowledgement records identity, inspection, device and the server clock');
select is((select count(*)::int from vars, jsonb_array_elements(v->'photos') p
           where k = 'h01' and p->>'party' = 'sender' and p->>'uploaded_by' = '0e000000-0000-0000-0000-00000000a001'),
  2, 'sender photos are recorded');
select is((select jsonb_array_length(v->'discrepancies') from vars where k = 'h01'), 0, 'a new handover has no discrepancies');

reset role;
select results_eq(
  $$select status::text, condition::text, location_id from public.assets where id = 'aa000000-0000-0000-0000-000000000001'$$,
  $$values ('available', 'good', null::uuid)$$,
  'a pending handover does not change the asset''s status, condition or location');
select is((select count(*)::int from public.asset_assignments), 0, 'a pending handover does not assign the asset');
select results_eq(
  $$select event, actor_member_id, handover_id, details->>'type', details->>'receiver_member_id'
    from public.asset_history where asset_id = 'aa000000-0000-0000-0000-000000000001' and handover_id is not null$$,
  $$select 'handover_requested', '0e000000-0000-0000-0000-00000000a001'::uuid, pg_temp.hid('01'), 'issue',
           '0e000000-0000-0000-0000-00000000a003'$$,
  'the request is recorded in the asset history');
select results_eq(
  $$select recipient_member_id, type, data->>'handover_id', read_at from public.notifications$$,
  $$select '0e000000-0000-0000-0000-00000000a003'::uuid, 'handover_request', pg_temp.hid('01')::text, null::timestamptz$$,
  'the receiver is notified');
select is((select count(*)::int from public.audit_logs where action = 'rpc:submit_handover' and entity_id = pg_temp.hid('01')
           and actor_user_id = '00000000-0000-0000-0000-00000000a001'),
  1, 'the submission is audited');
select is((select count(*)::int from public.audit_logs where entity_type = 'handovers' and action = 'insert'),
  1, 'the handover row insert is audited');

-- ══ Idempotency ══
set local role authenticated;
select is(public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3', jsonb_build_object(
    'sender_ack', jsonb_build_object('client_id', 'd0000000-0000-0000-0000-000000000001', 'condition', 'fair')))),
  (select v from vars where k = 'h01'),
  'replaying the same client_id returns the original handover unchanged');
reset role;
select is((select count(*)::int from public.handovers), 1, 'the replay created no duplicate handover');
select is((select count(*)::int from public.notifications), 1, 'the replay created no duplicate notification');
select is((select count(*)::int from public.handover_acknowledgements), 1, 'the replay created no duplicate acknowledgement');
set local role authenticated;
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '4'))$$,
  'P0001', 'VALIDATION_FAILED', 'a replay with a different receiver is rejected');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '2', '1', '3'))$$,
  'P0001', 'VALIDATION_FAILED', 'a replay with a different asset is rejected');
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3',
    '{"sender_ack":{"client_id":"d0000000-0000-0000-0000-0000000000ff","condition":"good"}}'))$$,
  'P0001', 'VALIDATION_FAILED', 'a replay with a different acknowledgement client_id is rejected');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-00000000a002","role":"authenticated"}';
select throws_ok($$select public.submit_handover(pg_temp.ho('01', 'issue', '1', '1', '3'))$$,
  'P0001', 'VALIDATION_FAILED', 'a replay by a different user is rejected');
select throws_ok($$select public.submit_handover(pg_temp.ho('02', 'issue', '2', '2', '3',
    '{"sender_ack":{"client_id":"d0000000-0000-0000-0000-000000000001","condition":"good"}}'))$$,
  'P0001', 'VALIDATION_FAILED', 'an acknowledgement client_id cannot be reused by a new handover');

-- ══ One pending handover per asset ══
select throws_ok($$select public.submit_handover(pg_temp.ho('02', 'issue', '1', '2', '4'))$$,
  'P0001', 'ASSET_HAS_PENDING_HANDOVER', 'a second handover of an asset with a pending one is refused');
reset role;
select throws_ok($$insert into public.handovers (organization_id, client_id, type, asset_id, sender_member_id,
    receiver_member_id, initiated_by, expires_at)
  values ('0a000000-0000-0000-0000-000000000000', gen_random_uuid(), 'issue', 'aa000000-0000-0000-0000-000000000001',
    '0e000000-0000-0000-0000-00000000a002', '0e000000-0000-0000-0000-00000000a004', '0e000000-0000-0000-0000-00000000a002',
    now() + interval '1 day')$$,
  '23505', null, 'the database itself refuses a second pending handover for an asset (one-pending index)');

-- ══ Issue by a manager, different asset; minimal payload ══
set local role authenticated;
insert into vars select 'h02', public.submit_handover(pg_temp.ho('02', 'issue', '2', '2', '4'));
select results_eq($$select v->>'status', v->>'location_id', jsonb_array_length(v->'accessories'),
                           jsonb_array_length(v->'photos') from vars where k = 'h02'$$,
  $$values ('pending', null::text, 0, 0)$$, 'a manager can issue with a minimal payload');

-- Direct writes are not possible for clients.
select throws_ok($$insert into public.handovers (organization_id, client_id, type, asset_id, sender_member_id,
    receiver_member_id, initiated_by, expires_at)
  values ('0a000000-0000-0000-0000-000000000000', gen_random_uuid(), 'issue', 'aa000000-0000-0000-0000-000000000003',
    '0e000000-0000-0000-0000-00000000a002', '0e000000-0000-0000-0000-00000000a004', '0e000000-0000-0000-0000-00000000a002',
    now() + interval '1 day')$$,
  '42501', null, 'clients cannot insert handovers directly');

-- Peer-transfer and return rules need custody; they are covered in 06_handovers_respond.

select * from finish();
rollback;
