-- Phase 2: team management RPCs.
begin;
create extension if not exists pgtap with schema extensions;
select plan(126);

-- ══ Fixtures (as table owner) ══
-- Acme (pro plan): Olivia owner, Adam and Ada admins, Mia manager, Max and Mel members,
-- Sam suspended, Rita removed. Other Org: Zed owner, Zoe member. Solo Org: Solo, its only member.
insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-000000000601', 'olivia@example.com', '{"full_name":"Olivia Owner"}'),
  ('00000000-0000-0000-0000-000000000602', 'adam@example.com',   '{"full_name":"Adam Admin"}'),
  ('00000000-0000-0000-0000-000000000603', 'ada@example.com',    '{"full_name":"Ada Admin"}'),
  ('00000000-0000-0000-0000-000000000604', 'mia@example.com',    '{"full_name":"Mia Manager"}'),
  ('00000000-0000-0000-0000-000000000605', 'max@example.com',    '{"full_name":"Max Member"}'),
  ('00000000-0000-0000-0000-000000000606', 'mel@example.com',    '{"full_name":"Mel Member"}'),
  ('00000000-0000-0000-0000-000000000607', 'sam@example.com',    '{"full_name":"Sam Suspended"}'),
  ('00000000-0000-0000-0000-000000000608', 'rita@example.com',   '{"full_name":"Rita Removed"}'),
  ('00000000-0000-0000-0000-000000000609', 'zed@example.com',    '{"full_name":"Zed Other"}'),
  ('00000000-0000-0000-0000-000000000610', 'zoe@example.com',    '{"full_name":"Zoe Other"}'),
  ('00000000-0000-0000-0000-000000000611', 'solo@example.com',   '{"full_name":"Solo Owner"}');

insert into public.organizations (id, name, created_by) values
  ('06a00000-0000-0000-0000-000000000000', 'Acme',      '00000000-0000-0000-0000-000000000601'),
  ('06f00000-0000-0000-0000-000000000000', 'Other Org', '00000000-0000-0000-0000-000000000609'),
  ('06500000-0000-0000-0000-000000000000', 'Solo Org',  '00000000-0000-0000-0000-000000000611');
insert into public.subscriptions (organization_id, tier) values
  ('06a00000-0000-0000-0000-000000000000', 'pro'),
  ('06f00000-0000-0000-0000-000000000000', 'free'),
  ('06500000-0000-0000-0000-000000000000', 'free');

insert into public.departments (id, organization_id, name, archived_at) values
  ('06d00000-0000-0000-0000-000000000001', '06a00000-0000-0000-0000-000000000000', 'Ops', null),
  ('06d00000-0000-0000-0000-000000000002', '06a00000-0000-0000-0000-000000000000', 'IT', null),
  ('06d00000-0000-0000-0000-000000000003', '06a00000-0000-0000-0000-000000000000', 'Old', now()),
  ('06d00000-0000-0000-0000-000000000009', '06f00000-0000-0000-0000-000000000000', 'Foreign', null);
insert into public.locations (id, organization_id, name) values
  ('06100000-0000-0000-0000-000000000001', '06a00000-0000-0000-0000-000000000000', 'Main office'),
  ('06100000-0000-0000-0000-000000000009', '06f00000-0000-0000-0000-000000000000', 'Foreign office');

insert into public.organization_members (id, organization_id, user_id, role, status, department_id, employee_code, joined_at) values
  ('06000000-0000-0000-0000-000000000001', '06a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000000601', 'owner',   'active',    null, null, now()),
  ('06000000-0000-0000-0000-000000000002', '06a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000000602', 'admin',   'active',    null, null, now()),
  ('06000000-0000-0000-0000-000000000003', '06a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000000603', 'admin',   'active',    null, null, now()),
  ('06000000-0000-0000-0000-000000000004', '06a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000000604', 'manager', 'active',    '06d00000-0000-0000-0000-000000000002', null, now()),
  ('06000000-0000-0000-0000-000000000005', '06a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000000605', 'member',  'active',    '06d00000-0000-0000-0000-000000000001', null, now()),
  ('06000000-0000-0000-0000-000000000006', '06a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000000606', 'member',  'active',    '06d00000-0000-0000-0000-000000000001', null, now()),
  ('06000000-0000-0000-0000-000000000007', '06a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000000607', 'member',  'suspended', '06d00000-0000-0000-0000-000000000003', null, now()),
  ('06000000-0000-0000-0000-000000000008', '06a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000000608', 'member',  'removed',   '06d00000-0000-0000-0000-000000000001', 'E-9', now() - interval '1 year'),
  ('06000000-0000-0000-0000-000000000009', '06f00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000000609', 'owner',   'active',    null, null, now()),
  ('06000000-0000-0000-0000-000000000010', '06f00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000000610', 'member',  'active',    null, null, now()),
  ('06000000-0000-0000-0000-000000000011', '06500000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000000611', 'owner',   'active',    null, null, now());

-- Invitations: one pending (Ops), one pending but past its expiry, one pending in Solo Org.
insert into public.organization_invitations (id, organization_id, email, department_id, token_hash, invited_by, expires_at) values
  ('06e00000-0000-0000-0000-000000000001', '06a00000-0000-0000-0000-000000000000', 'new@example.com',
   '06d00000-0000-0000-0000-000000000001', 'hash-team-1', '06000000-0000-0000-0000-000000000001', now() + interval '7 days'),
  ('06e00000-0000-0000-0000-000000000002', '06a00000-0000-0000-0000-000000000000', 'late@example.com',
   null, 'hash-team-2', '06000000-0000-0000-0000-000000000001', now() - interval '1 day'),
  ('06e00000-0000-0000-0000-000000000003', '06500000-0000-0000-0000-000000000000', 'friend@example.com',
   null, 'hash-team-3', '06000000-0000-0000-0000-000000000011', now() + interval '7 days');

-- ══ Privileges ══
select ok(not has_function_privilege('anon', 'public.update_member(uuid, public.member_role, uuid, text, text, boolean)', 'EXECUTE'),
  'anon cannot execute update_member');
select ok(not has_function_privilege('anon', 'public.set_member_status(uuid, public.member_status)', 'EXECUTE'),
  'anon cannot execute set_member_status');
select ok(not has_function_privilege('anon', 'public.transfer_ownership(uuid, uuid)', 'EXECUTE'),
  'anon cannot execute transfer_ownership');
select ok(not has_function_privilege('anon', 'public.leave_organization(uuid)', 'EXECUTE'),
  'anon cannot execute leave_organization');
select ok(not has_function_privilege('anon', 'public.archive_department(uuid)', 'EXECUTE'),
  'anon cannot execute archive_department');
select ok(not has_function_privilege('anon', 'public.restore_department(uuid)', 'EXECUTE'),
  'anon cannot execute restore_department');
select ok(not has_function_privilege('anon', 'public.archive_location(uuid)', 'EXECUTE'),
  'anon cannot execute archive_location');
select ok(not has_function_privilege('anon', 'public.restore_location(uuid)', 'EXECUTE'),
  'anon cannot execute restore_location');
select ok(not has_function_privilege('anon', 'public.team_overview(uuid)', 'EXECUTE'),
  'anon cannot execute team_overview');
select ok(has_function_privilege('authenticated', 'public.team_overview(uuid)', 'EXECUTE'),
  'authenticated can execute team_overview');
select ok(
  not has_function_privilege('authenticated', 'private.member_holds_assets(uuid)', 'EXECUTE')
  and not has_function_privilege('authenticated', 'private.assets_held_by_members(uuid[])', 'EXECUTE')
  and not has_function_privilege('authenticated', 'private.swap_owner(uuid, uuid, uuid)', 'EXECUTE'),
  'app users cannot call the team-management helpers directly');

set local role anon;
set local request.jwt.claims = '{"role":"anon"}';
select throws_ok($$select public.team_overview('06a00000-0000-0000-0000-000000000000')$$, '42501', null,
  'anon call to team_overview is refused');
select throws_ok($$select public.leave_organization('06a00000-0000-0000-0000-000000000000')$$, '42501', null,
  'anon call to leave_organization is refused');

set local role authenticated;
set local request.jwt.claims = '{"role":"authenticated"}';
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000005', 'manager')$$,
  'P0001', 'NOT_AUTHORIZED', 'caller without a user id cannot edit members');

-- ══ Asset holdings with no assignments ══
reset role;
select isnt(to_regclass('public.asset_assignments'), null, 'asset_assignments exists (M3)');
select is(private.member_holds_assets('06000000-0000-0000-0000-000000000005'), false,
  'a member without open assignments holds no assets');
select is(private.assets_held_by_members(array['06000000-0000-0000-0000-000000000005'::uuid]), '{}'::jsonb,
  'held counts are empty without open assignments');

-- ══ team_overview ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000606","role":"authenticated"}';  -- Mel, member

create temp table overview as select public.team_overview('06a00000-0000-0000-0000-000000000000') as v;

select results_eq(
  $$select e->>'full_name', e->>'status' from overview, jsonb_array_elements(v->'members') with ordinality as x(e, n) order by n$$,
  $$values ('Ada Admin', 'active'), ('Adam Admin', 'active'), ('Max Member', 'active'), ('Mel Member', 'active'),
           ('Mia Manager', 'active'), ('Olivia Owner', 'active'), ('Sam Suspended', 'suspended'), ('Rita Removed', 'removed')$$,
  'members are ordered by status, then name');
select is(
  (select count(*)::int from overview, jsonb_array_elements(v->'members') e
   where e->>'email' is not null and e->>'member_id' <> '06000000-0000-0000-0000-000000000006'),
  0, 'a plain member does not see other people''s emails');
select is(
  (select e->>'email' from overview, jsonb_array_elements(v->'members') e
   where e->>'member_id' = '06000000-0000-0000-0000-000000000006'),
  'mel@example.com', 'a plain member sees their own email');
select is(
  (select e - 'joined_at' from overview, jsonb_array_elements(v->'members') e
   where e->>'member_id' = '06000000-0000-0000-0000-000000000004'),
  '{"member_id":"06000000-0000-0000-0000-000000000004","user_id":"00000000-0000-0000-0000-000000000604",
    "full_name":"Mia Manager","email":null,"avatar_path":null,"role":"manager","status":"active",
    "department_id":"06d00000-0000-0000-0000-000000000002","department_name":"IT","job_title":null,
    "employee_code":null,"assets_held":0}'::jsonb,
  'member entries carry profile, role, status, department name and assets held');
select is((select v->'counts_by_role' from overview), '{"owner":1,"admin":2,"manager":1,"member":2}'::jsonb,
  'counts by role cover active members');
select is((select v->'plan' from overview), '{"members_active":6,"members_limit":10,"invitations_pending":1}'::jsonb,
  'plan usage: active members, plan limit and unexpired pending invitations');
select is(
  (select count(*)::int from overview, jsonb_array_elements(v->'members') e where (e->>'assets_held')::int <> 0),
  0, 'nobody holds assets before M3');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000604","role":"authenticated"}';  -- Mia, manager
select is(
  (select count(*)::int from jsonb_array_elements(public.team_overview('06a00000-0000-0000-0000-000000000000')->'members') e
   where e->>'email' is null),
  0, 'managers see every member''s email');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000609","role":"authenticated"}';  -- Zed, other org
select throws_ok($$select public.team_overview('06a00000-0000-0000-0000-000000000000')$$, 'P0001', 'NOT_AUTHORIZED',
  'outsiders cannot view another organization''s team');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000607","role":"authenticated"}';  -- Sam, suspended
select throws_ok($$select public.team_overview('06a00000-0000-0000-0000-000000000000')$$, 'P0001', 'NOT_AUTHORIZED',
  'suspended members cannot view the team');

-- ══ update_member: authorization ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000605","role":"authenticated"}';  -- Max, member
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000006', p_job_title => 'Boss')$$,
  'P0001', 'NOT_AUTHORIZED', 'members cannot edit members');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000604","role":"authenticated"}';  -- Mia, manager
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000005', p_job_title => 'Tech')$$,
  'P0001', 'NOT_AUTHORIZED', 'managers cannot edit members');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000609","role":"authenticated"}';  -- Zed
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000005', 'manager')$$,
  'P0001', 'NOT_AUTHORIZED', 'an owner of another organization cannot edit members here');
select throws_ok($$select public.update_member('99999999-0000-0000-0000-000000000000', 'manager')$$,
  'P0001', 'NOT_AUTHORIZED', 'an unknown member id is NOT_AUTHORIZED');

-- ══ update_member: role rules ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000601","role":"authenticated"}';  -- Olivia, owner
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000002', 'owner')$$,
  'P0001', 'VALIDATION_FAILED', 'nobody can grant the owner role through update_member');
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000001', 'admin')$$,
  'P0001', 'VALIDATION_FAILED', 'the owner cannot change their own role');
select is(public.update_member('06000000-0000-0000-0000-000000000006', 'admin')->>'role', 'admin',
  'the owner can promote a member to admin');
select is(public.update_member('06000000-0000-0000-0000-000000000006', 'member')->>'role', 'member',
  'the owner can revoke admin');
select is(public.update_member('06000000-0000-0000-0000-000000000001', 'owner', p_job_title => 'CEO')->>'job_title', 'CEO',
  'passing the role a member already has is not a role change');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000602","role":"authenticated"}';  -- Adam, admin
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000001', 'member')$$,
  'P0001', 'NOT_AUTHORIZED', 'admins cannot change the owner''s role');
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000003', 'manager')$$,
  'P0001', 'NOT_AUTHORIZED', 'admins cannot change another admin''s role');
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000005', 'admin')$$,
  'P0001', 'NOT_AUTHORIZED', 'admins cannot promote to admin');
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000002', 'manager')$$,
  'P0001', 'VALIDATION_FAILED', 'admins cannot change their own role');
select is(public.update_member('06000000-0000-0000-0000-000000000005', 'manager')->>'role', 'manager',
  'admins can promote a member to manager');
select is(public.update_member('06000000-0000-0000-0000-000000000005', 'member')->>'role', 'member',
  'admins can demote a manager to member');
select is(public.update_member('06000000-0000-0000-0000-000000000001', p_job_title => 'Founder')->>'job_title', 'Founder',
  'admins can edit the owner''s job title');

-- ══ update_member: fields ══
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000005', p_department_id => '06d00000-0000-0000-0000-000000000009')$$,
  'P0001', 'VALIDATION_FAILED', 'department of another organization is rejected');
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000005', p_department_id => '06d00000-0000-0000-0000-000000000003')$$,
  'P0001', 'VALIDATION_FAILED', 'archived department is rejected');
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000005',
    p_department_id => '06d00000-0000-0000-0000-000000000002', p_clear_department => true)$$,
  'P0001', 'VALIDATION_FAILED', 'choosing and clearing a department at once is rejected');
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000005', p_job_title => repeat('x', 81))$$,
  'P0001', 'VALIDATION_FAILED', 'job title over 80 characters is rejected');
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000005', p_employee_code => repeat('x', 41))$$,
  'P0001', 'VALIDATION_FAILED', 'employee code over 40 characters is rejected');

create temp table edited as select public.update_member('06000000-0000-0000-0000-000000000005',
  p_department_id => '06d00000-0000-0000-0000-000000000002', p_job_title => '  Technician ', p_employee_code => ' EMP-1 ') as v;
select is(
  (select jsonb_build_object('id', v->'id', 'role', v->'role', 'department_id', v->'department_id',
                             'job_title', v->'job_title', 'employee_code', v->'employee_code') from edited),
  '{"id":"06000000-0000-0000-0000-000000000005","role":"member","department_id":"06d00000-0000-0000-0000-000000000002",
    "job_title":"Technician","employee_code":"EMP-1"}'::jsonb,
  'update_member returns the member row with trimmed values');

select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000006', p_employee_code => 'emp-1')$$,
  'P0001', 'VALIDATION_FAILED', 'employee codes are unique among active members, ignoring case');
select is(public.update_member('06000000-0000-0000-0000-000000000005', p_employee_code => 'e-9')->>'employee_code', 'e-9',
  'a code held by a removed member can be reused');

select results_eq(
  $$select v->>'department_id', v->>'job_title', v->>'employee_code'
    from (select public.update_member('06000000-0000-0000-0000-000000000005') as v) x$$,
  $$values ('06d00000-0000-0000-0000-000000000002', 'Technician', 'e-9')$$,
  'null arguments leave fields unchanged');
select results_eq(
  $$select v->>'department_id', v->>'job_title'
    from (select public.update_member('06000000-0000-0000-0000-000000000005', p_job_title => '  ', p_clear_department => true) as v) x$$,
  $$values (null::text, null::text)$$,
  'a blank job title and p_clear_department clear those fields');
select throws_ok($$select public.update_member('06000000-0000-0000-0000-000000000008', p_job_title => 'Back')$$,
  'P0001', 'VALIDATION_FAILED', 'removed members cannot be edited');

reset role;
select ok(
  (select count(*) from public.audit_logs
   where action = 'rpc:update_member' and entity_id = '06000000-0000-0000-0000-000000000005'
     and actor_user_id = '00000000-0000-0000-0000-000000000602') >= 5,
  'update_member is recorded in the audit trail with the acting user');

-- ══ set_member_status: authorization and rules ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000605","role":"authenticated"}';  -- Max, member
select throws_ok($$select public.set_member_status('06000000-0000-0000-0000-000000000006', 'suspended')$$,
  'P0001', 'NOT_AUTHORIZED', 'members cannot change statuses');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000604","role":"authenticated"}';  -- Mia, manager
select throws_ok($$select public.set_member_status('06000000-0000-0000-0000-000000000006', 'suspended')$$,
  'P0001', 'NOT_AUTHORIZED', 'managers cannot change statuses');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000609","role":"authenticated"}';  -- Zed
select throws_ok($$select public.set_member_status('06000000-0000-0000-0000-000000000006', 'removed')$$,
  'P0001', 'NOT_AUTHORIZED', 'an owner of another organization cannot remove members here');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000602","role":"authenticated"}';  -- Adam, admin
select throws_ok($$select public.set_member_status('06000000-0000-0000-0000-000000000006', null)$$,
  'P0001', 'VALIDATION_FAILED', 'a status is required');
select throws_ok($$select public.set_member_status('06000000-0000-0000-0000-000000000002', 'suspended')$$,
  'P0001', 'VALIDATION_FAILED', 'admins cannot change their own status');
select throws_ok($$select public.set_member_status('06000000-0000-0000-0000-000000000001', 'removed')$$,
  'P0001', 'NOT_AUTHORIZED', 'admins cannot remove the owner');
select throws_ok($$select public.set_member_status('06000000-0000-0000-0000-000000000003', 'suspended')$$,
  'P0001', 'NOT_AUTHORIZED', 'admins cannot suspend another admin');
select is(public.set_member_status('06000000-0000-0000-0000-000000000006', 'suspended')->>'status', 'suspended',
  'admins can suspend a member');
select is(public.set_member_status('06000000-0000-0000-0000-000000000006', 'suspended')->>'status', 'suspended',
  'setting the current status again is a no-op');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000601","role":"authenticated"}';  -- Olivia, owner
select throws_ok($$select public.set_member_status('06000000-0000-0000-0000-000000000001', 'removed')$$,
  'P0001', 'VALIDATION_FAILED', 'the owner cannot change their own status');
select is(public.set_member_status('06000000-0000-0000-0000-000000000003', 'suspended')->>'status', 'suspended',
  'the owner can suspend an admin');
select is(public.set_member_status('06000000-0000-0000-0000-000000000003', 'active')->>'status', 'active',
  'the owner can reactivate an admin');
select is(public.set_member_status('06000000-0000-0000-0000-000000000006', 'active')->>'status', 'active',
  'the owner can reactivate a suspended member');

-- ══ set_member_status: plan limit and reactivation ══
reset role;
update public.subscriptions set tier = 'free' where organization_id = '06a00000-0000-0000-0000-000000000000';
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000601","role":"authenticated"}';
select throws_ok($$select public.set_member_status('06000000-0000-0000-0000-000000000007', 'active')$$,
  'P0001', 'PLAN_LIMIT_REACHED', 'reactivating beyond the plan''s member limit is refused');
reset role;
update public.subscriptions set tier = 'pro' where organization_id = '06a00000-0000-0000-0000-000000000000';
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000601","role":"authenticated"}';
select results_eq(
  $$select v->>'status', v->>'department_id'
    from (select public.set_member_status('06000000-0000-0000-0000-000000000007', 'active') as v) x$$,
  $$values ('active', null::text)$$,
  'reactivation within the limit succeeds and drops an archived department');

select throws_ok($$select public.set_member_status('06000000-0000-0000-0000-000000000008', 'active')$$,
  'P0001', 'VALIDATION_FAILED', 'reactivation is refused while another active member has the same employee code');
select lives_ok($$select public.update_member('06000000-0000-0000-0000-000000000005', p_employee_code => 'EMP-1')$$,
  'the clashing code is changed');
select results_eq(
  $$select v->>'status', (v->>'joined_at')::timestamptz = now()
    from (select public.set_member_status('06000000-0000-0000-0000-000000000008', 'active') as v) x$$,
  $$values ('active', true)$$,
  'a removed member can be reactivated, with a fresh joined_at');

reset role;
select is(
  (select count(*)::int from public.audit_logs
   where action = 'rpc:set_member_status' and organization_id = '06a00000-0000-0000-0000-000000000000'),
  6, 'every status change (not no-ops) is recorded in the audit trail');

-- ══ Asset holdings with open assignments ══
-- Two real handovers through the M3 RPCs: the owner issues two laptops to Max, Max accepts both.
do $$
declare
  asset_id uuid;
  ho jsonb;
  i int;
begin
  for i in 1..2 loop
    perform set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000601","role":"authenticated"}', true);
    set local role authenticated;
    asset_id := (public.create_asset(jsonb_build_object(
      'client_id', format('06c00000-0000-0000-0000-00000000000%s', i),
      'organization_id', '06a00000-0000-0000-0000-000000000000',
      'name', 'Laptop ' || i, 'category', 'Laptops')) ->> 'id')::uuid;
    ho := public.submit_handover(jsonb_build_object(
      'client_id', format('06c10000-0000-0000-0000-00000000000%s', i),
      'organization_id', '06a00000-0000-0000-0000-000000000000',
      'type', 'issue', 'asset_id', asset_id,
      'sender_member_id', '06000000-0000-0000-0000-000000000001',
      'receiver_member_id', '06000000-0000-0000-0000-000000000005',
      'sender_ack', jsonb_build_object('client_id', format('06c20000-0000-0000-0000-00000000000%s', i), 'condition', 'good')));
    perform set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000605","role":"authenticated"}', true);
    perform public.respond_to_handover(jsonb_build_object(
      'handover_id', ho ->> 'id',
      'client_id', format('06c30000-0000-0000-0000-00000000000%s', i),
      'decision', 'confirmed', 'condition', 'good'));
    reset role;
  end loop;
end $$;

select is(private.member_holds_assets('06000000-0000-0000-0000-000000000005'), true,
  'a member with an open assignment holds assets');
select is(private.member_holds_assets('06000000-0000-0000-0000-000000000006'), false,
  'a member without assignments holds no assets');
select is(
  private.assets_held_by_members(array['06000000-0000-0000-0000-000000000005', '06000000-0000-0000-0000-000000000006']::uuid[]),
  '{"06000000-0000-0000-0000-000000000005": 2}'::jsonb,
  'held counts include only members with open assignments');

set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000601","role":"authenticated"}';
select is(
  (select (e->>'assets_held')::int from jsonb_array_elements(public.team_overview('06a00000-0000-0000-0000-000000000000')->'members') e
   where e->>'member_id' = '06000000-0000-0000-0000-000000000005'),
  2, 'team_overview reports assets held');
select throws_ok($$select public.set_member_status('06000000-0000-0000-0000-000000000005', 'suspended')$$,
  'P0001', 'MEMBER_HOLDS_ASSETS', 'a member holding assets cannot be suspended');
select throws_ok($$select public.set_member_status('06000000-0000-0000-0000-000000000005', 'removed')$$,
  'P0001', 'MEMBER_HOLDS_ASSETS', 'a member holding assets cannot be removed');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000605","role":"authenticated"}';  -- Max
select throws_ok($$select public.leave_organization('06a00000-0000-0000-0000-000000000000')$$,
  'P0001', 'MEMBER_HOLDS_ASSETS', 'a member holding assets cannot leave');

reset role;

-- ══ transfer_ownership ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000602","role":"authenticated"}';  -- Adam, admin
select throws_ok($$select public.transfer_ownership('06a00000-0000-0000-0000-000000000000', '06000000-0000-0000-0000-000000000002')$$,
  'P0001', 'NOT_AUTHORIZED', 'admins cannot transfer ownership');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000609","role":"authenticated"}';  -- Zed
select throws_ok($$select public.transfer_ownership('06a00000-0000-0000-0000-000000000000', '06000000-0000-0000-0000-000000000009')$$,
  'P0001', 'NOT_AUTHORIZED', 'another organization''s owner cannot transfer this one');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000601","role":"authenticated"}';  -- Olivia
select throws_ok($$select public.transfer_ownership('06a00000-0000-0000-0000-000000000000', '06000000-0000-0000-0000-000000000001')$$,
  'P0001', 'VALIDATION_FAILED', 'cannot transfer ownership to yourself');
select throws_ok($$select public.transfer_ownership('06a00000-0000-0000-0000-000000000000', '06000000-0000-0000-0000-000000000010')$$,
  'P0001', 'VALIDATION_FAILED', 'cannot transfer ownership to a member of another organization');
reset role;
update public.organization_members set status = 'suspended' where id = '06000000-0000-0000-0000-000000000004';
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000601","role":"authenticated"}';
select throws_ok($$select public.transfer_ownership('06a00000-0000-0000-0000-000000000000', '06000000-0000-0000-0000-000000000004')$$,
  'P0001', 'VALIDATION_FAILED', 'cannot transfer ownership to a suspended member');
reset role;
update public.organization_members set status = 'active' where id = '06000000-0000-0000-0000-000000000004';
select results_eq(
  $$select id from public.organization_members
    where organization_id = '06a00000-0000-0000-0000-000000000000' and role = 'owner'$$,
  $$values ('06000000-0000-0000-0000-000000000001'::uuid)$$,
  'failed transfers leave the owner unchanged');

set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000601","role":"authenticated"}';
select is(
  public.transfer_ownership('06a00000-0000-0000-0000-000000000000', '06000000-0000-0000-0000-000000000002'),
  '{"organization_id":"06a00000-0000-0000-0000-000000000000","previous_owner_member_id":"06000000-0000-0000-0000-000000000001",
    "new_owner_member_id":"06000000-0000-0000-0000-000000000002"}'::jsonb,
  'the owner can transfer ownership to an active admin');

reset role;
select results_eq(
  $$select id, role::text from public.organization_members
    where id in ('06000000-0000-0000-0000-000000000001', '06000000-0000-0000-0000-000000000002') order by id$$,
  $$values ('06000000-0000-0000-0000-000000000001'::uuid, 'admin'), ('06000000-0000-0000-0000-000000000002'::uuid, 'owner')$$,
  'the previous owner becomes admin and the target becomes owner');
select is(
  (select count(*)::int from public.organization_members
   where organization_id = '06a00000-0000-0000-0000-000000000000' and role = 'owner' and status = 'active'),
  1, 'there is exactly one active owner after the transfer');
select throws_ok(
  $$update public.organization_members set role = 'owner' where id = '06000000-0000-0000-0000-000000000001'$$,
  '23505', null, 'the one-owner index still rejects a second active owner');
select is(
  (select count(*)::int from public.audit_logs
   where action = 'rpc:transfer_ownership' and entity_id = '06a00000-0000-0000-0000-000000000000'
     and actor_user_id = '00000000-0000-0000-0000-000000000601'
     and after->>'new_owner_member_id' = '06000000-0000-0000-0000-000000000002'),
  1, 'transfer_ownership is recorded in the audit trail');

set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000601","role":"authenticated"}';  -- Olivia, now admin
select throws_ok($$select public.transfer_ownership('06a00000-0000-0000-0000-000000000000', '06000000-0000-0000-0000-000000000001')$$,
  'P0001', 'NOT_AUTHORIZED', 'the former owner can no longer transfer ownership');
-- A previous owner turned admin is managed by the new owner, not by fellow admins.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000603","role":"authenticated"}';  -- Ada, admin
select throws_ok($$select public.set_member_status('06000000-0000-0000-0000-000000000001', 'suspended')$$,
  'P0001', 'NOT_AUTHORIZED', 'admins cannot suspend the former owner (now an admin)');

-- ══ leave_organization ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000602","role":"authenticated"}';  -- Adam, owner
select throws_ok($$select public.leave_organization('06a00000-0000-0000-0000-000000000000')$$,
  'P0001', 'OWNER_MUST_TRANSFER', 'the owner cannot leave while others are active');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000609","role":"authenticated"}';  -- Zed
select throws_ok($$select public.leave_organization('06a00000-0000-0000-0000-000000000000')$$,
  'P0001', 'NOT_AUTHORIZED', 'cannot leave an organization you are not a member of');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000606","role":"authenticated"}';  -- Mel
select is(public.leave_organization('06a00000-0000-0000-0000-000000000000'),
  '{"organization_id":"06a00000-0000-0000-0000-000000000000","member_id":"06000000-0000-0000-0000-000000000006",
    "organization_archived":false}'::jsonb,
  'a member can leave');
select throws_ok($$select public.leave_organization('06a00000-0000-0000-0000-000000000000')$$,
  'P0001', 'NOT_AUTHORIZED', 'a member who left cannot leave again');
reset role;
select is((select status::text from public.organization_members where id = '06000000-0000-0000-0000-000000000006'),
  'removed', 'leaving sets the membership to removed');
select is((select archived_at from public.organizations where id = '06a00000-0000-0000-0000-000000000000'),
  null, 'the organization stays active when a member leaves');

set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000611","role":"authenticated"}';  -- Solo
select is(public.leave_organization('06500000-0000-0000-0000-000000000000')->'organization_archived', 'true'::jsonb,
  'the sole active member (the owner) can leave');
reset role;
select ok((select archived_at is not null from public.organizations where id = '06500000-0000-0000-0000-000000000000'),
  'the organization is archived when its sole owner leaves');
select is((select status::text from public.organization_members where id = '06000000-0000-0000-0000-000000000011'),
  'removed', 'the sole owner is removed');
select is((select status::text from public.organization_invitations where id = '06e00000-0000-0000-0000-000000000003'),
  'revoked', 'pending invitations of the archived organization are revoked');
select is(
  (select count(*)::int from public.audit_logs where action = 'rpc:leave_organization'),
  2, 'leave_organization is recorded in the audit trail');

-- ══ Departments ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000605","role":"authenticated"}';  -- Max, member
select throws_ok($$select public.archive_department('06d00000-0000-0000-0000-000000000001')$$,
  'P0001', 'NOT_AUTHORIZED', 'members cannot archive departments');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000604","role":"authenticated"}';  -- Mia, manager
select throws_ok($$select public.archive_department('06d00000-0000-0000-0000-000000000001')$$,
  'P0001', 'NOT_AUTHORIZED', 'managers cannot archive departments');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000609","role":"authenticated"}';  -- Zed
select throws_ok($$select public.archive_department('06d00000-0000-0000-0000-000000000001')$$,
  'P0001', 'NOT_AUTHORIZED', 'another organization''s owner cannot archive departments here');
select throws_ok($$select public.restore_department('06d00000-0000-0000-0000-000000000003')$$,
  'P0001', 'NOT_AUTHORIZED', 'another organization''s owner cannot restore departments here');

-- Ops now: Rita (active, reactivated), Mel (removed), and the pending invitation for new@example.com.
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000601","role":"authenticated"}';  -- Olivia, admin
select ok((public.archive_department('06d00000-0000-0000-0000-000000000001')->>'archived_at') is not null,
  'admins can archive a department');
select is(public.archive_department('06d00000-0000-0000-0000-000000000001')->>'name', 'Ops',
  'archiving an archived department is a no-op');
reset role;
select is(
  (select count(*)::int from public.organization_members
   where department_id = '06d00000-0000-0000-0000-000000000001' and status in ('active', 'suspended')),
  0, 'archiving clears the department from active members');
select is((select department_id from public.organization_members where id = '06000000-0000-0000-0000-000000000006'),
  '06d00000-0000-0000-0000-000000000001'::uuid, 'removed members keep their historical department');
select is((select department_id from public.organization_invitations where id = '06e00000-0000-0000-0000-000000000001'),
  null, 'archiving clears the department from pending invitations');
select is(
  (select (after->>'members_cleared')::int from public.audit_logs
   where action = 'rpc:archive_department' and entity_id = '06d00000-0000-0000-0000-000000000001'),
  1, 'archive_department is recorded in the audit trail with what it cleared');

-- A new "OPS" department takes the name; restoring the old one clashes.
insert into public.departments (id, organization_id, name)
  values ('06d00000-0000-0000-0000-000000000004', '06a00000-0000-0000-0000-000000000000', 'OPS');
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000602","role":"authenticated"}';  -- Adam, owner
select throws_ok($$select public.restore_department('06d00000-0000-0000-0000-000000000001')$$,
  'P0001', 'VALIDATION_FAILED', 'restoring a department whose name is taken is refused');
select ok((public.restore_department('06d00000-0000-0000-0000-000000000003')->>'archived_at') is null,
  'the owner can restore a department');
select is(public.restore_department('06d00000-0000-0000-0000-000000000003')->>'name', 'Old',
  'restoring an active department is a no-op');
reset role;
select is((select count(*)::int from public.audit_logs where action = 'rpc:restore_department'), 1,
  'restore_department is recorded in the audit trail');

-- ══ Locations ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000605","role":"authenticated"}';  -- Max, member
select throws_ok($$select public.archive_location('06100000-0000-0000-0000-000000000001')$$,
  'P0001', 'NOT_AUTHORIZED', 'members cannot archive locations');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000609","role":"authenticated"}';  -- Zed
select throws_ok($$select public.archive_location('06100000-0000-0000-0000-000000000001')$$,
  'P0001', 'NOT_AUTHORIZED', 'another organization''s owner cannot archive locations here');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000604","role":"authenticated"}';  -- Mia, manager
select ok((public.archive_location('06100000-0000-0000-0000-000000000001')->>'archived_at') is not null,
  'managers can archive a location');
select throws_ok($$select public.restore_location('06100000-0000-0000-0000-000000000009')$$,
  'P0001', 'NOT_AUTHORIZED', 'cannot restore a location of another organization');
reset role;
insert into public.locations (organization_id, name) values ('06a00000-0000-0000-0000-000000000000', 'main OFFICE');
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000604","role":"authenticated"}';
select throws_ok($$select public.restore_location('06100000-0000-0000-0000-000000000001')$$,
  'P0001', 'VALIDATION_FAILED', 'restoring a location whose name is taken is refused');
reset role;
update public.locations set name = 'Annex' where name = 'main OFFICE';
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000000604","role":"authenticated"}';
select ok((public.restore_location('06100000-0000-0000-0000-000000000001')->>'archived_at') is null,
  'managers can restore a location once the name is free');
reset role;
select results_eq(
  $$select action, count(*)::int from public.audit_logs
    where action in ('rpc:archive_location', 'rpc:restore_location') group by action order by action$$,
  $$values ('rpc:archive_location', 1), ('rpc:restore_location', 1)$$,
  'location archive and restore are recorded in the audit trail');

select * from finish();
rollback;
