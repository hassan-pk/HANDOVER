-- Phase 2: device tokens (push), receipt branding for the generator, receipt_ready notifications.
begin;
create extension if not exists pgtap with schema extensions;
select plan(56);

-- ── Fixture ──
-- Org P (pro, prefix PUSH): Olga owner, Pete member, Sue suspended member. Org L: lapsed pro with branding.
-- Una has no organization (device tokens are per user, not per organization).
insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-000000012a01', 'olga@push.test', '{"full_name":"Olga Owner"}'),
  ('00000000-0000-0000-0000-000000012a02', 'pete@push.test', '{"full_name":"Pete Member"}'),
  ('00000000-0000-0000-0000-000000012a03', 'sue@push.test',  '{"full_name":"Sue Suspended"}'),
  ('00000000-0000-0000-0000-000000012a04', 'una@push.test',  '{"full_name":"Una Unattached"}');

insert into public.organizations (id, name, created_by, receipt_prefix) values
  ('12a00000-0000-0000-0000-000000000000', 'Org P', '00000000-0000-0000-0000-000000012a01', 'PUSH'),
  ('12b00000-0000-0000-0000-000000000000', 'Org L', '00000000-0000-0000-0000-000000012a01', 'HO');
insert into public.organization_members (id, organization_id, user_id, role, status) values
  ('12e00000-0000-0000-0000-000000000001', '12a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000012a01', 'owner', 'active'),
  ('12e00000-0000-0000-0000-000000000002', '12a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000012a02', 'member', 'active'),
  ('12e00000-0000-0000-0000-000000000003', '12a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000012a03', 'member', 'active'),
  ('12e00000-0000-0000-0000-000000000011', '12b00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000012a01', 'owner', 'active');
insert into public.subscriptions (organization_id, tier, status) values
  ('12a00000-0000-0000-0000-000000000000', 'pro', 'active'),
  ('12b00000-0000-0000-0000-000000000000', 'pro', 'active');
update public.organizations set brand_color = '#112233', logo_path = '12a00000-0000-0000-0000-000000000000/logo.png'
  where id = '12a00000-0000-0000-0000-000000000000';
update public.organizations set brand_color = '#445566', logo_path = '12b00000-0000-0000-0000-000000000000/logo.png'
  where id = '12b00000-0000-0000-0000-000000000000';
update public.subscriptions set status = 'expired' where organization_id = '12b00000-0000-0000-0000-000000000000';

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000012a01","role":"authenticated"}';
insert into public.assets (id, client_id, organization_id, asset_tag, name, category) values
  ('12aa0000-0000-0000-0000-000000000001', '12ac0000-0000-0000-0000-000000000001', '12a00000-0000-0000-0000-000000000000', 'LAP-1', 'Laptop', 'IT'),
  ('12aa0000-0000-0000-0000-000000000002', '12ac0000-0000-0000-0000-000000000002', '12a00000-0000-0000-0000-000000000000', 'PHN-1', 'Phone', 'IT'),
  ('12aa0000-0000-0000-0000-000000000003', '12ac0000-0000-0000-0000-000000000003', '12a00000-0000-0000-0000-000000000000', 'MON-1', 'Monitor', 'IT');
set local request.jwt.claims = '';

-- Issue payload: handover client id 12c0…NN, Olga → member id digit R, asset digit A.
create function pg_temp.issue(c text, asset text, receiver text)
returns jsonb language sql as $f$
  select jsonb_build_object(
    'client_id', '12c00000-0000-0000-0000-0000000000' || c,
    'organization_id', '12a00000-0000-0000-0000-000000000000',
    'type', 'issue',
    'asset_id', '12aa0000-0000-0000-0000-00000000000' || asset,
    'sender_member_id', '12e00000-0000-0000-0000-000000000001',
    'receiver_member_id', '12e00000-0000-0000-0000-00000000000' || receiver,
    'sender_ack', jsonb_build_object('client_id', '12d00000-0000-0000-0000-0000000000' || c, 'condition', 'good'))
$f$;
create function pg_temp.hid(c text)
returns uuid language sql security definer as $f$
  select id from public.handovers where client_id = ('12c00000-0000-0000-0000-0000000000' || c)::uuid
$f$;
grant execute on function pg_temp.hid(text) to authenticated, service_role;

-- H01: Olga → Pete, confirmed (completed). H02: Olga → Sue, rejected (Sue is suspended afterwards).
-- H03: Olga → Pete, still pending.
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000012a01","role":"authenticated"}';
do $$ begin
  perform public.submit_handover(pg_temp.issue('01', '1', '2'));
  perform public.submit_handover(pg_temp.issue('02', '2', '3'));
  perform public.submit_handover(pg_temp.issue('03', '3', '2'));
end $$;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000012a02","role":"authenticated"}';
do $$ begin
  perform public.respond_to_handover(jsonb_build_object('handover_id', pg_temp.hid('01'),
    'client_id', '12f00000-0000-0000-0000-000000000001', 'decision', 'confirmed', 'condition', 'good'));
end $$;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000012a03","role":"authenticated"}';
do $$ begin
  perform public.respond_to_handover(jsonb_build_object('handover_id', pg_temp.hid('02'),
    'client_id', '12f00000-0000-0000-0000-000000000002', 'decision', 'rejected', 'condition', 'good',
    'notes', 'Wrong phone'));
end $$;
reset role;
set local request.jwt.claims = '';
update public.organization_members set status = 'suspended' where id = '12e00000-0000-0000-0000-000000000003';

-- ══ device_tokens: schema and privileges ══
select has_table('public', 'device_tokens', 'device_tokens exists');
select columns_are('public', 'device_tokens',
  array['id', 'user_id', 'fcm_token', 'platform', 'app_version', 'created_at', 'updated_at'],
  'device_tokens has the documented columns');
select ok((select relrowsecurity from pg_class where oid = 'public.device_tokens'::regclass), 'RLS is on');
select ok(not has_table_privilege('anon', 'public.device_tokens', 'SELECT, INSERT, UPDATE, DELETE, TRUNCATE'),
  'anon has no access to device tokens');
select ok(has_table_privilege('service_role', 'public.device_tokens', 'SELECT, DELETE')
          and not has_table_privilege('service_role', 'public.device_tokens', 'INSERT')
          and not has_any_column_privilege('service_role', 'public.device_tokens', 'UPDATE'),
  'the service role reads and deletes tokens only');
select ok(not has_column_privilege('authenticated', 'public.device_tokens', 'user_id', 'UPDATE')
          and not has_column_privilege('authenticated', 'public.device_tokens', 'fcm_token', 'UPDATE'),
  'users cannot move a token row to another user or rewrite the token');
select is(
  (select array_agg(f order by f) from unnest(array['public.register_device_token(text, text, text)',
     'public.unregister_device_token(text)', 'public.receipt_branding(uuid)', 'public.notify_receipt_ready(uuid)']) f
   where has_function_privilege('anon', f, 'EXECUTE')),
  null, 'anon can call none of the new functions');
select ok(has_function_privilege('authenticated', 'public.register_device_token(text, text, text)', 'EXECUTE')
          and has_function_privilege('authenticated', 'public.unregister_device_token(text)', 'EXECUTE'),
  'signed-in users can register and unregister tokens');
select ok(not has_function_privilege('authenticated', 'public.receipt_branding(uuid)', 'EXECUTE')
          and not has_function_privilege('authenticated', 'public.notify_receipt_ready(uuid)', 'EXECUTE'),
  'app users cannot call the receipt generator''s functions');
select ok(has_function_privilege('service_role', 'public.receipt_branding(uuid)', 'EXECUTE')
          and has_function_privilege('service_role', 'public.notify_receipt_ready(uuid)', 'EXECUTE')
          and not has_function_privilege('service_role', 'public.register_device_token(text, text, text)', 'EXECUTE'),
  'the service role can call the receipt generator''s functions only');
select ok(not has_function_privilege('authenticated', 'private.branding_json(uuid)', 'EXECUTE'),
  'the branding helper is internal');

-- ══ register_device_token ══
set local role authenticated;
set local request.jwt.claims = '';
select throws_ok($$select public.register_device_token('tok-a', 'android', '1.0.0')$$,
  'P0001', 'NOT_AUTHORIZED', 'signed-out callers cannot register');
select throws_ok($$select public.unregister_device_token('tok-a')$$,
  'P0001', 'NOT_AUTHORIZED', 'signed-out callers cannot unregister');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000012a02","role":"authenticated"}';
select throws_ok($$select public.register_device_token('tok-a', 'ios', '1.0.0')$$,
  'P0001', 'VALIDATION_FAILED', 'unknown platforms are refused');
select throws_ok($$select public.register_device_token('bad token with spaces', 'android', null)$$,
  'P0001', 'VALIDATION_FAILED', 'malformed tokens are refused');
select throws_ok($$select public.register_device_token('', 'android', null)$$,
  'P0001', 'VALIDATION_FAILED', 'empty tokens are refused');
select throws_ok($$select public.register_device_token(null, 'android', null)$$,
  'P0001', 'VALIDATION_FAILED', 'null tokens are refused');
select throws_ok(format($$select public.register_device_token('tok-a', 'android', %L)$$, repeat('9', 41)),
  'P0001', 'VALIDATION_FAILED', 'app versions are at most 40 characters');

select lives_ok($$select public.register_device_token(' tok-a:APA91b_x-y.z ', 'android', '1.0.0')$$,
  'a user registers a token (trimmed)');
select results_eq($$select user_id, fcm_token, platform, app_version from public.device_tokens$$,
  $$values ('00000000-0000-0000-0000-000000012a02'::uuid, 'tok-a:APA91b_x-y.z', 'android', '1.0.0')$$,
  'the token is stored for the caller');
select lives_ok($$select public.register_device_token('tok-a:APA91b_x-y.z', 'android', '1.1.0')$$,
  're-registering the same token is an upsert');
select results_eq($$select count(*)::int, max(app_version) from public.device_tokens$$, $$values (1, '1.1.0')$$,
  'the upsert updates the row instead of adding one');
select lives_ok($$select public.register_device_token('tok-web', 'web', '')$$, 'a web token without version');
select is((select app_version from public.device_tokens where fcm_token = 'tok-web'), null, 'a blank version is null');

-- RLS: other users see nothing and cannot write rows for someone else.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000012a04","role":"authenticated"}';
select is((select count(*)::int from public.device_tokens), 0, 'a user does not see other users'' tokens');
select throws_ok($$insert into public.device_tokens (user_id, fcm_token, platform)
    values ('00000000-0000-0000-0000-000000012a02', 'tok-forged', 'android')$$,
  '42501', null, 'a user cannot insert a token for someone else');
select lives_ok($$insert into public.device_tokens (fcm_token, platform) values ('tok-una-direct', 'android')$$,
  'a user can insert their own token directly (user_id defaults to the caller)');
update public.device_tokens set app_version = 'hacked' where fcm_token = 'tok-web';
delete from public.device_tokens where fcm_token = 'tok-web';
select lives_ok($$select public.unregister_device_token('tok-web')$$, 'unregistering someone else''s token is a no-op');
reset role;
select results_eq($$select count(*)::int, max(coalesce(app_version, '-')) from public.device_tokens where fcm_token = 'tok-web'$$,
  $$values (1, '-')$$, 'other users cannot update, delete or unregister a token they do not own');
set local role authenticated;

-- The same device signs in as another account: the token moves.
select lives_ok($$select public.register_device_token('tok-a:APA91b_x-y.z', 'android', '2.0.0')$$,
  'another user registers a token already held by someone else');
reset role;
select results_eq($$select user_id, app_version from public.device_tokens where fcm_token = 'tok-a:APA91b_x-y.z'$$,
  $$values ('00000000-0000-0000-0000-000000012a04'::uuid, '2.0.0')$$, 'the token is reassigned to the new user');
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000012a02","role":"authenticated"}';
select set_eq($$select fcm_token from public.device_tokens$$, $$values ('tok-web')$$,
  'the previous user no longer sees the moved token');

-- Unregister and the per-user cap.
select lives_ok($$select public.unregister_device_token('tok-web')$$, 'a user unregisters their token');
select is((select count(*)::int from public.device_tokens), 0, 'the token is gone');
select lives_ok($$select public.register_device_token('tok-' || g, 'android', null) from generate_series(1, 12) g$$,
  'a user registers twelve tokens');
select is((select count(*)::int from public.device_tokens), 10, 'only the ten most recently registered tokens are kept');
reset role;

-- Service role (send-push) reads and deletes; deleting the user removes their tokens.
set local role service_role;
set local request.jwt.claims = '{"role":"service_role"}';
select is((select count(*)::int from public.device_tokens where user_id = '00000000-0000-0000-0000-000000012a04'), 2,
  'the service role reads every user''s tokens');
select lives_ok($$delete from public.device_tokens where fcm_token = 'tok-una-direct'$$, 'the service role prunes a dead token');
select throws_ok($$insert into public.device_tokens (user_id, fcm_token, platform)
    values ('00000000-0000-0000-0000-000000012a04', 'tok-sr', 'android')$$,
  '42501', null, 'the service role does not insert tokens');
reset role;
set local request.jwt.claims = '';
delete from auth.users where id = '00000000-0000-0000-0000-000000012a04';
select is((select count(*)::int from public.device_tokens where fcm_token = 'tok-a:APA91b_x-y.z'), 0,
  'deleting a user deletes their tokens');

-- ══ Branding for receipts ══
set local role service_role;
set local request.jwt.claims = '{"role":"service_role"}';
select is(public.receipt_branding('12a00000-0000-0000-0000-000000000000'),
  '{"organization_id":"12a00000-0000-0000-0000-000000000000","tier":"pro","enabled":true,"logo_path":"12a00000-0000-0000-0000-000000000000/logo.png","brand_color":"#112233"}'::jsonb,
  'receipt branding is enabled on a paid plan');
select is((public.receipt_branding('12b00000-0000-0000-0000-000000000000') ->> 'enabled')::boolean, false,
  'a lapsed plan''s branding is not enabled for receipts');
select is(public.receipt_branding('ffffffff-0000-0000-0000-000000000000'), null, 'unknown organizations have no branding');
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000012a02","role":"authenticated"}';
select is(public.organization_branding('12a00000-0000-0000-0000-000000000000') ->> 'brand_color', '#112233',
  'organization_branding still answers members');
select throws_ok($$select public.organization_branding('12b00000-0000-0000-0000-000000000000')$$,
  'P0001', 'NOT_AUTHORIZED', 'organization_branding still refuses non-members');

-- ══ notify_receipt_ready ══
set local role service_role;
set local request.jwt.claims = '{"role":"service_role"}';
select throws_ok($$select public.notify_receipt_ready('ffffffff-0000-0000-0000-000000000000')$$,
  'P0001', 'HANDOVER_NOT_FOUND', 'unknown handovers are refused');
select throws_ok($$select public.notify_receipt_ready(pg_temp.hid('01'))$$,
  'P0001', 'VALIDATION_FAILED', 'no notification before the receipt is attached');
update public.handovers set receipt_path = '12a00000-0000-0000-0000-000000000000/' || pg_temp.hid('01') || '.pdf',
  receipt_sha256 = repeat('ab', 32) where id = pg_temp.hid('01');
update public.handovers set receipt_path = '12a00000-0000-0000-0000-000000000000/' || pg_temp.hid('02') || '.pdf',
  receipt_sha256 = repeat('cd', 32) where id = pg_temp.hid('02');
select is(public.notify_receipt_ready(pg_temp.hid('01')), 2, 'sender and receiver are notified');
select is(public.notify_receipt_ready(pg_temp.hid('01')), 0, 'a second call notifies nobody again');
select is(public.notify_receipt_ready(pg_temp.hid('02')), 1, 'suspended parties are not notified');
select throws_ok($$select public.notify_receipt_ready(pg_temp.hid('03'))$$,
  'P0001', 'VALIDATION_FAILED', 'a pending handover has no receipt to announce');
reset role;
set local request.jwt.claims = '';
select results_eq(
  $$select recipient_member_id, title, body, data from public.notifications
    where type = 'receipt_ready' and data ->> 'handover_id' = pg_temp.hid('01')::text order by recipient_member_id$$,
  $$select m, 'Receipt ready', 'Receipt PUSH-' || to_char(now() at time zone 'UTC', 'YYYY') || '-000001 for Laptop (LAP-1) is ready.',
           jsonb_build_object('handover_id', pg_temp.hid('01'), 'asset_id', '12aa0000-0000-0000-0000-000000000001',
                              'receipt_number', 'PUSH-' || to_char(now() at time zone 'UTC', 'YYYY') || '-000001')
    from unnest(array['12e00000-0000-0000-0000-000000000001', '12e00000-0000-0000-0000-000000000002']::uuid[]) m$$,
  'completed: both parties get a receipt_ready notification with the receipt number');
select results_eq(
  $$select recipient_member_id, title, data ? 'receipt_number' from public.notifications
    where type = 'receipt_ready' and data ->> 'handover_id' = pg_temp.hid('02')::text$$,
  $$values ('12e00000-0000-0000-0000-000000000001'::uuid, 'Rejection record ready', false)$$,
  'rejected: the record is announced without a receipt number');
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000012a02","role":"authenticated"}';
select is((select count(*)::int from public.notifications where type = 'receipt_ready'), 1,
  'a party sees only their own receipt_ready notification');
reset role;
set local request.jwt.claims = '';
select is((select count(*)::int from public.notifications where pushed_at is not null), 0,
  'new notifications are not yet pushed');

-- ══ Optional pg_net wiring ══
select is(
  exists (select 1 from pg_trigger where tgname = 'notifications_request_push')
    and exists (select 1 from pg_trigger where tgname = 'handovers_request_receipt'),
  exists (select 1 from pg_extension where extname = 'pg_net') and exists (select 1 from pg_namespace where nspname = 'vault'),
  'the Edge Function triggers exist exactly where pg_net and Vault are available');

select * from finish();
rollback;
