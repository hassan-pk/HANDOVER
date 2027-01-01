-- Desk: desk_data answers the contract (web/src/desk/types.ts), and no table or function crosses organizations or roles.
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

-- Keys of an object, or of every object in an array, as one sorted list.
create function pg_temp.keys(j jsonb) returns text language sql as $f$
  select string_agg(distinct k, ' ' order by k) from jsonb_array_elements(case when jsonb_typeof(j) = 'array' then j else jsonb_build_array(j) end) e, jsonb_object_keys(e) k $f$;

-- One row in every table of both organizations.
set local role authenticated;
select pg_temp.login('a2');
select pg_temp.keep('staff', pg_temp.loan(1, 'a3', 0, 2)::text), pg_temp.keep('guest', pg_temp.loan(2, 'c1', 0, 2)::text), pg_temp.keep('mine', pg_temp.loan(3, 'a4', 4, 5)::text);
select pg_temp.handover('issue', 1, 'a2', 'a3');
select public.sign_loan_link(public.create_loan_link(pg_temp.got('guest')::uuid, 'out') ->> 'token', jsonb_build_object('name', 'Petra', 'signature', pg_temp.png(), 'condition', 'good'));
select public.add_contact_entry(jsonb_build_object('organization_id', pg_temp.org('a'), 'kind', 'note', 'title', 'Hi', 'contact_id', '0c000000-0000-0000-0000-0000000000c1'));
select pg_temp.keep('j', public.save_journey(jsonb_build_object('organization_id', pg_temp.org('a'), 'kind', 'joiner', 'person_name', 'Nina', 'on_date', pg_temp.day(3)))::text);
select pg_temp.keep('ji', public.save_journey_item(jsonb_build_object('journey_id', pg_temp.got('j'), 'label', 'Key', 'asset_id', pg_temp.asset(5)))::text);
select pg_temp.keep('case', public.open_case(jsonb_build_object('organization_id', pg_temp.org('a'), 'asset_id', pg_temp.asset(4), 'title', 'Blunt'))::text);
select public.decide_case(pg_temp.got('case')::uuid, '{"decision":"repair","currency":"CHF","cost_cents":100}');
select pg_temp.handover('issue', 5, 'a2', 'a3');
select public.take_back_asset(pg_temp.asset(5), '{"reason":"left","note":"x"}');
update public.assets set warranty_until = '2030-06-30' where id = pg_temp.asset(3);

-- ══ The contract ══
select pg_temp.keep('desk', public.desk_data(pg_temp.org('a'))::text);
select is(pg_temp.keys(pg_temp.got('desk')::jsonb),
  'cases companies contacts entries former_staff items journeys loans me organization_name signatures staff take_backs time_zone today', 'DeskData');
select is(pg_temp.keys(pg_temp.got('desk')::jsonb -> k), want, 'keys of ' || k) from (values
  ('me', 'department email member_id name role title'),
  ('staff', 'department email member_id name role title'),
  ('companies', 'about archived_at id kind name since'),
  ('contacts', 'company_id email id name phone title'),
  ('items', 'category condition held_since holder_contact_id holder_member_id id location_name name qr_token status tag warranty_until'),
  ('loans', 'asset_id back_at condition_back condition_out contact_id created_at created_by_member_id due_on handover_id id member_id note out_at purpose starts_on status'),
  ('entries', 'body company_id contact_id created_by_member_id happened_at id kind member_id title valid_until'),
  ('journeys', 'done_at id kind kit meeting_at member_id on_date person_name place'),
  ('cases', 'asset_id closed_at condition_after condition_before cost_cents currency decision decision_note discrepancy_id due_on id opened_at status story supplier_id title'),
  ('take_backs', 'asset_id condition created_at created_by_member_id id member_id note reason'),
  ('signatures', 'condition id kind loan_id note signature signed_at signed_name')) x(k, want);
select is(pg_temp.got('desk')::jsonb ->> 'today', pg_temp.day(0)::text, 'today is the day in the organization''s time zone');
select results_eq($$select x ->> 'name', x ->> 'status', (x ->> 'holder_member_id')::uuid, x ->> 'holder_contact_id', x ->> 'held_since' is not null from jsonb_array_elements(pg_temp.got('desk')::jsonb -> 'items') x order by 1$$,
  $$values ('Camera', 'assigned', null::uuid, '0c000000-0000-0000-0000-0000000000c1', true), ('Drill', 'assigned', pg_temp.m('a3'), null, true),
           ('Key', 'available', null, null, false), ('Ladder', 'available', null, null, false), ('Saw', 'maintenance', null, null, false)$$, 'items say who has them, inside or outside');
select is((select x ->> 'qr_token' from jsonb_array_elements(pg_temp.got('desk')::jsonb -> 'items') x where x ->> 'name' = 'Drill'), (select qr_token from public.assets where id = pg_temp.asset(1)), 'managers get the label''s token');
select is(pg_temp.got('desk')::jsonb -> 'cases' -> 0 ->> 'currency', 'CHF', 'a case has the currency that was entered');
select is(pg_temp.got('desk')::jsonb -> 'journeys' -> 0 -> 'kit', jsonb_build_array(jsonb_build_object('id', pg_temp.got('ji'), 'label', 'Key', 'asset_id', pg_temp.asset(5))), 'a joiner has a kit');
select is(pg_temp.got('desk')::jsonb -> 'signatures' -> 0 ->> 'signature', pg_temp.png(), 'the signature is there');

-- An archived item appears only where a record needs its name, and cannot be lent.
update public.assets set status = 'available' where id = pg_temp.asset(4);
update public.assets set archived_at = now() where id in (pg_temp.asset(3), pg_temp.asset(4));
select public.move_loan(pg_temp.got('mine')::uuid, 'cancelled');
select is((select x ->> 'status' from jsonb_array_elements(public.desk_data(pg_temp.org('a')) -> 'items') x where x ->> 'name' = 'Saw'), 'retired', 'archived, but named by a case');
-- People who left keep their name.
select pg_temp.login('a1');
select public.set_member_status(pg_temp.m('a4'), 'removed');
select results_eq($$select x ->> 'name' from jsonb_array_elements(public.desk_data(pg_temp.org('a')) -> 'former_staff') x$$, $$values ('Carol Member')$$, 'former members are apart');
select is(jsonb_array_length(public.desk_data(pg_temp.org('a')) -> 'staff'), 3, 'staff are the active ones');

-- ══ A plain member ══
select pg_temp.login('a3');
select pg_temp.keep('bob', public.desk_data(pg_temp.org('a'))::text);
select is(pg_temp.keys(pg_temp.got('bob')::jsonb), pg_temp.keys(pg_temp.got('desk')::jsonb), 'a member gets the same shape');
select results_eq($$select (x ->> 'id')::uuid from jsonb_array_elements(pg_temp.got('bob')::jsonb -> 'loans') x$$, $$values (pg_temp.got('staff')::uuid)$$, 'with their own loans');
select is(pg_temp.got('bob')::jsonb -> 'staff', jsonb_build_array(pg_temp.got('bob')::jsonb -> 'me'), 'themselves');
select results_eq($$select x ->> 'name', (x ->> 'holder_member_id')::uuid, x ->> 'holder_contact_id', x ? 'qr_token' from jsonb_array_elements(pg_temp.got('bob')::jsonb -> 'items') x where x ->> 'status' = 'assigned' order by 1$$,
  $$values ('Camera', null::uuid, null::text, false), ('Drill', pg_temp.m('a3'), null, false)$$, 'the items, without who else has them and without label tokens');
select is(pg_temp.got('bob')::jsonb -> k, '[]'::jsonb, 'no ' || k) from unnest(array['companies', 'contacts', 'entries', 'journeys', 'cases', 'take_backs', 'signatures', 'former_staff']) k;
select results_eq($$select id from public.loans$$, $$values (pg_temp.got('staff')::uuid)$$, 'the table shows a member their own loans only');

-- ══ Tables: one organization never sees another, a member sees nothing but own loans ══
create function pg_temp.visible(t text) returns int language plpgsql as $f$
declare n int; begin execute format('select count(*) from (select id from public.%I) x', t) into n; return n; end $f$;
select pg_temp.login('a2');
select cmp_ok(pg_temp.visible(t), '>', 0, 'a manager reads ' || t) from unnest(array['companies', 'contacts', 'contact_entries', 'loans', 'loan_links', 'loan_signatures', 'journeys', 'journey_items', 'custody_overrides', 'asset_cases']) t;
select is((select count(*)::int from public.companies where organization_id <> pg_temp.org('a')), 0, 'but only of their own organization');
select pg_temp.login('a3');
select is(pg_temp.visible(t), 0, 'a member does not read ' || t) from unnest(array['companies', 'contacts', 'contact_entries', 'loan_links', 'loan_signatures', 'journeys', 'journey_items', 'custody_overrides', 'asset_cases']) t;
select pg_temp.login('b1');
select is(pg_temp.visible(t), case when t in ('companies', 'contacts') then 1 else 0 end, 'cross-org: the owner of B reads no ' || t || ' of A') from unnest(array['companies', 'contacts', 'contact_entries', 'loans', 'loan_links', 'loan_signatures', 'journeys', 'journey_items', 'custody_overrides', 'asset_cases']) t;
reset role;
select ok(not has_table_privilege(r, 'public.' || t, 'INSERT') and not has_table_privilege(r, 'public.' || t, 'UPDATE') and not has_table_privilege(r, 'public.' || t, 'DELETE')
    and not has_table_privilege(r, 'public.' || t, 'TRUNCATE'), r || ' cannot write ' || t)
from unnest(array['companies', 'contacts', 'contact_entries', 'loans', 'loan_links', 'loan_signatures', 'journeys', 'journey_items', 'custody_overrides', 'asset_cases', 'early_access_requests', 'platform_admins']) t,
     unnest(array['anon', 'authenticated', 'service_role']) r;

-- ══ Functions: another organization's owner (Zed) and an unknown id get the same refusal ══
set local role authenticated;
create function pg_temp.refused(q text) returns text language plpgsql as $f$
declare d text; begin execute q; return 'allowed'; exception when others then get stacked diagnostics d = pg_exception_detail; return sqlerrm || ' ' || d; end $f$;
create temp table calls (q text);
grant all on calls to authenticated;
insert into calls values
  ('select public.desk_data(%2$L)'),
  ('select public.save_company(jsonb_build_object(''organization_id'', %2$L, ''name'', ''x'', ''kind'', ''client''))'),
  ('select public.save_contact(jsonb_build_object(''organization_id'', %2$L, ''name'', ''x''))'),
  ('select public.add_contact_entry(jsonb_build_object(''organization_id'', %2$L, ''kind'', ''note'', ''title'', ''x'', ''contact_id'', ''0c000000-0000-0000-0000-0000000000c1''))'),
  ('select public.ask_for_loan(jsonb_build_object(''organization_id'', %2$L))'),
  ('select public.move_loan(%1$L, ''cancelled'')'), ('select public.extend_loan(%1$L, current_date + 1)'), ('select public.create_loan_link(%1$L, ''back'')'),
  ('select public.save_journey(jsonb_build_object(''organization_id'', %2$L, ''kind'', ''joiner'', ''person_name'', ''x'', ''on_date'', ''2030-01-01''))'),
  ('select public.save_journey_item(jsonb_build_object(''journey_id'', %1$L, ''label'', ''x''))'), ('select public.save_journey_item(jsonb_build_object(''id'', %1$L, ''label'', ''x''))'),
  ('select public.remove_journey_item(%1$L)'), ('select public.finish_journey(%1$L)'), ('select public.take_back_asset(%1$L, ''{"reason":"left"}'')'),
  ('select public.open_case(jsonb_build_object(''organization_id'', %2$L, ''asset_id'', %1$L, ''title'', ''x''))'),
  ('select public.erase_contact(%1$L)'), ('select public.decide_case(%1$L, ''{"decision":"keep"}'')'), ('select public.close_case(%1$L, ''good'')');
create temp table targets as select q, id from calls, lateral (select case when q ~ 'loan' then pg_temp.got('guest') when q ~ '''id''' or q ~ 'remove' then pg_temp.got('ji') when q ~ 'journey' then pg_temp.got('j')
                                 when q ~ 'erase' then '0c000000-0000-0000-0000-0000000000c1' when q ~ 'take_back' then pg_temp.asset(1)::text when q ~ 'open_case' then pg_temp.asset(1)::text else pg_temp.got('case') end as id) x;
select pg_temp.login('b1');
select is(pg_temp.refused(format(q, id, pg_temp.org('a'))), pg_temp.refused(format(q, gen_random_uuid(), gen_random_uuid())), 'cross-org and unknown look alike: ' || left(q, 60))
from targets;
select matches(pg_temp.refused(format(q, id, pg_temp.org('a'))), '^NOT_AUTHORIZED', 'cross-org: refused: ' || left(q, 60)) from targets;
-- Zed in his own organization with ids of A.
select throws_ok($$select public.save_company(jsonb_build_object('organization_id', pg_temp.org('b'), 'id', '0d000000-0000-0000-0000-0000000000d1', 'name', 'x', 'kind', 'client'))$$, 'P0001', 'VALIDATION_FAILED', 'cross-org: a company of A is unknown in B');
select throws_ok($$select public.save_contact(jsonb_build_object('organization_id', pg_temp.org('b'), 'id', '0c000000-0000-0000-0000-0000000000c1', 'name', 'x'))$$, 'P0001', 'VALIDATION_FAILED', 'so is a contact');
select throws_ok($$select public.save_journey(jsonb_build_object('organization_id', pg_temp.org('b'), 'id', pg_temp.got('j'), 'kind', 'joiner', 'person_name', 'x', 'on_date', '2030-01-01'))$$, 'P0001', 'VALIDATION_FAILED', 'and a joiner');
select is((select string_agg(x ->> 'name', ',') from jsonb_array_elements(public.desk_data(pg_temp.org('b')) -> 'items') x), 'Van', 'B''s Desk has B''s items');
select ok(public.desk_data(pg_temp.org('b'))::text !~ 'Petra|Drill|Klein|Olivia', 'and nothing of A');
-- A member of A.
select pg_temp.login('a3');
select matches(pg_temp.refused(format(q, pg_temp.asset(1), pg_temp.org('a'))), '^NOT_AUTHORIZED', 'a member may not: ' || left(q, 60)) from calls where q !~ 'desk_data|ask_for_loan';
-- Without an account.
reset role;
select is((select string_agg(p.proname, ' ' order by p.proname) from pg_proc p join pg_namespace n on n.oid = p.pronamespace
   where n.nspname = 'public' and has_function_privilege('anon', p.oid, 'EXECUTE') and p.proname ~ 'loan|company|contact|journey|case|take_back|desk|hq|early|platform'),
  'loan_link_view request_early_access sign_loan_link', 'only three functions work without signing in');
select is((select string_agg(p.proname, ' ') from pg_proc p join pg_namespace n on n.oid = p.pronamespace
   where n.nspname = 'private' and p.prosecdef and (has_function_privilege('anon', p.oid, 'EXECUTE') or has_function_privilege('authenticated', p.oid, 'EXECUTE'))
     and p.proname ~ 'loan|desk|journey|case|staff_json|limit|address|returned|platform|org_today|borrower' and p.proname <> 'plan_limit'), null, 'no helper is callable');

select * from finish();
rollback;
