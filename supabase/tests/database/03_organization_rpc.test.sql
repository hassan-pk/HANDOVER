-- M1: organization setup and invitation RPCs.
begin;
create extension if not exists pgtap with schema extensions;
select plan(67);

-- Values carried between steps (tokens, ids). Temporary, readable by the test roles.
create temp table vars (k text primary key, v jsonb);
grant all on vars to authenticated, anon;

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-0000000001a1', 'alice@example.com', '{"full_name":"Alice Owner"}'),
  ('00000000-0000-0000-0000-0000000001b2', 'Bob@Example.com',   '{"full_name":"Bob Member"}'),
  ('00000000-0000-0000-0000-0000000001c3', 'carol@example.com', '{"full_name":"Carol"}'),
  ('00000000-0000-0000-0000-0000000001d4', 'dave@example.com',  '{"full_name":"Dave"}'),
  ('00000000-0000-0000-0000-0000000001e5', 'erin@example.com',  '{"full_name":"Erin"}'),
  ('00000000-0000-0000-0000-0000000001f6', 'zed@example.com',   '{"full_name":"Zed Other"}');
-- Everybody here has confirmed their address (16_invitation_security tests those who have not).
update auth.users set email_confirmed_at = now();

-- Another organization (owned by Zed) for cross-tenant checks.
insert into public.organizations (id, name, created_by)
  values ('0f000000-0000-0000-0000-000000000000', 'Other Org', '00000000-0000-0000-0000-0000000001f6');
insert into public.organization_members (organization_id, user_id, role)
  values ('0f000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000001f6', 'owner');
insert into public.subscriptions (organization_id) values ('0f000000-0000-0000-0000-000000000000');
insert into public.departments (id, organization_id, name)
  values ('0d000000-0000-0000-0000-0000000000ff', '0f000000-0000-0000-0000-000000000000', 'Foreign Dept');

-- ══ Anonymous callers cannot execute any RPC ══
select ok(not has_function_privilege('anon', 'public.create_organization(text, text, text[])', 'EXECUTE'),
  'anon cannot execute create_organization');
select ok(not has_function_privilege('anon', 'public.create_invitation(uuid, text, public.member_role, uuid)', 'EXECUTE'),
  'anon cannot execute create_invitation');
select ok(not has_function_privilege('anon', 'public.invitation_preview(text)', 'EXECUTE'),
  'anon cannot execute invitation_preview');
select ok(not has_function_privilege('anon', 'public.accept_invitation(text)', 'EXECUTE'),
  'anon cannot execute accept_invitation');
select ok(not has_function_privilege('anon', 'public.revoke_invitation(uuid)', 'EXECUTE'),
  'anon cannot execute revoke_invitation');

set local role anon;
set local request.jwt.claims = '{"role":"anon"}';
select throws_ok($$select public.create_organization('Anon Org')$$, '42501', null,
  'anon call to create_organization is refused');
select throws_ok($$select public.accept_invitation('x')$$, '42501', null,
  'anon call to accept_invitation is refused');

-- Authenticated role without a user id.
set local role authenticated;
set local request.jwt.claims = '{"role":"authenticated"}';
select throws_ok($$select public.create_organization('No User Org')$$, 'P0001', 'NOT_AUTHORIZED',
  'caller without a user id cannot create an organization');

-- ══ create_organization (as Alice) ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000001a1","role":"authenticated"}';

select throws_ok($$select public.create_organization('   ')$$, 'P0001', 'VALIDATION_FAILED', 'blank name is rejected');
select throws_ok($$select public.create_organization(repeat('x', 121))$$, 'P0001', 'VALIDATION_FAILED',
  'name over 120 characters is rejected');
select throws_ok($$select public.create_organization('Acme', 'Mars/Olympus')$$, 'P0001', 'VALIDATION_FAILED',
  'unknown time zone is rejected');

insert into vars select 'org', public.create_organization('  Acme Ltd  ', 'Europe/London',
  array['Ops', ' ops ', '', '  ', null, 'IT ']);
select ok((select v ? 'organization_id' and v ? 'member_id' from vars where k = 'org'),
  'create_organization returns organization_id and member_id');

reset role;
select results_eq(
  $$select name, timezone, created_by from public.organizations where id = (select (v->>'organization_id')::uuid from vars where k = 'org')$$,
  $$values ('Acme Ltd'::text, 'Europe/London'::text, '00000000-0000-0000-0000-0000000001a1'::uuid)$$,
  'organization is created with trimmed name, time zone and creator');
select results_eq(
  $$select id, user_id, role::text, status::text from public.organization_members
    where organization_id = (select (v->>'organization_id')::uuid from vars where k = 'org')$$,
  $$select (v->>'member_id')::uuid, '00000000-0000-0000-0000-0000000001a1'::uuid, 'owner', 'active' from vars where k = 'org'$$,
  'creator becomes the active owner');
select results_eq(
  $$select tier::text, status::text from public.subscriptions
    where organization_id = (select (v->>'organization_id')::uuid from vars where k = 'org')$$,
  $$values ('free', 'active')$$,
  'a free, active subscription is created');
select results_eq(
  $$select name from public.departments
    where organization_id = (select (v->>'organization_id')::uuid from vars where k = 'org') order by name$$,
  $$values ('IT'), ('Ops')$$,
  'departments are trimmed, blanks dropped and duplicates collapsed');
select results_eq(
  $$select name from public.locations where organization_id = (select (v->>'organization_id')::uuid from vars where k = 'org')$$,
  $$values ('Main office')$$,
  'a default location "Main office" is created');
select is(
  (select count(*)::int from public.audit_logs
   where action = 'rpc:create_organization'
     and organization_id = (select (v->>'organization_id')::uuid from vars where k = 'org')
     and actor_user_id = '00000000-0000-0000-0000-0000000001a1'),
  1, 'create_organization is recorded in the audit trail');

insert into vars select 'org_id', to_jsonb((v->>'organization_id')) from vars where k = 'org';
insert into vars
  select 'dept_it', to_jsonb(id::text) from public.departments
  where organization_id = (select (v->>'organization_id')::uuid from vars where k = 'org') and name = 'IT';
insert into public.departments (organization_id, name, archived_at)
  select (v->>'organization_id')::uuid, 'Old Dept', now() from vars where k = 'org';

-- Fixture: Erin is a removed former member of Acme.
insert into public.organization_members (organization_id, user_id, role, status)
  select (v->>'organization_id')::uuid, '00000000-0000-0000-0000-0000000001e5', 'member', 'removed' from vars where k = 'org';
insert into vars select 'erin_member', to_jsonb(id::text) from public.organization_members
  where user_id = '00000000-0000-0000-0000-0000000001e5';

-- ══ create_invitation ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000001a1","role":"authenticated"}';

select throws_ok(
  $$select public.create_invitation((select (v#>>'{}')::uuid from vars where k = 'org_id'), 'x@example.com', 'owner')$$,
  'P0001', 'VALIDATION_FAILED', 'cannot invite as owner');
select throws_ok(
  $$select public.create_invitation((select (v#>>'{}')::uuid from vars where k = 'org_id'), 'not-an-email')$$,
  'P0001', 'VALIDATION_FAILED', 'malformed email is rejected');
select throws_ok(
  $$select public.create_invitation((select (v#>>'{}')::uuid from vars where k = 'org_id'), 'x@example.com', 'member',
    '0d000000-0000-0000-0000-0000000000ff')$$,
  'P0001', 'VALIDATION_FAILED', 'department of another organization is rejected');
select throws_ok(
  $$select public.create_invitation((select (v#>>'{}')::uuid from vars where k = 'org_id'), 'x@example.com', 'member',
    (select id from public.departments where name = 'Old Dept'))$$,
  'P0001', 'VALIDATION_FAILED', 'archived department is rejected');
select throws_ok(
  $$select public.create_invitation((select (v#>>'{}')::uuid from vars where k = 'org_id'), ' ALICE@example.com ')$$,
  'P0001', 'ALREADY_MEMBER', 'cannot invite an active member');
select throws_ok(
  $$select public.create_invitation('0f000000-0000-0000-0000-000000000000', 'x@example.com')$$,
  'P0001', 'NOT_AUTHORIZED', 'cannot invite into an organization you are not an admin of');

insert into vars select 'inv_bob_old', public.create_invitation(
  (select (v#>>'{}')::uuid from vars where k = 'org_id'), '  BOB@example.COM ', 'member',
  (select (v#>>'{}')::uuid from vars where k = 'dept_it'));
insert into vars select 'inv_carol', public.create_invitation(
  (select (v#>>'{}')::uuid from vars where k = 'org_id'), 'carol@example.com', 'admin');

select ok((select v ? 'invitation_id' and v ? 'token' and v ? 'expires_at' from vars where k = 'inv_bob_old'),
  'create_invitation returns invitation_id, token and expires_at');
select is((select length(v->>'token') from vars where k = 'inv_bob_old'), 32, 'token is 32 characters (192 bits)');
select ok((select (v->>'expires_at')::timestamptz between now() + interval '7 days' - interval '1 minute'
                                                    and now() + interval '7 days' + interval '1 minute'
           from vars where k = 'inv_bob_old'), 'invitation expires in 7 days');

-- Plan limit: owner + 2 pending = 3 (free plan).
select throws_ok(
  $$select public.create_invitation((select (v#>>'{}')::uuid from vars where k = 'org_id'), 'dave@example.com')$$,
  'P0001', 'PLAN_LIMIT_REACHED', 'free plan: active members plus pending invitations cannot exceed 3');

-- Re-invite Bob at the limit: the old invitation is revoked first, so it fits.
insert into vars select 'inv_bob', public.create_invitation(
  (select (v#>>'{}')::uuid from vars where k = 'org_id'), 'bob@example.com', 'member',
  (select (v#>>'{}')::uuid from vars where k = 'dept_it'));
select ok((select v ? 'token' from vars where k = 'inv_bob'), 're-inviting at the plan limit succeeds');

reset role;
select is(
  (select status::text from public.organization_invitations where id = (select (v->>'invitation_id')::uuid from vars where k = 'inv_bob_old')),
  'revoked', 're-invite revokes the previous pending invitation');
select results_eq(
  $$select email, role::text, status::text, department_id from public.organization_invitations
    where id = (select (v->>'invitation_id')::uuid from vars where k = 'inv_bob')$$,
  $$select 'bob@example.com'::text, 'member'::text, 'pending'::text, (v#>>'{}')::uuid from vars where k = 'dept_it'$$,
  'invitation stores the lower-cased email, role and department');

-- Raw tokens are never stored.
select ok(
  (select bool_and(i.token_hash = private.sha256_hex(t.v->>'token'))
   from vars t join public.organization_invitations i on i.id = (t.v->>'invitation_id')::uuid
   where t.k in ('inv_bob_old', 'inv_bob', 'inv_carol')),
  'token_hash is the SHA-256 of the token');
select is(
  (select count(*)::int from public.organization_invitations i, vars t
   where t.k in ('inv_bob_old', 'inv_bob', 'inv_carol') and strpos(to_jsonb(i)::text, t.v->>'token') > 0),
  0, 'no invitation column contains a raw token');
select is(
  (select count(*)::int from public.audit_logs a, vars t
   where t.k in ('inv_bob_old', 'inv_bob', 'inv_carol')
     and (strpos(coalesce(a.before::text, ''), t.v->>'token') > 0 or strpos(coalesce(a.after::text, ''), t.v->>'token') > 0)),
  0, 'audit logs never contain a raw token');
select is(
  (select count(*)::int from public.audit_logs where action = 'rpc:create_invitation'), 3,
  'create_invitation is recorded in the audit trail');

-- ══ invitation_preview ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000001b2","role":"authenticated"}';

select is(
  public.invitation_preview((select v->>'token' from vars where k = 'inv_bob')) - 'expires_at',
  '{"organization_name":"Acme Ltd","role":"member","invited_by_name":"Alice Owner","email":"bob@example.com"}'::jsonb,
  'preview shows organization, role, inviter and email');
select is(
  (public.invitation_preview((select v->>'token' from vars where k = 'inv_bob')) ->> 'expires_at')::timestamptz,
  (select (v->>'expires_at')::timestamptz from vars where k = 'inv_bob'),
  'preview shows the expiry');
select throws_ok($$select public.invitation_preview('no-such-token')$$, 'P0001', 'INVITATION_INVALID',
  'preview of an unknown token is invalid');
select throws_ok($$select public.invitation_preview((select v->>'token' from vars where k = 'inv_bob_old'))$$,
  'P0001', 'INVITATION_INVALID', 'preview of a revoked token is invalid');

set local request.jwt.claims = '{"role":"authenticated"}';
select throws_ok($$select public.invitation_preview((select v->>'token' from vars where k = 'inv_bob'))$$,
  'P0001', 'NOT_AUTHORIZED', 'preview requires a signed-in user');

-- ══ accept_invitation ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000001d4","role":"authenticated"}';
select throws_ok($$select public.accept_invitation((select v->>'token' from vars where k = 'inv_bob'))$$,
  'P0001', 'INVITATION_EMAIL_MISMATCH', 'an invitation cannot be accepted by a different email');
select throws_ok($$select public.accept_invitation('no-such-token')$$, 'P0001', 'INVITATION_INVALID',
  'unknown token cannot be accepted');
select throws_ok($$select public.accept_invitation((select v->>'token' from vars where k = 'inv_bob_old'))$$,
  'P0001', 'INVITATION_INVALID', 'revoked token cannot be accepted');

-- Bob's auth email is "Bob@Example.com": matching is case-insensitive.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000001b2","role":"authenticated"}';
insert into vars select 'acc_bob', public.accept_invitation((select v->>'token' from vars where k = 'inv_bob'));
select is((select v->>'organization_id' from vars where k = 'acc_bob'), (select v#>>'{}' from vars where k = 'org_id'),
  'accept returns the organization id');
select throws_ok($$select public.accept_invitation((select v->>'token' from vars where k = 'inv_bob'))$$,
  'P0001', 'INVITATION_INVALID', 'an accepted token cannot be reused');

-- Bob is a plain member: cannot invite or revoke.
select throws_ok(
  $$select public.create_invitation((select (v#>>'{}')::uuid from vars where k = 'org_id'), 'dave@example.com')$$,
  'P0001', 'NOT_AUTHORIZED', 'members cannot invite');
select throws_ok(
  $$select public.revoke_invitation((select (v->>'invitation_id')::uuid from vars where k = 'inv_carol'))$$,
  'P0001', 'NOT_AUTHORIZED', 'members cannot revoke invitations');

reset role;
select results_eq(
  $$select m.id, m.user_id, m.role::text, m.status::text, m.department_id from public.organization_members m
    where m.id = (select (v->>'member_id')::uuid from vars where k = 'acc_bob')$$,
  $$select (a.v->>'member_id')::uuid, '00000000-0000-0000-0000-0000000001b2'::uuid, 'member'::text, 'active'::text, (d.v#>>'{}')::uuid
    from vars a, vars d where a.k = 'acc_bob' and d.k = 'dept_it'$$,
  'accepting creates an active membership with the invited role and department');
select results_eq(
  $$select status::text, accepted_member_id from public.organization_invitations
    where id = (select (v->>'invitation_id')::uuid from vars where k = 'inv_bob')$$,
  $$select 'accepted'::text, (v->>'member_id')::uuid from vars where k = 'acc_bob'$$,
  'invitation is marked accepted with the new member id');
select is((select count(*)::int from public.audit_logs where action = 'rpc:accept_invitation'), 1,
  'accept_invitation is recorded in the audit trail');

-- Expired invitation (Carol's): move its expiry into the past.
update public.organization_invitations set expires_at = now() - interval '1 minute'
  where id = (select (v->>'invitation_id')::uuid from vars where k = 'inv_carol');

set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000001c3","role":"authenticated"}';
select throws_ok($$select public.invitation_preview((select v->>'token' from vars where k = 'inv_carol'))$$,
  'P0001', 'INVITATION_EXPIRED', 'preview of an expired invitation reports INVITATION_EXPIRED');
select throws_ok($$select public.accept_invitation((select v->>'token' from vars where k = 'inv_carol'))$$,
  'P0001', 'INVITATION_EXPIRED', 'an expired invitation cannot be accepted');

-- Already a member: a pending invitation for Bob inserted directly (create_invitation would refuse).
reset role;
insert into public.organization_invitations (id, organization_id, email, token_hash, invited_by)
  select '0e000000-0000-0000-0000-0000000000b2', (o.v#>>'{}')::uuid, 'bob@example.com', private.sha256_hex('bob-again-token'), (c.v->>'member_id')::uuid
  from vars o, vars c where o.k = 'org_id' and c.k = 'org';
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000001b2","role":"authenticated"}';
select throws_ok($$select public.accept_invitation('bob-again-token')$$, 'P0001', 'ALREADY_MEMBER',
  'an active member cannot accept another invitation to the same organization');

-- Revocation, then reactivation: Erin (removed) is invited back as admin.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000001a1","role":"authenticated"}';
select lives_ok($$select public.revoke_invitation('0e000000-0000-0000-0000-0000000000b2')$$,
  'owner can revoke a pending invitation');
select throws_ok($$select public.revoke_invitation('0e000000-0000-0000-0000-0000000000b2')$$,
  'P0001', 'INVITATION_INVALID', 'a revoked invitation cannot be revoked again');
select throws_ok($$select public.revoke_invitation('99999999-0000-0000-0000-000000000000')$$,
  'P0001', 'INVITATION_INVALID', 'an unknown invitation cannot be revoked');
insert into vars select 'inv_erin', public.create_invitation(
  (select (v#>>'{}')::uuid from vars where k = 'org_id'), 'erin@example.com', 'admin');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000001e5","role":"authenticated"}';
insert into vars select 'acc_erin', public.accept_invitation((select v->>'token' from vars where k = 'inv_erin'));
select is((select v->>'member_id' from vars where k = 'acc_erin'), (select v#>>'{}' from vars where k = 'erin_member'),
  'a removed member is reactivated rather than duplicated');

reset role;
select results_eq(
  $$select role::text, status::text from public.organization_members where user_id = '00000000-0000-0000-0000-0000000001e5'$$,
  $$values ('admin', 'active')$$,
  'reactivated member takes the invited role');

-- Plan limit on accept: three active members now. A pending invitation for Dave inserted directly.
insert into public.organization_invitations (id, organization_id, email, token_hash, invited_by)
  select '0e000000-0000-0000-0000-0000000000d4', (o.v#>>'{}')::uuid, 'dave@example.com', private.sha256_hex('dave-token'), (c.v->>'member_id')::uuid
  from vars o, vars c where o.k = 'org_id' and c.k = 'org';

set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000001d4","role":"authenticated"}';
select throws_ok($$select public.accept_invitation('dave-token')$$, 'P0001', 'PLAN_LIMIT_REACHED',
  'accepting beyond the member limit is refused');

-- Erin (admin) can manage invitations.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000001e5","role":"authenticated"}';
select throws_ok(
  $$select public.create_invitation((select (v#>>'{}')::uuid from vars where k = 'org_id'), 'frank@example.com')$$,
  'P0001', 'PLAN_LIMIT_REACHED', 'inviting beyond the member limit is refused');
select lives_ok($$select public.revoke_invitation('0e000000-0000-0000-0000-0000000000d4')$$,
  'admins can revoke invitations');

reset role;
update public.subscriptions set tier = 'pro'
  where organization_id = (select (v#>>'{}')::uuid from vars where k = 'org_id');
-- An invitation in the other organization, which Erin must not be able to revoke.
insert into public.organization_invitations (id, organization_id, email, token_hash, invited_by)
  select '0e000000-0000-0000-0000-000000000001', '0f000000-0000-0000-0000-000000000000', 'x@example.com',
    private.sha256_hex('other-org-token'), id
  from public.organization_members where user_id = '00000000-0000-0000-0000-0000000001f6';

set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000001e5","role":"authenticated"}';
select lives_ok(
  $$select public.create_invitation((select (v#>>'{}')::uuid from vars where k = 'org_id'), 'frank@example.com', 'manager')$$,
  'admins can invite once the plan allows more members');
select throws_ok($$select public.revoke_invitation('0e000000-0000-0000-0000-000000000001')$$,
  'P0001', 'NOT_AUTHORIZED', 'cannot revoke an invitation of another organization');

-- Bob (a member) cannot read invitations through the table.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000001b2","role":"authenticated"}';
select is_empty('select 1 from public.organization_invitations', 'members cannot list invitations');
select throws_ok('select token_hash from public.organization_invitations', '42501', null,
  'token hashes are not readable by app users');

reset role;
select is((select count(*)::int from public.audit_logs where action = 'rpc:revoke_invitation'), 2,
  'revoke_invitation is recorded in the audit trail');
select is(
  (select count(*)::int from public.audit_logs a
   where strpos(coalesce(a.before::text, '') || coalesce(a.after::text, ''), 'token_hash') > 0),
  0, 'token hashes are redacted from the audit trail');

select * from finish();
rollback;
