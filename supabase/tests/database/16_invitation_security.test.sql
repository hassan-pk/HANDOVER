-- What an invitation proves, who may send one, and what ends it (20270101000001_invitation_security.sql),
-- and the time zone guard (20270101000002_custody_and_timezone.sql).
begin;
create extension if not exists pgtap with schema extensions;
select plan(59);

-- ── Fixture ──
-- Org S: Olga owner, Adam and Ada admins, Max manager, Mia member. Victor is invited and has no account;
-- Una registered with her address but never confirmed it.
insert into auth.users (id, email, raw_user_meta_data, email_confirmed_at) values
  ('00000000-0000-0000-0000-000000016a01', 'olga@sec.test',  '{"full_name":"Olga Owner"}', now()),
  ('00000000-0000-0000-0000-000000016a02', 'adam@sec.test',  '{"full_name":"Adam Admin"}', now()),
  ('00000000-0000-0000-0000-000000016a03', 'ada@sec.test',   '{"full_name":"Ada Admin"}', now()),
  ('00000000-0000-0000-0000-000000016a04', 'max@sec.test',   '{"full_name":"Max Manager"}', now()),
  ('00000000-0000-0000-0000-000000016a05', 'una@sec.test',   '{"full_name":"Una Unconfirmed"}', null),
  ('00000000-0000-0000-0000-000000016a06', 'mia@sec.test',   '{"full_name":"Mia Member"}', now());
insert into public.organizations (id, name, created_by) values
  ('16a00000-0000-0000-0000-000000000000', 'Org S', '00000000-0000-0000-0000-000000016a01');
insert into public.organization_members (id, organization_id, user_id, role, status) values
  ('16e00000-0000-0000-0000-000000000001', '16a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000016a01', 'owner', 'active'),
  ('16e00000-0000-0000-0000-000000000002', '16a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000016a02', 'admin', 'active'),
  ('16e00000-0000-0000-0000-000000000003', '16a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000016a03', 'admin', 'active'),
  ('16e00000-0000-0000-0000-000000000004', '16a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000016a04', 'manager', 'active'),
  ('16e00000-0000-0000-0000-000000000006', '16a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000016a06', 'member', 'active');
insert into public.subscriptions (organization_id, tier, status) values
  ('16a00000-0000-0000-0000-000000000000', 'business', 'active');

create temp table vars (k text primary key, v jsonb);
-- Stands in for pg_net: what would be emailed.
create temp table sent (invitation_id uuid, token text, at timestamptz default clock_timestamp());
grant all on vars, sent to anon, authenticated, service_role;
create or replace function private.invitation_email_request(p_invitation_id uuid, p_token text)
returns text language plpgsql security definer set search_path = '' as $$
begin
  insert into pg_temp.sent (invitation_id, token) values (p_invitation_id, p_token);
  return 'queued';
end $$;

create function pg_temp.act_as(who text) returns void language plpgsql security definer as $$
begin
  perform set_config('request.jwt.claims', jsonb_build_object('role', 'authenticated', 'sub',
    (select id from auth.users where email = who || '@sec.test'))::text, true);
end $$;
create function pg_temp.id(key text) returns uuid language sql as $$ select (v ->> 'invitation_id')::uuid from vars where k = key $$;
create function pg_temp.link(key text) returns text language sql as $$ select v ->> 'token' from vars where k = key $$;
create function pg_temp.mailed(key text) returns text language sql as $$
  select token from sent where invitation_id = pg_temp.id(key) order by at desc limit 1 $$;
create function pg_temp.status(key text) returns text language sql security definer as $$
  select status::text from public.organization_invitations where id = pg_temp.id(key) $$;
grant execute on function pg_temp.act_as(text), pg_temp.id(text), pg_temp.link(text), pg_temp.mailed(text), pg_temp.status(text)
  to anon, authenticated, service_role;
create function pg_temp.invite(key text, who text, invited_role public.member_role) returns void language plpgsql as $$
begin
  perform pg_temp.act_as(who);
  insert into vars values (key, public.create_invitation('16a00000-0000-0000-0000-000000000000', key || '@sec.test', invited_role));
end $$;

-- ══ 1. Only what reached the inbox proves the inbox ══
select pg_temp.invite('victor', 'olga', 'member');
select isnt(pg_temp.link('victor'), pg_temp.mailed('victor'), 'the inviter and the inbox get different tokens');
select is((select count(*)::int from vars where k = 'victor' and v::text like '%' || pg_temp.mailed('victor') || '%'), 0,
  'the emailed token is nowhere in what the inviter receives');
select is((select (i.token_hash = private.sha256_hex(pg_temp.link('victor')))
               and (t.token_hash = private.sha256_hex(pg_temp.mailed('victor')))
           from public.organization_invitations i join private.invitation_inbox_tokens t on t.invitation_id = i.id where i.id = pg_temp.id('victor')), true, 'both are stored as hashes');
select ok(bool_and(not has_table_privilege(r, 'private.invitation_inbox_tokens', 'SELECT')), 'no API role can read the inbox tokens'' hashes')
from unnest(array['anon', 'authenticated', 'service_role']) r;
select is((select count(*)::int from public.audit_logs a where a.entity_id = pg_temp.id('victor')
             and concat(a.before, a.after) like any (array['%' || private.sha256_hex(pg_temp.link('victor')) || '%',
                                                           '%' || private.sha256_hex(pg_temp.mailed('victor')) || '%'])), 0,
  'neither hash is copied into the audit trail');

select ok(not has_function_privilege(r, 'public.invitation_signup_context(text)', 'EXECUTE'), r || ' cannot call invitation_signup_context')
from unnest(array['anon', 'authenticated']) r;
select ok(has_function_privilege('service_role', 'public.invitation_signup_context(text)', 'EXECUTE'), 'the Edge Function can');
select ok(bool_and(not has_function_privilege(r, f, 'EXECUTE')), 'the private helpers are closed to clients')
from unnest(array['private.invitation_by_token(text)', 'private.proves_inbox(uuid, text)',
  'private.can_grant_by_invitation(public.member_role, public.member_status, public.member_role)',
  'private.revoke_unbacked_invitations()', 'private.organizations_check_timezone()']) f,
  unnest(array['anon', 'authenticated', 'service_role']) r;

set local role service_role;
select is(public.invitation_signup_context(pg_temp.mailed('victor')) -> 'proves_inbox', 'true', 'the emailed token proves the inbox');
select is(public.invitation_signup_context(pg_temp.link('victor')) -> 'proves_inbox', 'false', 'the inviter''s copy does not');
select throws_ok(format('select public.invitation_signup_check(%L)', pg_temp.link('victor')), 'P0001', 'INVITATION_INVALID',
  'a sign-up function deployed before this change gets nothing for a copied link');
select is(public.invitation_signup_check(pg_temp.mailed('victor')) ->> 'email', 'victor@sec.test',
  'and still works for an emailed one');
select is(public.invitation_signup_check(pg_temp.mailed('victor')) ? 'proves_inbox', false, 'with the answer it knows');
select throws_ok($$select public.invitation_signup_context(null)$$, 'P0001', 'INVITATION_INVALID', 'no token, no invitation');
select throws_ok(format('select public.invitation_email_context(%L, %L)', pg_temp.id('victor'), pg_temp.link('victor')),
  'P0001', 'INVITATION_INVALID', 'the copied link''s token is never emailed');
reset role;

-- Both links open the invitation; the preview says which one needs the address confirmed.
set local role anon;
select is(public.invitation_public_preview(pg_temp.link('victor')) ->> 'status', 'pending', 'a copied link is still an invitation');
select is(public.invitation_public_preview(pg_temp.link('victor')) -> 'email_confirmation_required', 'true', 'it asks for confirmation');
select is(public.invitation_public_preview(pg_temp.mailed('victor')) -> 'email_confirmation_required', 'false', 'the emailed link does not');
reset role;

-- The attack itself, with the account the inviter registered in Victor's name (never confirmed).
insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-000000016a07', 'victor@sec.test', '{"full_name":"Not Victor"}');
set local role authenticated;
select pg_temp.act_as('victor');
select throws_ok(format('select public.accept_invitation(%L)', pg_temp.link('victor')), 'P0001', 'NOT_AUTHORIZED',
  'an account that never confirmed the address cannot join with the link');
select throws_ok(format('select public.accept_invitation(%L)', pg_temp.mailed('victor')), 'P0001', 'NOT_AUTHORIZED',
  'nor with the emailed one: the sign-up function confirms first');
reset role;
select is(pg_temp.status('victor'), 'pending', 'the invitation is untouched');
update auth.users set email_confirmed_at = now() where email = 'victor@sec.test';
set local role authenticated;
select pg_temp.act_as('victor');
select lives_ok(format('select public.accept_invitation(%L)', pg_temp.link('victor')), 'once the address is confirmed the copied link joins');
reset role;
select is(pg_temp.status('victor'), 'accepted', 'and is used up');
set local role anon;
select is(public.invitation_public_preview(pg_temp.mailed('victor')), '{"status":"accepted"}'::jsonb, 'together with the emailed one');
reset role;

-- Una's old, unconfirmed account does not open the copied link either.
select pg_temp.invite('una', 'olga', 'member');
set local role authenticated;
select pg_temp.act_as('una');
select throws_ok(format('select public.accept_invitation(%L)', pg_temp.link('una')), 'P0001', 'NOT_AUTHORIZED', 'unconfirmed: refused');
select pg_temp.act_as('max');
select throws_ok(format('select public.accept_invitation(%L)', pg_temp.link('una')), 'P0001', 'INVITATION_EMAIL_MISMATCH',
  'another confirmed account cannot use it');
reset role;

-- Invitations from before the two tokens: whatever link exists, the inviter had it too.
delete from private.invitation_inbox_tokens where invitation_id = pg_temp.id('una');
set local role service_role;
select is(public.invitation_signup_context(pg_temp.link('una')) -> 'proves_inbox', 'false', 'an older invitation proves nothing');
reset role;
set local role anon;
select is(public.invitation_public_preview(pg_temp.link('una')) -> 'email_confirmation_required', 'true', 'but its link still works');
reset role;
update public.organization_invitations set email_queued_at = now() - interval '2 minutes' where id = pg_temp.id('una');
select pg_temp.act_as('olga');
insert into vars select 'una2', public.resend_invitation(pg_temp.id('una'));
select ok(pg_temp.link('una2') <> pg_temp.mailed('una2'), 'a resend gives both tokens, again different ones');
set local role service_role;
select is(public.invitation_signup_context(pg_temp.mailed('una2')) -> 'proves_inbox', 'true', 'and the emailed one proves the inbox');
select throws_ok(format('select public.invitation_signup_context(%L)', pg_temp.link('una')), 'P0001', 'INVITATION_INVALID',
  'the link from before the resend is dead');
reset role;

-- ══ 2. Only the owner invites admins ══
set local role authenticated;
select pg_temp.act_as('adam');
select throws_ok($$select public.create_invitation('16a00000-0000-0000-0000-000000000000', 'friend@sec.test', 'admin')$$,
  'P0001', 'NOT_AUTHORIZED', 'an admin cannot invite an admin');
select lives_ok($$select public.create_invitation('16a00000-0000-0000-0000-000000000000', 'friend@sec.test', 'manager')$$,
  'an admin can invite a manager');
reset role;
select pg_temp.invite('boss', 'olga', 'admin');
select is(pg_temp.status('boss'), 'pending', 'the owner can invite an admin');
update public.organization_invitations set email_queued_at = now() - interval '2 minutes' where id = pg_temp.id('boss');
set local role authenticated;
select pg_temp.act_as('adam');
select throws_ok(format('select public.resend_invitation(%L)', pg_temp.id('boss')), 'P0001', 'NOT_AUTHORIZED',
  'an admin cannot resend it (and so get a new link to it)');
select pg_temp.act_as('olga');
select lives_ok(format('select public.resend_invitation(%L)', pg_temp.id('boss')), 'the owner can');
reset role;

-- An admin invitation by an admin that is already in the table does not work when accepted.
insert into auth.users (id, email, email_confirmed_at) values ('00000000-0000-0000-0000-000000016a08', 'forged@sec.test', now());
insert into public.organization_invitations (organization_id, email, role, token_hash, invited_by) values
  ('16a00000-0000-0000-0000-000000000000', 'forged@sec.test', 'admin', private.sha256_hex('forged-token-0123456789'), '16e00000-0000-0000-0000-000000000002');
set local role authenticated;
select pg_temp.act_as('forged');
select throws_ok($$select public.accept_invitation('forged-token-0123456789')$$, 'P0001', 'INVITATION_INVALID',
  'accepting checks that the inviter may grant the role');
reset role;
delete from public.organization_invitations where email = 'forged@sec.test';

-- ══ 3. Invitations end with their inviter's right ══
select pg_temp.invite('by_adam', 'adam', 'member');
select pg_temp.invite('by_ada', 'ada', 'member');
select pg_temp.invite('by_olga', 'olga', 'member');
select pg_temp.act_as('olga');
select public.set_member_status('16e00000-0000-0000-0000-000000000002', 'suspended');
select is(pg_temp.status('by_adam'), 'revoked', 'suspending the inviter revokes the invitation');
select is(pg_temp.status('by_ada') || pg_temp.status('by_olga'), 'pendingpending', 'other people''s invitations stay');
select public.set_member_status('16e00000-0000-0000-0000-000000000002', 'active');
select is(pg_temp.status('by_adam'), 'revoked', 'reactivation does not bring it back');
select is((select count(*)::int from public.audit_logs where entity_id = pg_temp.id('by_adam') and action = 'update'
             and after ->> 'status' = 'revoked' and actor_user_id = '00000000-0000-0000-0000-000000016a01'), 1,
  'the revocation is in the audit trail');

select pg_temp.invite('by_adam2', 'adam', 'manager');
select pg_temp.act_as('olga');
select public.update_member('16e00000-0000-0000-0000-000000000002', p_job_title => 'Lead');
select is(pg_temp.status('by_adam2'), 'pending', 'editing something else about the inviter changes nothing');
select public.update_member('16e00000-0000-0000-0000-000000000002', p_role => 'manager');
select is(pg_temp.status('by_adam2'), 'revoked', 'demoting the inviter revokes the invitation');
set local role anon;
select is(public.invitation_public_preview(pg_temp.link('by_adam2')), '{"status":"revoked"}'::jsonb, 'its link says so');
reset role;
set local role service_role;
select throws_ok(format('select public.invitation_signup_context(%L)', pg_temp.mailed('by_adam2')), 'P0001', 'INVITATION_INVALID',
  'and it creates no account');
reset role;

select pg_temp.act_as('ada');
select public.leave_organization('16a00000-0000-0000-0000-000000000000');
select is(pg_temp.status('by_ada'), 'revoked', 'an inviter who leaves takes the invitation along');

-- An owner who becomes an admin keeps what an admin may send.
select pg_temp.invite('olga_admin', 'olga', 'admin');
select pg_temp.act_as('olga');
select public.transfer_ownership('16a00000-0000-0000-0000-000000000000', '16e00000-0000-0000-0000-000000000004');
select is(pg_temp.status('olga_admin'), 'revoked', 'after the transfer the former owner''s admin invitation is revoked');
select is(pg_temp.status('boss'), 'revoked', 'every one of them');
select is(pg_temp.status('by_olga'), 'pending', 'the member invitation stays');

-- The check when accepting does not rely on the trigger.
alter table public.organization_members disable trigger organization_members_revoke_invitations;
update public.organization_members set status = 'removed' where id = '16e00000-0000-0000-0000-000000000001';
alter table public.organization_members enable trigger organization_members_revoke_invitations;
insert into auth.users (id, email, email_confirmed_at) values ('00000000-0000-0000-0000-000000016a09', 'by_olga@sec.test', now());
set local role authenticated;
select pg_temp.act_as('by_olga');
select throws_ok(format('select public.accept_invitation(%L)', pg_temp.link('by_olga')), 'P0001', 'INVITATION_INVALID',
  'an invitation of someone who has gone is refused');
reset role;
select is((select count(*)::int from public.organization_members m join public.profiles p on p.id = m.user_id
           where p.email = 'by_olga@sec.test'), 0, 'nobody joined');

-- ══ 4. The time zone ══
select is(public.create_organization('Zone', 'Europe/Berlin') is not null, true, 'create_organization accepts a real zone')
from pg_temp.act_as('max');
set local role authenticated;
select pg_temp.act_as('max');
select throws_ok($$update public.organizations set timezone = 'Mars/Base' where id = '16a00000-0000-0000-0000-000000000000'$$,
  'P0001', 'VALIDATION_FAILED', 'an owner cannot store an unknown time zone');
select throws_ok($$update public.organizations set timezone = '' where id = '16a00000-0000-0000-0000-000000000000'$$,
  'P0001', 'VALIDATION_FAILED', 'nor an empty one');
select lives_ok($$update public.organizations set timezone = 'Asia/Kolkata' where id = '16a00000-0000-0000-0000-000000000000'$$,
  'a real one is stored');
select is((select timezone from public.organizations where id = '16a00000-0000-0000-0000-000000000000'), 'Asia/Kolkata', 'and read back');
reset role;
select throws_ok($$insert into public.organizations (name, timezone, created_by) values ('X', 'Nowhere', '00000000-0000-0000-0000-000000016a01')$$,
  'P0001', 'VALIDATION_FAILED', 'inserting is checked too');
-- A zone Postgres understands without listing it must not block the other settings.
alter table public.organizations disable trigger organizations_check_timezone;
update public.organizations set timezone = 'UTC+3' where id = '16a00000-0000-0000-0000-000000000000';
alter table public.organizations enable trigger organizations_check_timezone;
set local role authenticated;
select lives_ok($$update public.organizations set name = 'Org S2', timezone = 'UTC+3' where id = '16a00000-0000-0000-0000-000000000000'$$,
  'saving the settings with an unchanged, unusual zone works');
reset role;

select * from finish();
rollback;
