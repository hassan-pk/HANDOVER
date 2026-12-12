-- Account deletion: preflight, blockers, every effect, idempotency, kept records, audit redaction.
begin;
create extension if not exists pgtap with schema extensions;
select plan(78);

-- ══ Fixtures (as table owner) ══
-- Acme (pro): Olivia owner, Dana manager (the person deleting her account), Max member, Mia manager.
-- Dana Solo: Dana owner and only member, with one pending invitation.
-- Beta: Zed owner, Zoe member (another tenant, must be untouched).
-- Ostrich: Oscar owner, Omar member (Oscar cannot delete: OWNER_MUST_TRANSFER).
create temp table vars (k text primary key, v uuid);
grant all on vars to authenticated, service_role;

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-000000001101', 'dana@example.com',   '{"full_name":"Dana Deleter"}'),
  ('00000000-0000-0000-0000-000000001102', 'olivia@example.com', '{"full_name":"Olivia Owner"}'),
  ('00000000-0000-0000-0000-000000001103', 'max@example.com',    '{"full_name":"Max Member"}'),
  ('00000000-0000-0000-0000-000000001104', 'mia@example.com',    '{"full_name":"Mia Manager"}'),
  ('00000000-0000-0000-0000-000000001105', 'zed@example.com',    '{"full_name":"Zed Other"}'),
  ('00000000-0000-0000-0000-000000001106', 'zoe@example.com',    '{"full_name":"Zoe Other"}'),
  ('00000000-0000-0000-0000-000000001107', 'oscar@example.com',  '{"full_name":"Oscar Owner"}'),
  ('00000000-0000-0000-0000-000000001108', 'omar@example.com',   '{"full_name":"Omar Member"}');

update public.profiles set phone = '+44 7700 900000', avatar_path = '00000000-0000-0000-0000-000000001101/me.jpg'
where id = '00000000-0000-0000-0000-000000001101';

insert into public.organizations (id, name, created_by) values
  ('11a00000-0000-0000-0000-000000000000', 'Acme',      '00000000-0000-0000-0000-000000001102'),
  ('11500000-0000-0000-0000-000000000000', 'Dana Solo', '00000000-0000-0000-0000-000000001101'),
  ('11b00000-0000-0000-0000-000000000000', 'Beta',      '00000000-0000-0000-0000-000000001105'),
  ('11c00000-0000-0000-0000-000000000000', 'Ostrich',   '00000000-0000-0000-0000-000000001107');
insert into public.subscriptions (organization_id, tier) values
  ('11a00000-0000-0000-0000-000000000000', 'pro'),
  ('11500000-0000-0000-0000-000000000000', 'free'),
  ('11b00000-0000-0000-0000-000000000000', 'free'),
  ('11c00000-0000-0000-0000-000000000000', 'free');

insert into public.organization_members (id, organization_id, user_id, role, status, job_title) values
  ('11000000-0000-0000-0000-000000000001', '11a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000001101', 'manager', 'active', 'Site lead'),
  ('11000000-0000-0000-0000-000000000002', '11a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000001102', 'owner',   'active', null),
  ('11000000-0000-0000-0000-000000000003', '11a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000001103', 'member',  'active', null),
  ('11000000-0000-0000-0000-000000000004', '11a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000001104', 'manager', 'active', null),
  ('11000000-0000-0000-0000-000000000005', '11500000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000001101', 'owner',   'active', null),
  ('11000000-0000-0000-0000-000000000006', '11b00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000001105', 'owner',   'active', null),
  ('11000000-0000-0000-0000-000000000007', '11b00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000001106', 'member',  'active', null),
  ('11000000-0000-0000-0000-000000000008', '11c00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000001107', 'owner',   'active', null),
  ('11000000-0000-0000-0000-000000000009', '11c00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000001108', 'member',  'active', null);

insert into public.organization_invitations (id, organization_id, email, token_hash, invited_by) values
  ('11e00000-0000-0000-0000-000000000001', '11500000-0000-0000-0000-000000000000', 'friend@example.com',
   'hash-acctdel-1', '11000000-0000-0000-0000-000000000005'),
  ('11e00000-0000-0000-0000-000000000002', '11b00000-0000-0000-0000-000000000000', 'beta-new@example.com',
   'hash-acctdel-2', '11000000-0000-0000-0000-000000000006');

-- Handovers in Acme, through the real RPCs:
--   done_issue  Olivia → Dana, Laptop 1, confirmed (completed)
--   done_return Dana → Olivia, Laptop 1, confirmed (completed): Dana holds nothing afterwards
--   max_issue   Olivia → Max, Laptop 2, confirmed (completed): Max holds an asset
--   by_dana     Dana → Max, Laptop 3 (pending, started by Dana)
--   to_dana     Mia → Dana, Laptop 4 (pending, addressed to Dana)
--   beta_issue  Zed → Zoe in Beta (pending, other tenant)
create function pg_temp.as_user(uid text) returns void language sql as $$
  select set_config('request.jwt.claims', format('{"sub":"%s","role":"authenticated"}', uid), true);
$$;
grant execute on function pg_temp.as_user(text) to authenticated, service_role;

do $$
declare
  a jsonb;
  ho jsonb;
  i int;
begin
  set local role authenticated;
  perform pg_temp.as_user('00000000-0000-0000-0000-000000001102');
  for i in 1..4 loop
    a := public.create_asset(jsonb_build_object(
      'client_id', format('11c00000-0000-0000-0000-00000000000%s', i),
      'organization_id', '11a00000-0000-0000-0000-000000000000',
      'name', 'Laptop ' || i, 'category', 'Laptops'));
    insert into vars values ('asset' || i, (a ->> 'id')::uuid);
  end loop;

  -- done_issue
  ho := public.submit_handover(jsonb_build_object(
    'client_id', '11d00000-0000-0000-0000-000000000001', 'organization_id', '11a00000-0000-0000-0000-000000000000',
    'type', 'issue', 'asset_id', (select v from vars where k = 'asset1'),
    'sender_member_id', '11000000-0000-0000-0000-000000000002', 'receiver_member_id', '11000000-0000-0000-0000-000000000001',
    'sender_ack', jsonb_build_object('client_id', '11d10000-0000-0000-0000-000000000001', 'condition', 'good')));
  insert into vars values ('done_issue', (ho ->> 'id')::uuid);
  perform pg_temp.as_user('00000000-0000-0000-0000-000000001101');
  perform public.respond_to_handover(jsonb_build_object('handover_id', ho ->> 'id',
    'client_id', '11d20000-0000-0000-0000-000000000001', 'decision', 'confirmed', 'condition', 'good'));

  -- done_return
  ho := public.submit_handover(jsonb_build_object(
    'client_id', '11d00000-0000-0000-0000-000000000002', 'organization_id', '11a00000-0000-0000-0000-000000000000',
    'type', 'return', 'asset_id', (select v from vars where k = 'asset1'),
    'sender_member_id', '11000000-0000-0000-0000-000000000001', 'receiver_member_id', '11000000-0000-0000-0000-000000000002',
    'sender_ack', jsonb_build_object('client_id', '11d10000-0000-0000-0000-000000000002', 'condition', 'good',
                                     'notes', 'Returned by Dana')));
  insert into vars values ('done_return', (ho ->> 'id')::uuid);
  perform pg_temp.as_user('00000000-0000-0000-0000-000000001102');
  perform public.respond_to_handover(jsonb_build_object('handover_id', ho ->> 'id',
    'client_id', '11d20000-0000-0000-0000-000000000002', 'decision', 'confirmed', 'condition', 'good'));

  -- max_issue
  ho := public.submit_handover(jsonb_build_object(
    'client_id', '11d00000-0000-0000-0000-000000000003', 'organization_id', '11a00000-0000-0000-0000-000000000000',
    'type', 'issue', 'asset_id', (select v from vars where k = 'asset2'),
    'sender_member_id', '11000000-0000-0000-0000-000000000002', 'receiver_member_id', '11000000-0000-0000-0000-000000000003',
    'sender_ack', jsonb_build_object('client_id', '11d10000-0000-0000-0000-000000000003', 'condition', 'good')));
  insert into vars values ('max_issue', (ho ->> 'id')::uuid);
  perform pg_temp.as_user('00000000-0000-0000-0000-000000001103');
  perform public.respond_to_handover(jsonb_build_object('handover_id', ho ->> 'id',
    'client_id', '11d20000-0000-0000-0000-000000000003', 'decision', 'confirmed', 'condition', 'good'));

  -- by_dana (pending)
  perform pg_temp.as_user('00000000-0000-0000-0000-000000001101');
  ho := public.submit_handover(jsonb_build_object(
    'client_id', '11d00000-0000-0000-0000-000000000004', 'organization_id', '11a00000-0000-0000-0000-000000000000',
    'type', 'issue', 'asset_id', (select v from vars where k = 'asset3'),
    'sender_member_id', '11000000-0000-0000-0000-000000000001', 'receiver_member_id', '11000000-0000-0000-0000-000000000003',
    'sender_ack', jsonb_build_object('client_id', '11d10000-0000-0000-0000-000000000004', 'condition', 'good')));
  insert into vars values ('by_dana', (ho ->> 'id')::uuid);

  -- to_dana (pending)
  perform pg_temp.as_user('00000000-0000-0000-0000-000000001104');
  ho := public.submit_handover(jsonb_build_object(
    'client_id', '11d00000-0000-0000-0000-000000000005', 'organization_id', '11a00000-0000-0000-0000-000000000000',
    'type', 'issue', 'asset_id', (select v from vars where k = 'asset4'),
    'sender_member_id', '11000000-0000-0000-0000-000000000004', 'receiver_member_id', '11000000-0000-0000-0000-000000000001',
    'sender_ack', jsonb_build_object('client_id', '11d10000-0000-0000-0000-000000000005', 'condition', 'good')));
  insert into vars values ('to_dana', (ho ->> 'id')::uuid);

  -- beta_issue (pending, other tenant)
  perform pg_temp.as_user('00000000-0000-0000-0000-000000001105');
  a := public.create_asset(jsonb_build_object('client_id', '11c00000-0000-0000-0000-000000000009',
    'organization_id', '11b00000-0000-0000-0000-000000000000', 'name', 'Van', 'category', 'Vehicles'));
  ho := public.submit_handover(jsonb_build_object(
    'client_id', '11d00000-0000-0000-0000-000000000009', 'organization_id', '11b00000-0000-0000-0000-000000000000',
    'type', 'issue', 'asset_id', a ->> 'id',
    'sender_member_id', '11000000-0000-0000-0000-000000000006', 'receiver_member_id', '11000000-0000-0000-0000-000000000007',
    'sender_ack', jsonb_build_object('client_id', '11d10000-0000-0000-0000-000000000009', 'condition', 'good')));
  insert into vars values ('beta_issue', (ho ->> 'id')::uuid);
  reset role;
end $$;

-- Snapshots of what must survive unchanged.
create temp table kept_handovers as
  select h.id, to_jsonb(h) as row from public.handovers h where h.status = 'completed';
create temp table kept_acks as
  select k.id, to_jsonb(k) as row from public.handover_acknowledgements k;
create temp table kept_history as
  select x.id, to_jsonb(x) as row from public.asset_history x;
create temp table kept_audit as
  select x.id, to_jsonb(x) as row from public.audit_logs x;
create temp table kept_others as
  select m.id, to_jsonb(m) as row from public.organization_members m
  where m.organization_id in ('11b00000-0000-0000-0000-000000000000', '11c00000-0000-0000-0000-000000000000');

-- ══ Privileges ══
select ok(not has_function_privilege('anon', 'private.delete_account_data(uuid)', 'EXECUTE')
          and not has_function_privilege('authenticated', 'private.delete_account_data(uuid)', 'EXECUTE'),
  'app users cannot call private.delete_account_data');
select ok(has_function_privilege('service_role', 'private.delete_account_data(uuid)', 'EXECUTE'),
  'the service role can call private.delete_account_data');
select ok(not has_function_privilege('anon', 'public.process_account_deletion(uuid)', 'EXECUTE')
          and not has_function_privilege('authenticated', 'public.process_account_deletion(uuid)', 'EXECUTE'),
  'app users cannot call process_account_deletion');
select ok(has_function_privilege('service_role', 'public.process_account_deletion(uuid)', 'EXECUTE'),
  'the service role can call process_account_deletion');
select ok(has_function_privilege('authenticated', 'public.account_deletion_preflight()', 'EXECUTE')
          and not has_function_privilege('anon', 'public.account_deletion_preflight()', 'EXECUTE'),
  'only signed-in users can run the preflight');
select ok(not has_function_privilege('authenticated', 'private.account_deletion_report(uuid)', 'EXECUTE')
          and not has_function_privilege('anon', 'private.account_deletion_report(uuid)', 'EXECUTE'),
  'app users cannot read another person''s deletion report');
select has_column('public', 'profiles', 'deleted_at', 'profiles.deleted_at exists');

set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001101","role":"authenticated"}';
select throws_ok($$select private.delete_account_data('00000000-0000-0000-0000-000000001103')$$, '42501', null,
  'an authenticated user calling the private function is refused');
select throws_ok($$select public.process_account_deletion('00000000-0000-0000-0000-000000001103')$$, '42501', null,
  'an authenticated user calling process_account_deletion is refused');
set local role anon;
set local request.jwt.claims = '{"role":"anon"}';
select throws_ok($$select public.account_deletion_preflight()$$, '42501', null, 'anon cannot run the preflight');
select throws_ok($$select private.delete_account_data('00000000-0000-0000-0000-000000001101')$$, '42501', null,
  'anon calling the private function is refused');
set local role authenticated;
set local request.jwt.claims = '{"role":"authenticated"}';
select throws_ok($$select public.account_deletion_preflight()$$, 'P0001', 'NOT_AUTHORIZED',
  'the preflight needs a user id');

-- ══ Preflight ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001103","role":"authenticated"}';  -- Max
select is(public.account_deletion_preflight(),
  '{"can_delete":false,"already_deleted":false,
    "blockers":[{"code":"MEMBER_HOLDS_ASSETS","organization_id":"11a00000-0000-0000-0000-000000000000",
                 "organization_name":"Acme","detail":"You still hold 1 asset in Acme. Return or transfer it first."}],
    "organizations_to_archive":[],"pending_handovers":{"to_cancel":0,"to_reject":1}}'::jsonb,
  'preflight: a member holding an asset is blocked with MEMBER_HOLDS_ASSETS');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001107","role":"authenticated"}';  -- Oscar
select is(public.account_deletion_preflight(),
  '{"can_delete":false,"already_deleted":false,
    "blockers":[{"code":"OWNER_MUST_TRANSFER","organization_id":"11c00000-0000-0000-0000-000000000000",
                 "organization_name":"Ostrich",
                 "detail":"You are the owner of Ostrich, which has 1 other active member. Transfer ownership first."}],
    "organizations_to_archive":[],"pending_handovers":{"to_cancel":0,"to_reject":0}}'::jsonb,
  'preflight: an owner with other active members is blocked with OWNER_MUST_TRANSFER');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001101","role":"authenticated"}';  -- Dana
select is(public.account_deletion_preflight(),
  '{"can_delete":true,"already_deleted":false,"blockers":[],
    "organizations_to_archive":[{"organization_id":"11500000-0000-0000-0000-000000000000","organization_name":"Dana Solo"}],
    "pending_handovers":{"to_cancel":1,"to_reject":1}}'::jsonb,
  'preflight: Dana can delete; her solo organization will be archived; one handover cancelled, one rejected');

-- ══ Blockers enforced by the deletion itself ══
reset role;
set local role service_role;
set local request.jwt.claims = '{"role":"service_role"}';
select throws_ok($$select public.process_account_deletion('00000000-0000-0000-0000-000000001103')$$,
  'P0001', 'MEMBER_HOLDS_ASSETS', 'deletion is refused while the person holds assets');
select throws_ok($$select public.process_account_deletion('00000000-0000-0000-0000-000000001107')$$,
  'P0001', 'OWNER_MUST_TRANSFER', 'deletion is refused for the owner of an organization with other active members');
select throws_ok($$select public.process_account_deletion(null)$$, 'P0001', 'VALIDATION_FAILED',
  'a null user id is rejected');
select throws_ok($$select public.process_account_deletion('00000000-0000-0000-0000-00000000ffff')$$,
  'P0001', 'ACCOUNT_NOT_FOUND', 'an unknown user id is rejected');
reset role;
select is((select count(*)::int from public.profiles where deleted_at is not null), 0,
  'refused deletions change nothing');
select is((select status::text from public.organization_members where id = '11000000-0000-0000-0000-000000000003'),
  'active', 'a refused member keeps their membership');

-- ══ Delete Dana ══
set local role service_role;
set local request.jwt.claims = '{"role":"service_role"}';
create temp table result1 as select public.process_account_deletion('00000000-0000-0000-0000-000000001101') as r;
reset role;

select is((select r - 'handovers_cancelled' - 'handovers_rejected' from result1),
  '{"deleted":true,"user_id":"00000000-0000-0000-0000-000000001101","already_deleted":false,
    "avatar_path":"00000000-0000-0000-0000-000000001101/me.jpg","memberships_removed":2,
    "organizations_archived":["11500000-0000-0000-0000-000000000000"],"invitations_revoked":1,
    "notifications_deleted":3}'::jsonb,
  'the result reports what was done, including the old avatar path for storage cleanup');
select is((select r -> 'handovers_cancelled' from result1),
  jsonb_build_array((select v from vars where k = 'by_dana')), 'the result lists the cancelled handover');
select is((select r -> 'handovers_rejected' from result1),
  jsonb_build_array((select v from vars where k = 'to_dana')), 'the result lists the rejected handover');

-- Profile.
select results_eq(
  $$select full_name, email, phone, avatar_path, deleted_at is not null from public.profiles
    where id = '00000000-0000-0000-0000-000000001101'$$,
  $$values ('Deleted user'::text, 'deleted+00000000-0000-0000-0000-000000001101@invalid'::text, null::text, null::text, true)$$,
  'the profile is anonymised and marked deleted');
select is((select count(*)::int from public.profiles where id = '00000000-0000-0000-0000-000000001101'), 1,
  'the profile row is kept so records still resolve');

-- Memberships.
select results_eq(
  $$select id::text, status::text, role::text, job_title from public.organization_members
    where user_id = '00000000-0000-0000-0000-000000001101' order by id$$,
  $$values ('11000000-0000-0000-0000-000000000001', 'removed', 'manager', 'Site lead'::text),
           ('11000000-0000-0000-0000-000000000005', 'removed', 'owner', null::text)$$,
  'every membership is removed');

-- Organizations.
select isnt((select archived_at from public.organizations where id = '11500000-0000-0000-0000-000000000000'), null,
  'the organization Dana owned alone is archived');
select is((select status::text from public.organization_invitations where id = '11e00000-0000-0000-0000-000000000001'),
  'revoked', 'its pending invitations are revoked');
select is((select archived_at from public.organizations where id = '11a00000-0000-0000-0000-000000000000'), null,
  'an organization where Dana was a plain member is not archived');

-- Pending handovers.
select results_eq(
  $$select status::text, cancelled_at is not null, cancel_reason from public.handovers
    where id = (select v from vars where k = 'by_dana')$$,
  $$values ('cancelled', true, 'Cancelled automatically: the sender deleted their account.'::text)$$,
  'a pending handover Dana started is cancelled, with the reason');
select results_eq(
  $$select status::text, cancelled_at is null, cancel_reason is null, completed_at is null, receipt_number is null
    from public.handovers where id = (select v from vars where k = 'to_dana')$$,
  $$values ('rejected', true, true, true, true)$$,
  'a pending handover addressed to Dana is rejected');
select is(
  (select count(*)::int from public.handover_acknowledgements
   where handover_id = (select v from vars where k = 'to_dana') and party = 'receiver'),
  0, 'the system rejection records no acknowledgement on Dana''s behalf');
select results_eq(
  $$select event, actor_member_id is null, details->>'reason', (details->>'system')::boolean
    from public.asset_history where handover_id in (select v from vars where k in ('by_dana', 'to_dana'))
      and event in ('handover_cancelled', 'handover_rejected')
    order by event$$,
  $$values ('handover_cancelled'::text, true, 'account_deleted'::text, true),
           ('handover_rejected'::text, true, 'account_deleted'::text, true)$$,
  'history records both outcomes as system events');
select is(
  (select count(*)::int from public.notifications
   where recipient_member_id = '11000000-0000-0000-0000-000000000003' and type = 'handover_cancelled'
     and data->>'handover_id' = (select v from vars where k = 'by_dana')::text),
  1, 'the receiver of the cancelled handover is told');
select is(
  (select body from public.notifications
   where recipient_member_id = '11000000-0000-0000-0000-000000000004' and type = 'handover_rejected'),
  'The handover of Laptop 4 was rejected automatically because the receiver''s account was deleted. It stays with you.',
  'the sender of the rejected handover is told it was rejected automatically');
select is(
  (select count(*)::int from public.notifications
   where recipient_member_id in ('11000000-0000-0000-0000-000000000001', '11000000-0000-0000-0000-000000000005')),
  0, 'Dana''s own notifications are deleted');
select is((select status::text from public.assets where id = (select v from vars where k = 'asset4')), 'available',
  'the asset of the rejected handover did not change hands');

-- Kept records.
select set_eq($$select id, row from kept_handovers$$,
  $$select h.id, to_jsonb(h) from public.handovers h where h.id in (select id from kept_handovers)$$,
  'completed handovers are unchanged');
select is(
  (select count(*)::int from public.handovers
   where status = 'completed'
     and '11000000-0000-0000-0000-000000000001' in (sender_member_id, receiver_member_id)),
  2, 'completed handovers still reference Dana''s membership');
select set_eq($$select id, row from kept_acks$$,
  $$select k.id, to_jsonb(k) from public.handover_acknowledgements k$$,
  'acknowledgements are unchanged (none added, none altered)');
select is(
  (select count(*)::int from public.handover_acknowledgements where user_id = '00000000-0000-0000-0000-000000001101'),
  3, 'Dana''s acknowledgements (two completed handovers, one cancelled) still name her user id');
select ok(
  (select bool_and(exists (select 1 from public.asset_history x where x.id = k.id and to_jsonb(x) = k.row))
   from kept_history k),
  'earlier history events are unchanged');
select ok(
  (select bool_and(exists (select 1 from public.audit_logs x where x.id = k.id and to_jsonb(x) = k.row))
   from kept_audit k),
  'earlier audit rows are unchanged');
select is(private.member_name('11000000-0000-0000-0000-000000000001'), 'Deleted user',
  'records resolve Dana''s membership to "Deleted user"');

-- Other tenants.
select set_eq($$select id, row from kept_others$$,
  $$select m.id, to_jsonb(m) from public.organization_members m
    where m.organization_id in ('11b00000-0000-0000-0000-000000000000', '11c00000-0000-0000-0000-000000000000')$$,
  'memberships of other organizations are untouched');
select is((select status::text from public.handovers where id = (select v from vars where k = 'beta_issue')),
  'pending', 'pending handovers of other organizations are untouched');
select is((select status::text from public.organization_invitations where id = '11e00000-0000-0000-0000-000000000002'),
  'pending', 'invitations of other organizations are untouched');
select is((select count(*)::int from public.audit_logs
           where action = 'rpc:delete_account' and organization_id in
             ('11b00000-0000-0000-0000-000000000000', '11c00000-0000-0000-0000-000000000000')),
  0, 'no deletion audit entries in other organizations');

-- Audit.
select results_eq(
  $$select entity_type, count(*)::int from public.audit_logs
    where action = 'rpc:delete_account' and actor_user_id = '00000000-0000-0000-0000-000000001101'
    group by entity_type order by entity_type$$,
  $$values ('handovers'::text, 2), ('organization_members'::text, 2), ('profiles'::text, 1)$$,
  'the deletion is audited, with Dana as the actor');
select is(
  (select count(*)::int from public.audit_logs where id not in (select id from kept_audit)
     and (coalesce(before::text, '') || coalesce(after::text, '')) ~* 'dana@example\.com|Dana Deleter|7700 900000'),
  0, 'no new audit row copies Dana''s email, name or phone');

-- ══ Idempotency ══
create temp table audit_count as select count(*) as n from public.audit_logs;
set local role service_role;
set local request.jwt.claims = '{"role":"service_role"}';
create temp table result2 as select public.process_account_deletion('00000000-0000-0000-0000-000000001101') as r;
reset role;
select is((select r from result2),
  '{"deleted":true,"user_id":"00000000-0000-0000-0000-000000001101","already_deleted":true,"avatar_path":null,
    "memberships_removed":0,"organizations_archived":[],"invitations_revoked":0,"handovers_cancelled":[],
    "handovers_rejected":[],"notifications_deleted":0}'::jsonb,
  'a second call succeeds and changes nothing');
select is((select count(*) from public.audit_logs), (select n from audit_count),
  'a second call writes no audit rows');
select is((select count(*)::int from public.profiles where deleted_at is not null), 1,
  'still exactly one deleted profile');

-- ══ After deletion ══
-- Supabase Auth's soft delete obfuscates auth.users.email: the profile keeps its placeholder.
update auth.users set email = 'obfuscated-value' where id = '00000000-0000-0000-0000-000000001101';
select is((select email from public.profiles where id = '00000000-0000-0000-0000-000000001101'),
  'deleted+00000000-0000-0000-0000-000000001101@invalid', 'auth email changes no longer reach a deleted profile');
update auth.users set email = 'max2@example.com' where id = '00000000-0000-0000-0000-000000001103';
select is((select email from public.profiles where id = '00000000-0000-0000-0000-000000001103'),
  'max2@example.com', 'auth email changes still reach live profiles');

-- Colleagues still see "Deleted user" in team lists and profiles.
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001102","role":"authenticated"}';  -- Olivia
select results_eq(
  $$select e->>'full_name', e->>'status' from jsonb_array_elements(
      public.team_overview('11a00000-0000-0000-0000-000000000000')->'members') e
    where e->>'member_id' = '11000000-0000-0000-0000-000000000001'$$,
  $$values ('Deleted user'::text, 'removed'::text)$$,
  'team_overview lists the deleted member as "Deleted user"');
select results_eq(
  $$select full_name, deleted_at is not null from public.profiles where id = '00000000-0000-0000-0000-000000001101'$$,
  $$values ('Deleted user'::text, true)$$,
  'colleagues read the anonymised profile and can tell it is deleted');
select throws_ok($$select public.set_member_status('11000000-0000-0000-0000-000000000001', 'active')$$,
  'P0001', 'ACCOUNT_DELETED', 'a deleted account cannot be reactivated in an organization');
select throws_ok(
  $$select public.create_invitation('11a00000-0000-0000-0000-000000000000',
    'deleted+00000000-0000-0000-0000-000000001101@invalid')$$,
  'P0001', 'VALIDATION_FAILED', 'the placeholder email cannot be invited');

-- An access token issued before deletion is useless.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001101","role":"authenticated"}';  -- Dana
update public.profiles set full_name = 'Dana Again' where id = '00000000-0000-0000-0000-000000001101';
select throws_ok($$select public.create_organization('Comeback Ltd')$$, 'P0001', 'ACCOUNT_DELETED',
  'a deleted account cannot create an organization');
select is(public.account_deletion_preflight() -> 'already_deleted', 'true'::jsonb,
  'the preflight reports an already deleted account');
reset role;
select is((select full_name from public.profiles where id = '00000000-0000-0000-0000-000000001101'), 'Deleted user',
  'a deleted account cannot edit its profile');

-- ══ Audit redaction going forward ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001102","role":"authenticated"}';  -- Olivia
create temp table inv as select public.create_invitation('11a00000-0000-0000-0000-000000000000', 'New.Person@Example.com') as r;
select lives_ok($$select public.revoke_invitation(((select r from inv)->>'invitation_id')::uuid)$$,
  'the invitation can be revoked');
reset role;
select is(
  (select count(*)::int from public.audit_logs
   where entity_id = ((select r from inv)->>'invitation_id')::uuid
     and (coalesce(before::text, '') || coalesce(after::text, '')) ilike '%new.person@example.com%'),
  0, 'invitation audit rows no longer contain the invitee''s email');
select is(
  (select count(*)::int from public.audit_logs
   where entity_id = ((select r from inv)->>'invitation_id')::uuid
     and coalesce(after ->> 'email_sha256', before ->> 'email_sha256') = private.sha256_hex('new.person@example.com')),
  5, 'insert, both updates (email status, revoke) and both RPC entries carry sha256(lower(email)) instead');
select is(private.audit_redact('{"email":" A@B.co ","purchase_token":"x","token_hash":"y","k":1}'::jsonb),
  jsonb_build_object('k', 1, 'email_sha256', private.sha256_hex('a@b.co')),
  'audit_redact hashes email and drops secrets');
select is(private.audit_redact('{"k":1}'::jsonb), '{"k":1}'::jsonb, 'audit_redact leaves other rows alone');

-- ══ Append-only guarantees are untouched ══
select throws_ok($$update public.audit_logs set after = null where action = 'rpc:delete_account'$$,
  'P0001', 'APPEND_ONLY', 'deletion audit rows are append-only');
select throws_ok($$delete from public.audit_logs where actor_user_id = '00000000-0000-0000-0000-000000001101'$$,
  'P0001', 'APPEND_ONLY', 'audit rows of a deleted user cannot be deleted');
select throws_ok($$delete from public.handover_acknowledgements where user_id = '00000000-0000-0000-0000-000000001101'$$,
  'P0001', 'APPEND_ONLY', 'acknowledgements of a deleted user cannot be deleted');
select throws_ok(
  $$update public.handovers set notes = 'x' where id = (select v from vars where k = 'done_issue')$$,
  'P0001', 'APPEND_ONLY', 'completed handovers of a deleted user stay immutable');
select throws_ok(
  $$update public.handovers set cancel_reason = 'x' where id = (select v from vars where k = 'to_dana')$$,
  'P0001', 'APPEND_ONLY', 'the system-rejected handover is final');
select throws_ok($$delete from public.asset_history where handover_id = (select v from vars where k = 'to_dana')$$,
  'P0001', 'APPEND_ONLY', 'history stays append-only');

-- ══ Sole owner with suspended members only, and a member without organizations ══
insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-000000001109', 'nora@example.com', '{"full_name":"Nora Nobody"}');
set local role service_role;
set local request.jwt.claims = '{"role":"service_role"}';
select is((public.process_account_deletion('00000000-0000-0000-0000-000000001109') - 'user_id'),
  '{"deleted":true,"already_deleted":false,"avatar_path":null,"memberships_removed":0,"organizations_archived":[],
    "invitations_revoked":0,"handovers_cancelled":[],"handovers_rejected":[],"notifications_deleted":0}'::jsonb,
  'an account without organizations can be deleted');
reset role;

-- Oscar can delete once Omar is suspended (only active members block).
update public.organization_members set status = 'suspended' where id = '11000000-0000-0000-0000-000000000009';
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001107","role":"authenticated"}';
select is(public.account_deletion_preflight() -> 'organizations_to_archive',
  '[{"organization_id":"11c00000-0000-0000-0000-000000000000","organization_name":"Ostrich"}]'::jsonb,
  'an owner whose other members are all inactive will archive the organization');
reset role;
set local role service_role;
set local request.jwt.claims = '{"role":"service_role"}';
select is(public.process_account_deletion('00000000-0000-0000-0000-000000001107') -> 'organizations_archived',
  '["11c00000-0000-0000-0000-000000000000"]'::jsonb, 'and deleting archives it');
reset role;
select is((select status::text from public.organization_members where id = '11000000-0000-0000-0000-000000000009'),
  'suspended', 'suspended members of the archived organization are left as they are');

select * from finish();
rollback;
