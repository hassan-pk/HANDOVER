-- Invitation emails (queueing through pg_net, delivery status, resend), the anonymous invitation
-- preview, and the service-role helpers of accept-invitation-signup.
begin;
create extension if not exists pgtap with schema extensions;
select plan(83);

-- ── Fixture ──
-- Org I: Ann owner, Adam admin, Max manager. Org Z: Zed owner. Eve has an account but no
-- organization; Ivy has no account yet.
insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-000000015a01', 'ann@invite.test',  '{"full_name":"Ann Owner"}'),
  ('00000000-0000-0000-0000-000000015a02', 'adam@invite.test', '{"full_name":"Adam Admin"}'),
  ('00000000-0000-0000-0000-000000015a03', 'max@invite.test',  '{"full_name":"Max Manager"}'),
  ('00000000-0000-0000-0000-000000015a04', 'zed@invite.test',  '{"full_name":"Zed Other"}'),
  ('00000000-0000-0000-0000-000000015a05', 'Eve@Invite.test',  '{"full_name":"Eve Existing"}');
update auth.users set email_confirmed_at = now();

insert into public.organizations (id, name, created_by) values
  ('15a00000-0000-0000-0000-000000000000', 'Org <I> & Co', '00000000-0000-0000-0000-000000015a01'),
  ('15b00000-0000-0000-0000-000000000000', 'Org Z', '00000000-0000-0000-0000-000000015a04');
insert into public.organization_members (id, organization_id, user_id, role, status) values
  ('15e00000-0000-0000-0000-000000000001', '15a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000015a01', 'owner', 'active'),
  ('15e00000-0000-0000-0000-000000000002', '15a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000015a02', 'admin', 'active'),
  ('15e00000-0000-0000-0000-000000000003', '15a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000015a03', 'manager', 'active'),
  ('15e00000-0000-0000-0000-000000000004', '15b00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000015a04', 'owner', 'active');
insert into public.subscriptions (organization_id, tier, status) values
  ('15a00000-0000-0000-0000-000000000000', 'business', 'active'),
  ('15b00000-0000-0000-0000-000000000000', 'free', 'active');

-- Values carried between steps. Temporary, readable by the test roles.
create temp table vars (k text primary key, v jsonb);
grant all on vars to anon, authenticated, service_role;
create function pg_temp.v(key text) returns jsonb language sql as $$ select v from vars where k = key $$;
create function pg_temp.inv(key text) returns public.organization_invitations language sql security definer as $$
  select i.* from public.organization_invitations i where i.id = (select (v ->> 'invitation_id')::uuid from vars where k = key)
$$;
create function pg_temp.inbox_hash(key text) returns text language sql security definer as $$
  select t.token_hash from private.invitation_inbox_tokens t where t.invitation_id = (select (v ->> 'invitation_id')::uuid from vars where k = key)
$$;
grant execute on function pg_temp.v(text), pg_temp.inv(text) to anon, authenticated, service_role;

-- ══ Privileges ══
select ok(has_function_privilege('anon', 'public.invitation_public_preview(text)', 'EXECUTE')
          and has_function_privilege('authenticated', 'public.invitation_public_preview(text)', 'EXECUTE'),
  'anyone (anon included) can call invitation_public_preview');
select ok(not has_function_privilege('anon', 'public.resend_invitation(uuid)', 'EXECUTE')
          and has_function_privilege('authenticated', 'public.resend_invitation(uuid)', 'EXECUTE')
          and not has_function_privilege('service_role', 'public.resend_invitation(uuid)', 'EXECUTE'),
  'resend_invitation is for signed-in users only');
select ok(not has_function_privilege('anon', 'public.invitation_preview(text)', 'EXECUTE'),
  'the full invitation_preview stays closed to anon');
select ok(not has_function_privilege('anon', 'public.create_invitation(uuid, text, public.member_role, uuid)', 'EXECUTE'),
  'anon still cannot create invitations');
select ok(
  bool_and(not has_function_privilege('anon', f, 'EXECUTE') and not has_function_privilege('authenticated', f, 'EXECUTE')
           and has_function_privilege('service_role', f, 'EXECUTE')),
  'the Edge Function helpers are executable by service_role only')
from unnest(array['public.invitation_email_context(uuid, text)', 'public.record_invitation_email(uuid, text, text, int)',
                  'public.invitation_signup_check(text)', 'public.accept_invitation_for_user(text, uuid)']) as f;
select ok(
  bool_and(not has_function_privilege(r, f, 'EXECUTE')),
  'nobody but the owner can call the private email helpers')
from unnest(array['private.invitation_email_request(uuid, text)', 'private.queue_invitation_email(uuid, text)',
                  'private.mask_email(text)']) as f
cross join unnest(array['anon', 'authenticated', 'service_role']) as r;
select ok(has_column_privilege('authenticated', 'public.organization_invitations', 'email_status', 'SELECT')
          and has_column_privilege('authenticated', 'public.organization_invitations', 'email_error', 'SELECT')
          and has_column_privilege('authenticated', 'public.organization_invitations', 'email_sent_at', 'SELECT'),
  'signed-in users may read the email delivery columns (RLS limits rows to owners and admins)');
select ok(not has_column_privilege('authenticated', 'public.organization_invitations', 'token_hash', 'SELECT')
          and not has_column_privilege('authenticated', 'public.organization_invitations', 'signup_attempts', 'SELECT')
          and not has_column_privilege('anon', 'public.organization_invitations', 'email_status', 'SELECT'),
  'token hash and sign-up counters stay unreadable; anon reads nothing');

-- ══ Real pg_net wiring (only where pg_net and Vault exist, e.g. `supabase test db`) ══
-- Inside this transaction nothing is ever sent: pg_net's worker only sees committed requests.
-- Decided once, before this test adds its own Vault secrets (a database that already has them is
-- not touched).
create temp table pgnet_mode as
  select to_regclass('net.http_request_queue') is not null and to_regclass('vault.decrypted_secrets') is not null as enabled;
do $$
begin
  if (select enabled from pgnet_mode) then
    execute $q$update pg_temp.pgnet_mode set enabled = not exists (select 1 from vault.decrypted_secrets
      where name in ('handover_functions_url', 'invite_webhook_secret'))$q$;
  end if;
end $$;
create function pg_temp.has_pgnet() returns boolean language sql as $$ select enabled from pg_temp.pgnet_mode $$;
create function pg_temp.queued_request(p_invitation_id uuid) returns jsonb language plpgsql as $$
declare r jsonb;
begin
  execute $q$select jsonb_build_object('url', q.url, 'headers', q.headers, 'body', convert_from(q.body, 'UTF8')::jsonb)
             from net.http_request_queue q
             where convert_from(q.body, 'UTF8')::jsonb ->> 'invitation_id' = $1::text
             order by q.id desc limit 1$q$ into r using p_invitation_id;
  return r;
end $$;

do $$
begin
  if pg_temp.has_pgnet() then
    execute $q$select vault.create_secret('http://functions.test/functions/v1/', 'handover_functions_url')$q$;
    execute $q$select vault.create_secret('test-invite-webhook-secret-0123456789', 'invite_webhook_secret')$q$;
  end if;
end $$;

set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000015a01","role":"authenticated"}';
insert into vars select 'net', public.create_invitation('15a00000-0000-0000-0000-000000000000', 'net@invite.test', 'member');
reset role;

select case when pg_temp.has_pgnet() then
  is(pg_temp.v('net') ->> 'email_status', 'queued', 'with pg_net and the Vault secrets the email is queued')
  else skip('pg_net / Vault not installed in this database', 1) end;
select case when pg_temp.has_pgnet() then
  ok((select r ->> 'url' = 'http://functions.test/functions/v1/send-invitation-email'
             and r -> 'headers' ->> 'x-webhook-secret' = 'test-invite-webhook-secret-0123456789'
             and r -> 'body' ->> 'token' <> pg_temp.v('net') ->> 'token'
             and private.sha256_hex(r -> 'body' ->> 'token') = pg_temp.inbox_hash('net')
       from (select pg_temp.queued_request((pg_temp.v('net') ->> 'invitation_id')::uuid) as r) x),
     'pg_net request: send-invitation-email URL, the webhook secret header, the token only the inbox gets')
  else skip('pg_net / Vault not installed in this database', 1) end;
select case when pg_temp.has_pgnet() then
  is((select (r -> 'body') - 'invitation_id' - 'token' from (select pg_temp.queued_request((pg_temp.v('net') ->> 'invitation_id')::uuid) as r) x),
     '{}'::jsonb, 'the request body carries only invitation_id and token')
  else skip('pg_net / Vault not installed in this database', 1) end;

-- From here on the request is replaced by a stub that records what would be sent.
create temp table sent (invitation_id uuid, token text, at timestamptz default clock_timestamp());
grant all on sent to anon, authenticated, service_role;
-- The token of the last email sent for an invitation: what the invited person's link carries.
create function pg_temp.mailed(key text) returns text language sql as $$
  select token from sent where invitation_id = (select (v ->> 'invitation_id')::uuid from vars where k = key)
  order by at desc limit 1
$$;
grant execute on function pg_temp.mailed(text) to anon, authenticated, service_role;
create temp table stub_mode (mode text);
insert into stub_mode values ('queued');
grant all on stub_mode to anon, authenticated, service_role;
create or replace function private.invitation_email_request(p_invitation_id uuid, p_token text)
returns text language plpgsql security definer set search_path = '' as $$
declare m text := (select mode from pg_temp.stub_mode);
begin
  if m = 'raise' then raise exception 'simulated pg_net failure'; end if;
  if m = 'queued' then insert into pg_temp.sent (invitation_id, token) values (p_invitation_id, p_token); end if;
  return m;
end $$;

-- ══ create_invitation queues the email ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000015a01","role":"authenticated"}';
insert into vars select 'ivy', public.create_invitation('15a00000-0000-0000-0000-000000000000', '  Ivy@Invite.test ', 'manager');
reset role;

select is(pg_temp.v('ivy') ->> 'email_status', 'queued', 'create_invitation reports the email as queued');
select ok(pg_temp.v('ivy') ?& array['invitation_id', 'token', 'expires_at'], 'create_invitation still returns id, token and expiry');
select is((select count(*)::int from sent where invitation_id = (pg_temp.v('ivy') ->> 'invitation_id')::uuid), 1,
  'the email request was made exactly once');
select ok(pg_temp.mailed('ivy') <> pg_temp.v('ivy') ->> 'token'
          and private.sha256_hex(pg_temp.mailed('ivy')) = pg_temp.inbox_hash('ivy'),
  'the email carries its own token, which the inviter never sees');
select results_eq(
  $$select email_status, email_error, email_send_count, email_queued_at is not null, email_sent_at is null
    from pg_temp.inv('ivy')$$,
  $$values ('queued'::text, null::text, 1, true, true)$$,
  'the invitation records status queued, one send, the queue time');
select is((select count(*)::int from public.organization_invitations i
           where to_jsonb(i)::text like any (array['%' || (pg_temp.v('ivy') ->> 'token') || '%', '%' || pg_temp.mailed('ivy') || '%'])), 0,
  'the token is not stored in any invitation column');
select is((select count(*)::int from public.audit_logs a
           where coalesce(a.before::text, '') || coalesce(a.after::text, '')
             like any (array['%' || (pg_temp.v('ivy') ->> 'token') || '%', '%' || pg_temp.mailed('ivy') || '%'])), 0,
  'the token is not in the audit trail');

-- An email problem never fails the invitation.
update stub_mode set mode = 'not_configured';
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000015a01","role":"authenticated"}';
insert into vars select 'nc', public.create_invitation('15a00000-0000-0000-0000-000000000000', 'nc@invite.test');
reset role;
select is(pg_temp.v('nc') ->> 'email_status', 'not_configured', 'without the email wiring create_invitation reports not_configured');
select results_eq(
  $$select status::text, email_status, email_error from pg_temp.inv('nc')$$,
  $$values ('pending'::text, 'not_configured'::text, 'EMAIL_WEBHOOK_NOT_CONFIGURED'::text)$$,
  'the invitation is still created, pending, with the reason recorded');

update stub_mode set mode = 'raise';
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000015a01","role":"authenticated"}';
select lives_ok($$insert into vars select 'boom', public.create_invitation('15a00000-0000-0000-0000-000000000000', 'boom@invite.test')$$,
  'a failing email request does not fail create_invitation');
reset role;
select results_eq(
  $$select status::text, email_status, email_error from pg_temp.inv('boom')$$,
  $$values ('pending'::text, 'failed'::text, 'EMAIL_QUEUE_FAILED'::text)$$,
  'a failing email request is recorded as failed');
update stub_mode set mode = 'queued';

-- Managers can read nothing about invitations; admins see the delivery state.
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000015a02","role":"authenticated"}';
select is((select email_status from public.organization_invitations where id = (pg_temp.v('ivy') ->> 'invitation_id')::uuid),
  'queued', 'an admin reads the email status');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000015a03","role":"authenticated"}';
select is((select count(*)::int from public.organization_invitations), 0, 'a manager sees no invitations');
reset role;

-- ══ invitation_email_context / record_invitation_email (service role) ══
set local role service_role;
set local request.jwt.claims = '{"role":"service_role"}';
select is(
  public.invitation_email_context((pg_temp.v('ivy') ->> 'invitation_id')::uuid, pg_temp.mailed('ivy')) - 'expires_at',
  jsonb_build_object('invitation_id', pg_temp.v('ivy') ->> 'invitation_id', 'email', 'ivy@invite.test',
    'organization_name', 'Org <I> & Co', 'invited_by_name', 'Ann Owner', 'role', 'manager', 'send_count', 1),
  'invitation_email_context returns what the email needs (raw org name; the function escapes it)');
select throws_ok(
  format('select public.invitation_email_context(%L, %L)', pg_temp.v('ivy') ->> 'invitation_id', pg_temp.v('nc') ->> 'token'),
  'P0001', 'INVITATION_INVALID', 'another invitation''s token is refused');
select throws_ok(
  format('select public.invitation_email_context(%L, null)', pg_temp.v('ivy') ->> 'invitation_id'),
  'P0001', 'INVITATION_INVALID', 'a missing token is refused');

select lives_ok(format('select public.record_invitation_email(%L, ''failed'', ''RESEND_HTTP_422'', 1)', pg_temp.v('ivy') ->> 'invitation_id'),
  'record_invitation_email records a failure');
select results_eq($$select email_status, email_error, email_sent_at is null from pg_temp.inv('ivy')$$,
  $$values ('failed'::text, 'RESEND_HTTP_422'::text, true)$$, 'failure and its code are stored');
select lives_ok(format('select public.record_invitation_email(%L, ''sent'', null, 1)', pg_temp.v('ivy') ->> 'invitation_id'),
  'record_invitation_email records a delivery');
select results_eq($$select email_status, email_error, email_sent_at is not null from pg_temp.inv('ivy')$$,
  $$values ('sent'::text, null::text, true)$$, 'sent clears the error and stamps email_sent_at');
select lives_ok(format('select public.record_invitation_email(%L, ''failed'', ''LATE'', 7)', pg_temp.v('ivy') ->> 'invitation_id'),
  'an answer for another send is accepted but ignored');
select is((pg_temp.inv('ivy')).email_status, 'sent', 'a stale answer does not overwrite the current status');
select throws_ok(format('select public.record_invitation_email(%L, ''queued'')', pg_temp.v('ivy') ->> 'invitation_id'),
  'P0001', 'VALIDATION_FAILED', 'only sent, failed and not_configured can be recorded');
select throws_ok(format('select public.record_invitation_email(%L, ''failed'', %L)', pg_temp.v('ivy') ->> 'invitation_id', 'bad <html>'),
  'P0001', 'VALIDATION_FAILED', 'the error must be a code, not free text');
reset role;

-- ══ resend_invitation ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000015a03","role":"authenticated"}';
select throws_ok(format('select public.resend_invitation(%L)', pg_temp.v('ivy') ->> 'invitation_id'),
  'P0001', 'NOT_AUTHORIZED', 'a manager cannot resend');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000015a04","role":"authenticated"}';
select throws_ok(format('select public.resend_invitation(%L)', pg_temp.v('ivy') ->> 'invitation_id'),
  'P0001', 'NOT_AUTHORIZED', 'another organization''s owner cannot resend');
select throws_ok($$select public.resend_invitation('15ffffff-0000-0000-0000-000000000000')$$,
  'P0001', 'NOT_AUTHORIZED', 'an unknown invitation looks like a foreign one');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000015a02","role":"authenticated"}';
select throws_ok(format('select public.resend_invitation(%L)', pg_temp.v('ivy') ->> 'invitation_id'),
  'P0001', 'RATE_LIMITED', 'resending within a minute of the last send is refused');
reset role;

update public.organization_invitations set email_queued_at = now() - interval '61 seconds', expires_at = now() + interval '1 day'
where id = (pg_temp.v('ivy') ->> 'invitation_id')::uuid;

set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000015a02","role":"authenticated"}';
insert into vars select 'ivy2', public.resend_invitation((pg_temp.v('ivy') ->> 'invitation_id')::uuid);
reset role;
select is(pg_temp.v('ivy2') ->> 'invitation_id', pg_temp.v('ivy') ->> 'invitation_id', 'resend keeps the invitation');
select isnt(pg_temp.v('ivy2') ->> 'token', pg_temp.v('ivy') ->> 'token', 'resend issues a new token');
select ok((pg_temp.v('ivy2') ->> 'expires_at')::timestamptz > now() + interval '6 days', 'resend gives a fresh 7-day expiry');
select results_eq($$select email_status, email_send_count, status::text from pg_temp.inv('ivy')$$,
  $$values ('queued'::text, 2, 'pending'::text)$$, 'the resend is queued as the second send');
select is(pg_temp.inbox_hash('ivy'), private.sha256_hex(pg_temp.mailed('ivy')), 'a new token is emailed too');
select is((pg_temp.inv('ivy')).token_hash, private.sha256_hex(pg_temp.v('ivy2') ->> 'token'), 'only the new token''s hash is stored');
select is((select count(*)::int from public.audit_logs where action = 'rpc:resend_invitation'
           and entity_id = (pg_temp.v('ivy') ->> 'invitation_id')::uuid
           and actor_user_id = '00000000-0000-0000-0000-000000015a02'), 1, 'the resend is audited with its actor');

set local role anon;
set local request.jwt.claims = '{"role":"anon"}';
select is(public.invitation_public_preview(pg_temp.v('ivy') ->> 'token'), '{"status":"invalid"}'::jsonb,
  'the old link stops working after a resend');
reset role;

-- Expired pending invitations can be resent.
update public.organization_invitations set expires_at = now() - interval '1 hour', email_queued_at = now() - interval '2 days'
where id = (pg_temp.v('nc') ->> 'invitation_id')::uuid;
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000015a01","role":"authenticated"}';
insert into vars select 'nc2', public.resend_invitation((pg_temp.v('nc') ->> 'invitation_id')::uuid);
reset role;
select ok((pg_temp.inv('nc')).expires_at > now() + interval '6 days' and (pg_temp.inv('nc')).email_status = 'queued',
  'an expired pending invitation is resent with a fresh expiry');

-- Revoked invitations cannot be resent.
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000015a01","role":"authenticated"}';
select lives_ok(format('select public.revoke_invitation(%L)', pg_temp.v('boom') ->> 'invitation_id'), 'revoke an invitation');
select throws_ok(format('select public.resend_invitation(%L)', pg_temp.v('boom') ->> 'invitation_id'),
  'P0001', 'INVITATION_INVALID', 'a revoked invitation cannot be resent');
reset role;

-- ══ invitation_public_preview (anon) ══
set local role anon;
set local request.jwt.claims = '{"role":"anon"}';
select is(public.invitation_public_preview(pg_temp.v('ivy2') ->> 'token') - 'expires_at',
  '{"status":"pending","organization_name":"Org <I> & Co","invited_by_name":"Ann Owner","role":"manager","email_masked":"i•••@invite.test","email_confirmation_required":true}'::jsonb,
  'anon preview: status, organization, inviter, role and the masked address');
select ok(not (public.invitation_public_preview(pg_temp.v('ivy2') ->> 'token') ? 'email'), 'the full address is never returned to anon');
select ok((public.invitation_public_preview(pg_temp.v('ivy2') ->> 'token') ->> 'expires_at')::timestamptz > now(), 'the expiry is returned');
select is(public.invitation_public_preview('x'), '{"status":"invalid"}'::jsonb, 'a malformed token is invalid');
select is(public.invitation_public_preview(null), '{"status":"invalid"}'::jsonb, 'no token is invalid');
select is(public.invitation_public_preview('AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA'), '{"status":"invalid"}'::jsonb,
  'an unknown well-formed token answers exactly like a malformed one');
select is(public.invitation_public_preview(pg_temp.v('boom') ->> 'token'), '{"status":"revoked"}'::jsonb,
  'a revoked invitation reports only its status');
reset role;
update public.organization_invitations set expires_at = now() - interval '1 minute' where id = (pg_temp.v('net') ->> 'invitation_id')::uuid;
set local role anon;
set local request.jwt.claims = '{"role":"anon"}';
select is(public.invitation_public_preview(pg_temp.v('net') ->> 'token'), '{"status":"expired"}'::jsonb,
  'an expired invitation reports only its status');
reset role;
select is(private.mask_email('j@x.io'), 'j•••@x.io', 'mask_email keeps the first character and the domain');
select is(private.mask_email('@x.io'), null, 'mask_email refuses an address without a local part');

-- ══ invitation_signup_check (service role) ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000015a01","role":"authenticated"}';
insert into vars select 'eve', public.create_invitation('15a00000-0000-0000-0000-000000000000', 'eve@invite.test', 'member');
reset role;

set local role service_role;
set local request.jwt.claims = '{"role":"service_role"}';
select is(public.invitation_signup_check(pg_temp.mailed('ivy2')) - 'invitation_id' - 'organization_id',
  '{"email":"ivy@invite.test","existing_user_id":null}'::jsonb, 'signup check: no account for the invited address yet');
select is(public.invitation_signup_check(pg_temp.mailed('eve')) ->> 'existing_user_id',
  '00000000-0000-0000-0000-000000015a05', 'signup check finds an existing account case-insensitively');
select throws_ok($$select public.invitation_signup_check('AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA')$$, 'P0001', 'INVITATION_INVALID',
  'signup check refuses an unknown token');
select throws_ok(format('select public.invitation_signup_check(%L)', pg_temp.mailed('boom')), 'P0001', 'INVITATION_INVALID',
  'signup check refuses a revoked invitation');
select throws_ok(format('select public.invitation_signup_check(%L)', pg_temp.v('net') ->> 'token'), 'P0001', 'INVITATION_EXPIRED',
  'signup check refuses an expired invitation');
select is((pg_temp.inv('ivy')).signup_attempts, 1, 'each check counts as an attempt');
reset role;
update public.organization_invitations set signup_attempts = 10, signup_window_start = now() - interval '10 minutes'
where id = (pg_temp.v('ivy') ->> 'invitation_id')::uuid;
set local role service_role;
set local request.jwt.claims = '{"role":"service_role"}';
select throws_ok(format('select public.invitation_signup_check(%L)', pg_temp.mailed('ivy2')), 'P0001', 'RATE_LIMITED',
  'the 11th attempt within an hour is refused');
reset role;
update public.organization_invitations set signup_window_start = now() - interval '61 minutes'
where id = (pg_temp.v('ivy') ->> 'invitation_id')::uuid;
set local role service_role;
set local request.jwt.claims = '{"role":"service_role"}';
select lives_ok(format('select public.invitation_signup_check(%L)', pg_temp.mailed('ivy2')),
  'a new hour starts a new window');
select is((pg_temp.inv('ivy')).signup_attempts, 1, 'the counter restarts with the new window');
reset role;

-- ══ accept_invitation_for_user (service role) ══
-- accept-invitation-signup creates the auth user first (the profile comes from the auth trigger).
insert into auth.users (id, email, raw_user_meta_data, email_confirmed_at) values
  ('00000000-0000-0000-0000-000000015a06', 'ivy@invite.test', '{"full_name":"Ivy Invitee"}', now());
select is((select full_name from public.profiles where id = '00000000-0000-0000-0000-000000015a06'), 'Ivy Invitee',
  'the new account gets its profile from the auth trigger');

set local role service_role;
set local request.jwt.claims = '{"role":"service_role"}';
select throws_ok(format('select public.accept_invitation_for_user(%L, null)', pg_temp.v('ivy2') ->> 'token'),
  'P0001', 'VALIDATION_FAILED', 'a user id is required');
select throws_ok(format('select public.accept_invitation_for_user(%L, %L)', pg_temp.v('ivy2') ->> 'token', '00000000-0000-0000-0000-000000015a05'),
  'P0001', 'INVITATION_EMAIL_MISMATCH', 'the invitation cannot be accepted for another address''s account');
select throws_ok(format('select public.accept_invitation_for_user(%L, %L)', pg_temp.v('ivy') ->> 'token', '00000000-0000-0000-0000-000000015a06'),
  'P0001', 'INVITATION_INVALID', 'the token replaced by a resend is refused');
insert into vars select 'ivy_joined', public.accept_invitation_for_user(pg_temp.mailed('ivy2'), '00000000-0000-0000-0000-000000015a06');
reset role;
select is(pg_temp.v('ivy_joined') ->> 'organization_id', '15a00000-0000-0000-0000-000000000000', 'accept_invitation_for_user returns the organization');
select results_eq(
  $$select user_id, role::text, status::text from public.organization_members where id = (pg_temp.v('ivy_joined') ->> 'member_id')::uuid$$,
  $$values ('00000000-0000-0000-0000-000000015a06'::uuid, 'manager'::text, 'active'::text)$$,
  'the new account is an active member with the invited role');
select is((pg_temp.inv('ivy')).status::text, 'accepted', 'the invitation is accepted');
select is((select actor_user_id from public.audit_logs where action = 'rpc:accept_invitation'
           and entity_id = (pg_temp.v('ivy') ->> 'invitation_id')::uuid),
  '00000000-0000-0000-0000-000000015a06'::uuid, 'the acceptance is audited as the new user');
set local role service_role;
set local request.jwt.claims = '{"role":"service_role"}';
select throws_ok(format('select public.accept_invitation_for_user(%L, %L)', pg_temp.v('ivy2') ->> 'token', '00000000-0000-0000-0000-000000015a06'),
  'P0001', 'INVITATION_INVALID', 'an accepted invitation cannot be accepted again');
select throws_ok(format('select public.invitation_signup_check(%L)', pg_temp.mailed('ivy2')), 'P0001', 'INVITATION_INVALID',
  'an accepted invitation cannot be used to sign up');
reset role;
set local role anon;
set local request.jwt.claims = '{"role":"anon"}';
select is(public.invitation_public_preview(pg_temp.v('ivy2') ->> 'token'), '{"status":"accepted"}'::jsonb,
  'an accepted invitation reports only its status');
reset role;

-- The signed-in path is unchanged: Eve accepts her own invitation.
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000015a05","role":"authenticated"}';
select lives_ok(format('select public.accept_invitation(%L)', pg_temp.v('eve') ->> 'token'), 'accept_invitation still works for a signed-in invitee');
select is(public.invitation_public_preview(pg_temp.v('eve') ->> 'token') ->> 'status', 'accepted', 'and the preview then says accepted');
reset role;

-- ══ No new grants leak to anon ══
select ok(not has_table_privilege('anon', 'public.organization_invitations', 'SELECT')
          and not has_any_column_privilege('anon', 'public.organization_invitations', 'SELECT'),
  'anon still cannot read invitations');

select * from finish();
rollback;
