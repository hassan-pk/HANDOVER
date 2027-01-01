-- Desk: people and companies, requests, bookings, loans, signing links and the ledger's part in them.
begin;
create extension if not exists pgtap with schema extensions;
select * from no_plan();

-- ── Fixture (shared by the 17–20 Desk test files) ─────────────────────────────
-- Org A (Europe/Berlin, business plan): Olivia owner, Mia manager, Bob and Carol members. Org B: Zed
-- owner, Yara manager. pg_temp.m('a3') is the member id of user a003, and so on. Assets in A: 1 Drill, 2 Camera,
-- 3 Ladder, 4 Saw, 5 Key; in B: 9 Van. Contacts: c1 Petra of company d1 (A), c9 Uwe of company d9 (B).
create temp table vars (k text primary key, v text);
grant all on vars to anon, authenticated, service_role;

create function pg_temp.u(c text) returns uuid language sql as
  $f$ select ('00000000-0000-0000-0000-00000000' || left(c, 1) || '00' || right(c, 1))::uuid $f$;
create function pg_temp.m(c text) returns uuid language sql as
  $f$ select ('0e000000-0000-0000-0000-00000000' || left(c, 1) || '00' || right(c, 1))::uuid $f$;
create function pg_temp.org(c text) returns uuid language sql as
  $f$ select ('0' || c || '000000-0000-0000-0000-000000000000')::uuid $f$;
create function pg_temp.asset(n int) returns uuid language sql as
  $f$ select ('aa000000-0000-0000-0000-00000000000' || n)::uuid $f$;
create function pg_temp.login(c text) returns void language sql as
  $f$ select set_config('request.jwt.claims', case when c is null then '{"role":"anon"}'
        else json_build_object('sub', pg_temp.u(c), 'role', 'authenticated')::text end, true) $f$;
create function pg_temp.keep(k text, v text) returns text language sql as
  $f$ insert into vars values (k, v) on conflict (k) do update set v = excluded.v returning v $f$;
create function pg_temp.got(k text) returns text language sql as $f$ select v from vars where vars.k = got.k $f$;
-- Days from today in org A's time zone.
create function pg_temp.day(n int) returns date language sql as
  $f$ select (now() at time zone 'Europe/Berlin')::date + n $f$;
-- The whole ledger path: sender submits, receiver confirms in a condition.
create function pg_temp.handover(typ text, a int, sender text, receiver text, cond text default 'good') returns uuid language plpgsql as $f$
declare h jsonb; before text := current_setting('request.jwt.claims', true);
begin
  perform pg_temp.login(sender);
  h := public.submit_handover(jsonb_build_object('client_id', gen_random_uuid(), 'organization_id', pg_temp.org('a'), 'type', typ,
    'asset_id', pg_temp.asset(a), 'sender_member_id', pg_temp.m(sender), 'receiver_member_id', pg_temp.m(receiver),
    'sender_ack', jsonb_build_object('client_id', gen_random_uuid(), 'condition', 'good')));
  perform pg_temp.login(receiver);
  perform public.respond_to_handover(jsonb_build_object('handover_id', h ->> 'id', 'client_id', gen_random_uuid(),
    'decision', 'confirmed', 'condition', cond));
  perform set_config('request.jwt.claims', before, true);
  return (h ->> 'id')::uuid;
end $f$;
create function pg_temp.loan(a int, who text, s int, d int, more jsonb default '{"book":true}') returns uuid language sql as $f$
  select public.ask_for_loan(jsonb_build_object('organization_id', pg_temp.org('a'), 'asset_id', pg_temp.asset(a),
    case when who like 'c%' then 'contact_id' else 'member_id' end,
    case when who like 'c%' then ('0c000000-0000-0000-0000-0000000000' || who)::uuid else pg_temp.m(who) end,
    'starts_on', pg_temp.day(s), 'due_on', pg_temp.day(d)) || more) $f$;
create function pg_temp.png() returns text language sql as
  $f$ select 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==' $f$;

insert into auth.users (id, email, raw_user_meta_data) values
  (pg_temp.u('a1'), 'olivia@a.test', '{"full_name":"Olivia Owner"}'), (pg_temp.u('a2'), 'mia@a.test', '{"full_name":"Mia Manager"}'),
  (pg_temp.u('a3'), 'bob@a.test', '{"full_name":"Bob Member"}'), (pg_temp.u('a4'), 'carol@a.test', '{"full_name":"Carol Member"}'),
  (pg_temp.u('b1'), 'zed@b.test', '{"full_name":"Zed Other"}'), (pg_temp.u('b2'), 'yara@b.test', '{"full_name":"Yara Other"}');
insert into public.organizations (id, name, created_by, timezone) values
  (pg_temp.org('a'), 'Org A', pg_temp.u('a1'), 'Europe/Berlin'), (pg_temp.org('b'), 'Org B', pg_temp.u('b1'), 'UTC');
insert into public.subscriptions (organization_id, tier) values (pg_temp.org('a'), 'business'), (pg_temp.org('b'), 'pro');
insert into public.organization_members (id, organization_id, user_id, role) values
  (pg_temp.m('a1'), pg_temp.org('a'), pg_temp.u('a1'), 'owner'), (pg_temp.m('a2'), pg_temp.org('a'), pg_temp.u('a2'), 'manager'),
  (pg_temp.m('a3'), pg_temp.org('a'), pg_temp.u('a3'), 'member'), (pg_temp.m('a4'), pg_temp.org('a'), pg_temp.u('a4'), 'member'),
  (pg_temp.m('b1'), pg_temp.org('b'), pg_temp.u('b1'), 'owner'), (pg_temp.m('b2'), pg_temp.org('b'), pg_temp.u('b2'), 'manager');
select pg_temp.login('a1');
insert into public.assets (id, client_id, organization_id, asset_tag, name, category) values
  (pg_temp.asset(1), gen_random_uuid(), pg_temp.org('a'), 'TL-1', 'Drill', 'Tools'), (pg_temp.asset(2), gen_random_uuid(), pg_temp.org('a'), 'CAM-2', 'Camera', 'Cameras'),
  (pg_temp.asset(3), gen_random_uuid(), pg_temp.org('a'), 'TL-3', 'Ladder', 'Tools'), (pg_temp.asset(4), gen_random_uuid(), pg_temp.org('a'), 'TL-4', 'Saw', 'Tools'),
  (pg_temp.asset(5), gen_random_uuid(), pg_temp.org('a'), 'KEY-5', 'Key', 'Keys');
select pg_temp.login('b1');
insert into public.assets (id, client_id, organization_id, asset_tag, name, category) values
  (pg_temp.asset(9), gen_random_uuid(), pg_temp.org('b'), 'VAN-9', 'Van', 'Vehicles');
insert into public.companies (id, organization_id, name, kind, created_by_member_id) values
  ('0d000000-0000-0000-0000-0000000000d1', pg_temp.org('a'), 'Klein Elektro', 'contractor', pg_temp.m('a1')),
  ('0d000000-0000-0000-0000-0000000000d9', pg_temp.org('b'), 'B Supplies', 'supplier', pg_temp.m('b1'));
insert into public.contacts (id, organization_id, company_id, name, email, created_by_member_id) values
  ('0c000000-0000-0000-0000-0000000000c1', pg_temp.org('a'), '0d000000-0000-0000-0000-0000000000d1', 'Petra Klein', 'petra@klein.test', pg_temp.m('a1')),
  ('0c000000-0000-0000-0000-0000000000c9', pg_temp.org('b'), '0d000000-0000-0000-0000-0000000000d9', 'Uwe Other', null, pg_temp.m('b1'));
-- ── End of fixture ────────────────────────────────────────────────────────────

set local role authenticated;
-- ══ People and companies ══
select pg_temp.login('a2');
select pg_temp.keep('co', public.save_company(jsonb_build_object('organization_id', pg_temp.org('a'), 'name', '  Haus Morgen ', 'kind', 'client', 'about', 'x', 'since', '2024-05-01'))::text);
select results_eq($$select name, kind, about, since from public.companies where id = pg_temp.got('co')::uuid$$,
  $$values ('Haus Morgen', 'client', 'x', date '2024-05-01')$$, 'a manager adds a company');
select lives_ok($$select public.save_company(jsonb_build_object('organization_id', pg_temp.org('a'), 'id', pg_temp.got('co'), 'name', 'Haus Morgen', 'kind', 'client', 'about', null))$$, 'and edits it');
select results_eq($$select about, since from public.companies where id = pg_temp.got('co')::uuid$$, $$values (null::text, date '2024-05-01')$$,
  'a present null clears a field, an absent key keeps it');
select public.save_company(jsonb_build_object('organization_id', pg_temp.org('a'), 'id', pg_temp.got('co'), 'archived_at', '2020-01-01T00:00:00Z'));
select is((select archived_at from public.companies where id = pg_temp.got('co')::uuid), now(), 'archiving uses the server clock');
select throws_ok($$select public.save_company(jsonb_build_object('organization_id', pg_temp.org('a'), 'name', 'X', 'kind', 'friend'))$$, 'P0001', 'VALIDATION_FAILED', 'an unknown kind is refused');
select throws_ok($$select public.save_company(jsonb_build_object('organization_id', pg_temp.org('a'), 'name', ' ', 'kind', 'client'))$$, 'P0001', 'VALIDATION_FAILED', 'a blank name is refused');
select throws_ok($$select public.save_company(jsonb_build_object('organization_id', pg_temp.org('a'), 'name', 'X', 'kind', 'client', 'since', '2024-02-31'))$$, 'P0001', 'VALIDATION_FAILED', 'an impossible date is refused');
select throws_ok($$select public.save_company(null)$$, 'P0001', 'VALIDATION_FAILED', 'a payload is needed');

select pg_temp.keep('ct', public.save_contact(jsonb_build_object('organization_id', pg_temp.org('a'), 'name', 'Tobias', 'company_id', pg_temp.got('co'), 'email', 't@h.test', 'phone', '555 1'))::text);
select public.save_contact(jsonb_build_object('organization_id', pg_temp.org('a'), 'id', pg_temp.got('ct'), 'name', 'Tobias B'));
select results_eq($$select name, company_id, email from public.contacts where id = pg_temp.got('ct')::uuid$$,
  $$values ('Tobias B', pg_temp.got('co')::uuid, 't@h.test')$$, 'a contact is added, renamed and keeps the rest');
select throws_ok($$select public.save_contact(jsonb_build_object('organization_id', pg_temp.org('a'), 'name', 'X', 'email', 'nope'))$$, 'P0001', 'VALIDATION_FAILED', 'a bad address is refused');
select throws_ok($$select public.save_contact(jsonb_build_object('organization_id', pg_temp.org('a'), 'name', 'X', 'company_id', '0d000000-0000-0000-0000-0000000000d9'))$$,
  'P0001', 'VALIDATION_FAILED', 'cross-org: a contact cannot join another organization''s company');

select isnt(public.add_contact_entry(jsonb_build_object('organization_id', pg_temp.org('a'), 'kind', 'agreement', 'title', 'Insurance', 'contact_id', pg_temp.got('ct'), 'valid_until', '2030-01-01')), null, 'an entry is added');
select isnt(public.add_contact_entry(jsonb_build_object('organization_id', pg_temp.org('a'), 'kind', 'call', 'title', 'Called', 'member_id', pg_temp.m('a3'))), null, 'also about a member');
select throws_ok($$select public.add_contact_entry(jsonb_build_object('organization_id', pg_temp.org('a'), 'kind', 'note', 'title', 'x'))$$, 'P0001', 'VALIDATION_FAILED', 'it needs a subject');
select throws_ok($$select public.add_contact_entry(jsonb_build_object('organization_id', pg_temp.org('a'), 'kind', 'note', 'title', 'x', 'contact_id', pg_temp.got('ct'), 'company_id', pg_temp.got('co')))$$, 'P0001', 'VALIDATION_FAILED', 'but only one');
select throws_ok($$select public.add_contact_entry(jsonb_build_object('organization_id', pg_temp.org('a'), 'kind', 'note', 'title', 'x', 'contact_id', '0c000000-0000-0000-0000-0000000000c9'))$$, 'P0001', 'VALIDATION_FAILED', 'cross-org: not about another organization''s contact');
select throws_ok($$select public.add_contact_entry(jsonb_build_object('organization_id', pg_temp.org('a'), 'kind', 'note', 'title', 'x', 'member_id', pg_temp.m('b1')))$$, 'P0001', 'VALIDATION_FAILED', 'cross-org: nor its members');

-- ══ Asking and booking ══
select pg_temp.login('a3');
select pg_temp.keep('ask', pg_temp.loan(2, 'a3', 1, 2, '{"purpose":"Survey"}')::text);
select results_eq($$select status, purpose, created_by_member_id from public.loans where id = pg_temp.got('ask')::uuid$$, $$values ('asked', 'Survey', pg_temp.m('a3'))$$, 'a member asks for an item');
select throws_ok($$select pg_temp.loan(2, 'a3', 1, 2)$$, 'P0001', 'NOT_AUTHORIZED', 'a member cannot book');
select throws_ok($$select pg_temp.loan(2, 'a4', 1, 2, '{}')$$, 'P0001', 'NOT_AUTHORIZED', 'nor ask for a colleague');
select throws_ok($$select pg_temp.loan(2, 'c1', 1, 2, '{}')$$, 'P0001', 'NOT_AUTHORIZED', 'nor for a contact');
select throws_ok($$select public.move_loan(pg_temp.got('ask')::uuid, 'approved')$$, 'P0001', 'NOT_AUTHORIZED', 'nor approve their own request');
select throws_ok($$select public.extend_loan(pg_temp.got('ask')::uuid, pg_temp.day(9))$$, 'P0001', 'NOT_AUTHORIZED', 'nor extend it');
-- Withdrawing one's own request.
select pg_temp.keep('own', pg_temp.loan(5, 'a3', 1, 2, '{}')::text);
select throws_ok(format($$select public.move_loan(pg_temp.got('own')::uuid, %L)$$, s), 'P0001', 'NOT_AUTHORIZED', 'a member cannot move their request to ' || s)
from unnest(array['approved', 'ready', 'out', 'back', 'declined', 'asked', 'sold']) s;
select throws_ok($$select public.move_loan(pg_temp.got('own')::uuid, 'cancelled', jsonb_build_object('asset_id', pg_temp.asset(1)))$$, 'P0001', 'NOT_AUTHORIZED', 'nor change its item on the way');
select throws_ok($$select public.move_loan(pg_temp.got('own')::uuid, 'cancelled', '{"note":"x"}')$$, 'P0001', 'NOT_AUTHORIZED', 'nor write the office''s note');
select pg_temp.login('a4');
select throws_ok($$select public.move_loan(pg_temp.got('own')::uuid, 'cancelled')$$, 'P0001', 'NOT_AUTHORIZED', 'a colleague cannot withdraw it');
select pg_temp.login('b1');
select throws_ok($$select public.move_loan(pg_temp.got('own')::uuid, 'cancelled')$$, 'P0001', 'NOT_AUTHORIZED', 'cross-org: nor another organization''s owner');
select pg_temp.login('a3');
select lives_ok($$select public.move_loan(pg_temp.got('own')::uuid, 'cancelled', '{}')$$, 'the member withdraws it');
select is((select status from public.loans where id = pg_temp.got('own')::uuid), 'cancelled', 'it is cancelled');
select throws_ok($$select public.move_loan(pg_temp.got('own')::uuid, 'cancelled')$$, 'P0001', 'NOT_AUTHORIZED', 'once');
select pg_temp.login('a2');
select pg_temp.keep('own', pg_temp.loan(5, 'a3', 1, 2)::text);
select pg_temp.login('a3');
select throws_ok($$select public.move_loan(pg_temp.got('own')::uuid, 'cancelled')$$, 'P0001', 'NOT_AUTHORIZED', 'an approved loan is for the office to cancel');
select pg_temp.login('a2');
select public.move_loan(pg_temp.got('own')::uuid, 'ready');
select pg_temp.login('a3');
select throws_ok($$select public.move_loan(pg_temp.got('own')::uuid, 'cancelled')$$, 'P0001', 'NOT_AUTHORIZED', 'so is one that is ready');
select pg_temp.login('a2');
select public.move_loan(pg_temp.got('own')::uuid, 'cancelled');
select pg_temp.login('a3');
select throws_ok($$select public.create_loan_link(pg_temp.got('ask')::uuid, 'out')$$, 'P0001', 'NOT_AUTHORIZED', 'nor create links');
select throws_ok($$select public.save_contact(jsonb_build_object('organization_id', pg_temp.org('a'), 'name', 'X'))$$, 'P0001', 'NOT_AUTHORIZED', 'nor save contacts');

select pg_temp.login('a2');
select throws_ok($$select pg_temp.loan(2, 'a4', -5, -1)$$, 'P0001', 'VALIDATION_FAILED', 'days that are over are refused');
select throws_ok($$select pg_temp.loan(2, 'a4', 3, 2)$$, 'P0001', 'VALIDATION_FAILED', 'the last day is not before the first');
select throws_ok($$select pg_temp.loan(9, 'a4', 3, 4)$$, 'P0001', 'ASSET_NOT_FOUND', 'cross-org: an item of another organization is unknown');
select throws_ok($$select pg_temp.loan(2, 'b2', 3, 4)$$, 'P0001', 'VALIDATION_FAILED', 'cross-org: so are its members');
select throws_ok($$select pg_temp.loan(2, 'c9', 3, 4)$$, 'P0001', 'VALIDATION_FAILED', 'cross-org: and its contacts');
select throws_ok($$select pg_temp.loan(2, 'a4', 3, 4, '{"book":"yes"}')$$, 'P0001', 'VALIDATION_FAILED', 'book is a boolean');
select lives_ok($$select pg_temp.loan(2, 'a4', 2, 3, '{}')$$, 'two requests may overlap: a request reserves nothing');
select pg_temp.keep('book', pg_temp.loan(2, 'a4', 4, 6)::text);
select is((select status from public.loans where id = pg_temp.got('book')::uuid), 'approved', 'a manager books at once');
select throws_ok($$select pg_temp.loan(2, 'a3', 6, 7)$$, 'P0001', 'LOAN_CONFLICT', 'sharing one day is a conflict');
select pg_temp.keep('wish', pg_temp.loan(2, 'a3', 6, 7, '{}')::text);
select is((select status from public.loans where id = pg_temp.got('wish')::uuid), 'asked', 'asking for taken days is allowed');
select throws_ok($$select public.move_loan(pg_temp.got('wish')::uuid, 'approved')$$, 'P0001', 'LOAN_CONFLICT', 'but not approving it');
select public.move_loan(pg_temp.got('wish')::uuid, 'declined');
select lives_ok($$select pg_temp.loan(2, 'c1', 7, 8)$$, 'the day after is free');
select throws_ok($$select public.extend_loan(pg_temp.got('book')::uuid, pg_temp.day(7))$$, 'P0001', 'LOAN_CONFLICT', 'extending into the next booking is a conflict');
select lives_ok($$select public.extend_loan(pg_temp.got('book')::uuid, pg_temp.day(5))$$, 'shortening is fine');
select throws_ok($$select public.extend_loan(pg_temp.got('book')::uuid, pg_temp.day(3))$$, 'P0001', 'VALIDATION_FAILED', 'but not to before it starts');

-- ══ Moving along the line ══
select lives_ok($$select public.move_loan(pg_temp.got('ask')::uuid, 'approved', '{"note":"Sure"}')$$, 'a request is approved');
select is((select note from public.loans where id = pg_temp.got('ask')::uuid), 'Sure', 'with a note');
select throws_ok($$select public.move_loan((select id from public.loans where status = 'asked'), 'approved')$$, 'P0001', 'LOAN_CONFLICT', 'the overlapping one can no longer be');
select lives_ok($$select public.move_loan((select id from public.loans where status = 'asked'), 'approved', jsonb_build_object('asset_id', pg_temp.asset(3)))$$, 'unless another item is offered');
select is((select count(*)::int from public.loans where asset_id = pg_temp.asset(3) and status = 'approved'), 1, 'which is now booked');
select throws_ok($$select public.move_loan(pg_temp.got('ask')::uuid, 'approved', jsonb_build_object('asset_id', pg_temp.asset(9)))$$, 'P0001', 'ASSET_NOT_FOUND', 'cross-org: not with another organization''s item');
select throws_ok($$select public.move_loan(pg_temp.got('ask')::uuid, 'out')$$, 'P0001', 'LOAN_NEEDS_HANDOVER', 'a staff loan goes out in the app');
select throws_ok($$select public.move_loan(pg_temp.got('ask')::uuid, 'back')$$, 'P0001', 'LOAN_NEEDS_HANDOVER', 'and comes back in the app');
select throws_ok($$select public.create_loan_link(pg_temp.got('ask')::uuid, 'out')$$, 'P0001', 'LOAN_NEEDS_HANDOVER', 'members do not sign through a link');
select throws_ok($$select public.move_loan(pg_temp.got('ask')::uuid, 'declined')$$, 'P0001', 'LOAN_STATE', 'an approved loan is not declined');
select throws_ok($$select public.move_loan(pg_temp.got('ask')::uuid, 'sold')$$, 'P0001', 'VALIDATION_FAILED', 'an unknown step is refused');
select lives_ok($$select public.move_loan(pg_temp.got('ask')::uuid, 'ready')$$, 'approved to ready');
select lives_ok($$select public.move_loan(pg_temp.got('ask')::uuid, 'approved')$$, 'and back to approved');
select lives_ok($$select public.move_loan(pg_temp.got('ask')::uuid, 'asked')$$, 'and to asked');
select lives_ok($$select public.move_loan(pg_temp.got('ask')::uuid, 'declined', '{"note":"Sorry"}')$$, 'a request is declined');
select throws_ok($$select public.move_loan(pg_temp.got('ask')::uuid, 'approved')$$, 'P0001', 'LOAN_STATE', 'which is final');
select throws_ok($$select public.extend_loan(pg_temp.got('ask')::uuid, pg_temp.day(9))$$, 'P0001', 'LOAN_STATE', 'and cannot be extended');
select lives_ok($$select public.move_loan(pg_temp.got('book')::uuid, 'cancelled')$$, 'a booking is cancelled');

-- ══ The ledger moves staff loans ══
select pg_temp.keep('staff', pg_temp.loan(1, 'a3', 0, 2)::text);
select pg_temp.keep('later', pg_temp.loan(1, 'a4', 5, 6)::text);
select pg_temp.keep('ho', pg_temp.handover('issue', 1, 'a2', 'a3', 'fair')::text);
select results_eq($$select status, condition_out::text, handover_id, out_at is not null from public.loans where id = pg_temp.got('staff')::uuid$$,
  $$values ('out', 'fair', pg_temp.got('ho')::uuid, true)$$, 'an issue in the app starts the matching loan');
select is((select status from public.loans where id = pg_temp.got('later')::uuid), 'approved', 'someone else''s booking is untouched');
select pg_temp.handover('return', 1, 'a3', 'a2', 'good');
select results_eq($$select status, condition_back::text, return_handover_id is not null from public.loans where id = pg_temp.got('staff')::uuid$$,
  $$values ('back', 'good', true)$$, 'the return ends it');
select pg_temp.handover('issue', 1, 'a2', 'a4');
select is((select status from public.loans where id = pg_temp.got('later')::uuid), 'approved', 'a booking that starts in five days does not start today');
select pg_temp.handover('return', 1, 'a4', 'a2');
select public.move_loan(pg_temp.got('later')::uuid, 'ready');
select pg_temp.handover('issue', 1, 'a2', 'a4');
select is((select status from public.loans where id = pg_temp.got('later')::uuid), 'out', 'unless it was set aside for them');
reset role;
update public.organizations set allow_peer_transfers = true where id = pg_temp.org('a');
set local role authenticated;
select pg_temp.handover('transfer', 1, 'a4', 'a3');
select is((select status from public.loans where id = pg_temp.got('later')::uuid), 'back', 'giving the item to a colleague ends the loan too');
select pg_temp.handover('return', 1, 'a3', 'a2');

-- ══ Late loans ══
select pg_temp.keep('late', pg_temp.loan(4, 'a3', 0, 1)::text);
select pg_temp.handover('issue', 4, 'a2', 'a3');
reset role;
update public.loans set starts_on = pg_temp.day(-9), due_on = pg_temp.day(-3) where id = pg_temp.got('late')::uuid;
set local role authenticated;
select throws_ok($$select pg_temp.loan(4, 'a4', 30, 31)$$, 'P0001', 'LOAN_CONFLICT', 'a late loan blocks every later day');
select lives_ok($$select public.extend_loan(pg_temp.got('late')::uuid, pg_temp.day(1))$$, 'it can be extended');
select lives_ok($$select pg_temp.loan(4, 'a4', 30, 31)$$, 'and then blocks only its days');
select throws_ok($$select public.move_loan((select id from public.loans where asset_id = pg_temp.asset(4) and status = 'approved'), 'ready')$$, 'P0001', 'ASSET_NOT_AVAILABLE', 'an item that is out cannot be set aside');

-- ══ Concurrency backstop ══
reset role;
select throws_ok($$insert into public.loans (organization_id, asset_id, member_id, status, starts_on, due_on, created_by_member_id)
  values (pg_temp.org('a'), pg_temp.asset(4), pg_temp.m('a4'), 'approved', pg_temp.day(31), pg_temp.day(40), pg_temp.m('a2'))$$,
  '23P01', null, 'the database itself refuses overlapping bookings');

-- ══ A member who leaves ══
set local role authenticated;
select pg_temp.login('a1');
select public.set_member_status(pg_temp.m('a4'), 'removed');
select is((select count(*)::int from public.loans where member_id = pg_temp.m('a4') and status in ('asked', 'approved', 'ready')), 0, 'bookings of a removed member are cancelled');
select throws_ok($$select pg_temp.loan(3, 'a4', 50, 51)$$, 'P0001', 'VALIDATION_FAILED', 'and they cannot be given new ones');

-- ══ Open requests are limited for members ══
select pg_temp.login('a3');
select lives_ok($$select pg_temp.loan(5, 'a3', n, n, '{}') from generate_series(1, 20) n$$, 'twenty requests are fine');
select throws_ok($$select pg_temp.loan(5, 'a3', 40, 40, '{}')$$, 'P0001', 'RATE_LIMITED', 'then a member has to wait');

select * from finish();
rollback;
