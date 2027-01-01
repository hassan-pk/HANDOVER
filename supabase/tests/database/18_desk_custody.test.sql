-- Desk: taking an item back without its holder, joiners and leavers, repairs and problems.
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

create function pg_temp.take(a int, more jsonb default '{}') returns uuid language sql as
  $f$ select public.take_back_asset(pg_temp.asset(a), '{"reason":"left","note":"Checked"}'::jsonb || more) $f$;

set local role authenticated;
select pg_temp.login('a2');
-- Bob holds 1 (a loan), 2, 3, 4; a return of 2 and a transfer of 3 to Carol wait for an answer.
select pg_temp.keep('loan', pg_temp.loan(1, 'a3', 0, 2)::text);
select pg_temp.keep('ho1', pg_temp.handover('issue', 1, 'a2', 'a3')::text);
select pg_temp.handover('issue', 2, 'a2', 'a3'), pg_temp.handover('issue', 3, 'a2', 'a3'), pg_temp.handover('issue', 4, 'a2', 'a3');
reset role;
update public.organizations set allow_peer_transfers = true where id = pg_temp.org('a');
set local role authenticated;
select pg_temp.login('a3');
select pg_temp.keep('pending', public.submit_handover(jsonb_build_object('client_id', gen_random_uuid(), 'organization_id', pg_temp.org('a'), 'type', 'transfer',
    'asset_id', pg_temp.asset(3), 'sender_member_id', pg_temp.m('a3'), 'receiver_member_id', pg_temp.m('a4'),
    'sender_ack', jsonb_build_object('client_id', gen_random_uuid(), 'condition', 'good'))) ->> 'id');

-- ══ Who may ══
select throws_ok($$select pg_temp.take(1)$$, 'P0001', 'NOT_AUTHORIZED', 'a member cannot end custody');
select pg_temp.login('b1');
select throws_ok($$select pg_temp.take(1)$$, 'P0001', 'NOT_AUTHORIZED', 'cross-org: nor can another organization''s owner');
select throws_ok($$select public.take_back_asset(gen_random_uuid(), '{"reason":"left","note":"x"}')$$, 'P0001', 'NOT_AUTHORIZED', 'an unknown asset answers the same');
select pg_temp.login('a1');
select throws_ok($$select public.set_member_status(pg_temp.m('a3'), 'removed')$$, 'P0001', 'MEMBER_HOLDS_ASSETS', 'Bob cannot be removed while he holds items');
select pg_temp.login('a2');
select throws_ok($$select pg_temp.take(1, '{"reason":"bored"}')$$, 'P0001', 'VALIDATION_FAILED', 'the reason is one of a list');
select throws_ok($$select pg_temp.take(1, '{"note":"  "}')$$, 'P0001', 'VALIDATION_FAILED', 'a note is needed');
select throws_ok($$select pg_temp.take(1, '{"condition":"shiny"}')$$, 'P0001', 'VALIDATION_FAILED', 'the condition is checked');
select throws_ok($$select pg_temp.take(5)$$, 'P0001', 'ASSET_NOT_AVAILABLE', 'nobody has the key');

-- ══ Back in stock ══
select pg_temp.keep('ov', pg_temp.take(1, '{"note":"Found on his desk","condition":"fair"}')::text);
select results_eq($$select asset_id, member_id, reason, note, condition::text, created_by_member_id from public.custody_overrides where id = pg_temp.got('ov')::uuid$$,
  $$values (pg_temp.asset(1), pg_temp.m('a3'), 'left', 'Found on his desk', 'fair', pg_temp.m('a2'))$$, 'the record says who, why and by whom');
select results_eq($$select status::text, condition::text from public.assets where id = pg_temp.asset(1)$$, $$values ('available', 'fair')$$, 'the item is in stock');
select results_eq($$select ended_at is not null, end_handover_id, end_override_id from public.asset_assignments where asset_id = pg_temp.asset(1)$$,
  $$values (true, null::uuid, pg_temp.got('ov')::uuid)$$, 'the assignment ended through the record, not a handover');
select results_eq($$select status, condition_back::text, custody_override_id from public.loans where id = pg_temp.got('loan')::uuid$$,
  $$values ('back', 'fair', pg_temp.got('ov')::uuid)$$, 'the loan ended with it');
select results_eq($$select event, actor_member_id, handover_id, details ->> 'holder_signed', details ? 'note' from public.asset_history where asset_id = pg_temp.asset(1) and event = 'taken_back'$$,
  $$values ('taken_back', pg_temp.m('a2'), pg_temp.got('ho1')::uuid, 'false', false)$$, 'history says that the holder did not sign and leaves the note out');
select is((select count(*)::int from public.asset_history where asset_id = pg_temp.asset(1) and event = 'status_changed' and handover_id is null and details ->> 'to' = 'available'), 1,
  'clients that do not know the event still see the status change');
select throws_ok($$select pg_temp.take(1)$$, 'P0001', 'ASSET_NOT_AVAILABLE', 'a second attempt finds nobody');
select pg_temp.login('a4');
select is((select count(*)::int from public.asset_history where event = 'taken_back'), 0, 'a colleague does not read about it');
select pg_temp.login('a3');
select is((select count(*)::int from public.asset_history where event = 'taken_back'), 1, 'the former holder does');
select results_eq($$select type, title from public.notifications where data ->> 'asset_id' = pg_temp.asset(1)::text and type = 'custody_ended'$$,
  $$values ('custody_ended', 'Taken back')$$, 'and is told');

-- ══ Lost, broken, and a handover that waits ══
select pg_temp.login('a2');
select pg_temp.take(2, '{"reason":"lost"}');
select is((select status::text from public.assets where id = pg_temp.asset(2)), 'lost', 'lost is lost');
select pg_temp.take(3, '{"reason":"unreachable"}');
select results_eq($$select status::text, cancel_reason from public.handovers where id = pg_temp.got('pending')::uuid$$,
  $$values ('cancelled', 'Mia Manager recorded that Bob Member no longer has this item, so it cannot be handed over.')$$, 'the waiting handover is cancelled and says why');
select throws_ok($$select public.cancel_handover(pg_temp.got('pending')::uuid)$$, 'P0001', 'HANDOVER_NOT_PENDING', 'it is final');
select pg_temp.login('a4');
select is((select count(*)::int from public.notifications where type = 'handover_cancelled'), 1, 'Carol, who was to receive it, is told');
select pg_temp.login('a2');
select pg_temp.take(4, '{"reason":"other","note":"Blade snapped","condition":"unusable"}');
select is((select status::text from public.assets where id = pg_temp.asset(4)), 'maintenance', 'something broken is not offered to the next person');

-- ══ Then the person can go ══
select pg_temp.login('a1');
select lives_ok($$select public.set_member_status(pg_temp.m('a3'), 'removed')$$, 'Bob can now be removed');
reset role;
select lives_ok($$select public.process_account_deletion(pg_temp.u('a3'))$$, 'or delete his account');
select throws_ok($$update public.custody_overrides set note = ''$$, 'P0001', 'APPEND_ONLY', 'the record cannot be edited');
select throws_ok($$delete from public.custody_overrides$$, 'P0001', 'APPEND_ONLY', 'or deleted');
select throws_ok($$update public.asset_assignments set ended_at = now(), end_override_id = pg_temp.got('ov')::uuid where false or asset_id = pg_temp.asset(1)$$,
  'P0001', 'APPEND_ONLY', 'an ended assignment stays as it is');
set local role authenticated;

-- ══ A manager's own item ══
select pg_temp.login('a1');
select pg_temp.handover('issue', 1, 'a1', 'a2');
select pg_temp.login('a2');
select throws_ok($$select pg_temp.take(1)$$, 'P0001', 'NOT_AUTHORIZED', 'a manager does not clear their own name');
select pg_temp.login('a1');
select lives_ok($$select pg_temp.take(1)$$, 'another one can');
select lives_ok($$select pg_temp.handover('issue', 1, 'a2', 'a4')$$, 'the item can be handed out again in the app');
select pg_temp.take(1);

-- ══ Joiners and leavers ══
select pg_temp.login('a2');
select pg_temp.keep('j', public.save_journey(jsonb_build_object('organization_id', pg_temp.org('a'), 'kind', 'joiner', 'person_name', 'Nina New', 'on_date', pg_temp.day(7), 'place', 'Berlin'))::text);
select public.save_journey(jsonb_build_object('organization_id', pg_temp.org('a'), 'id', pg_temp.got('j'), 'kind', 'joiner', 'person_name', 'Nina New', 'on_date', pg_temp.day(8), 'meeting_at', '2027-01-08T10:00:00+01:00', 'done_at', '2027-01-01T00:00:00Z'));
select results_eq($$select on_date, place, meeting_at, done_at from public.journeys where id = pg_temp.got('j')::uuid$$,
  $$values (pg_temp.day(8), 'Berlin', timestamptz '2027-01-08 09:00Z', null::timestamptz)$$, 'a joiner is saved and changed; only finish_journey finishes it');
select throws_ok($$select public.save_journey(jsonb_build_object('organization_id', pg_temp.org('a'), 'id', pg_temp.got('j'), 'kind', 'leaver', 'person_name', 'x', 'on_date', pg_temp.day(8)))$$, 'P0001', 'VALIDATION_FAILED', 'a joiner does not become a leaver');
select throws_ok($$select public.save_journey(jsonb_build_object('organization_id', pg_temp.org('a'), 'kind', 'leaver', 'person_name', 'x', 'on_date', pg_temp.day(8), 'member_id', pg_temp.m('b2')))$$, 'P0001', 'VALIDATION_FAILED', 'cross-org: not someone of another organization');
select throws_ok($$select public.save_journey(jsonb_build_object('organization_id', pg_temp.org('a'), 'kind', 'joiner', 'person_name', 'x', 'on_date', pg_temp.day(8), 'meeting_at', 'tomorrow'))$$, 'P0001', 'VALIDATION_FAILED', 'a time is a time');
select pg_temp.keep('k', public.save_journey_item(jsonb_build_object('journey_id', pg_temp.got('j'), 'label', 'Phone', 'asset_id', null))::text);
select is(public.save_journey_item(jsonb_build_object('journey_id', pg_temp.got('j'), 'id', pg_temp.got('k'), 'label', 'Key', 'asset_id', pg_temp.asset(5)))::text, pg_temp.got('k'), 'a kit item is chosen later');
select throws_ok($$select public.save_journey_item(jsonb_build_object('journey_id', pg_temp.got('j'), 'label', 'Key 2', 'asset_id', pg_temp.asset(5)))$$, 'P0001', 'VALIDATION_FAILED', 'an item is in a kit once');
select throws_ok($$select public.save_journey_item(jsonb_build_object('journey_id', pg_temp.got('j'), 'label', 'Van', 'asset_id', pg_temp.asset(9)))$$, 'P0001', 'ASSET_NOT_AVAILABLE', 'cross-org: not another organization''s item');
select throws_ok($$select public.save_journey_item(jsonb_build_object('journey_id', pg_temp.got('j'), 'label', 'Camera', 'asset_id', pg_temp.asset(2)))$$, 'P0001', 'ASSET_NOT_AVAILABLE', 'not a lost one');
select public.save_journey_item(jsonb_build_object('journey_id', pg_temp.got('j'), 'label', 'Badge', 'asset_id', null));
select lives_ok($$select public.remove_journey_item((select id from public.journey_items where label = 'Badge'))$$, 'a kit item is removed');
select is((select count(*)::int from public.journey_items), 1, 'one is left');
select lives_ok($$select public.finish_journey(pg_temp.got('j')::uuid)$$, 'it is finished');
select lives_ok($$select public.finish_journey(pg_temp.got('j')::uuid)$$, 'twice is fine');
select throws_ok($$select public.remove_journey_item(pg_temp.got('k')::uuid)$$, 'P0001', 'VALIDATION_FAILED', 'a finished kit does not change');

select pg_temp.handover('issue', 5, 'a2', 'a4');
select pg_temp.keep('l', public.save_journey(jsonb_build_object('organization_id', pg_temp.org('a'), 'kind', 'leaver', 'person_name', 'Carol', 'member_id', pg_temp.m('a4'), 'on_date', pg_temp.day(1)))::text);
select throws_ok($$select public.save_journey_item(jsonb_build_object('journey_id', pg_temp.got('l'), 'label', 'x', 'asset_id', null))$$, 'P0001', 'VALIDATION_FAILED', 'a leaver has no kit');
select throws_ok($$select public.finish_journey(pg_temp.got('l')::uuid)$$, 'P0001', 'MEMBER_HOLDS_ASSETS', 'nor are they done while they hold something');

-- ══ Repairs and problems ══
select pg_temp.keep('case', public.open_case(jsonb_build_object('organization_id', pg_temp.org('a'), 'asset_id', pg_temp.asset(1), 'title', 'Dented', 'condition_after', 'fair'))::text);
select results_eq($$select status, condition_before::text, condition_after::text, currency from public.asset_cases where id = pg_temp.got('case')::uuid$$, $$values ('open', 'good', 'fair', 'EUR')$$, 'a case keeps the condition before and after');
select is((select status::text || ' ' || condition::text from public.assets where id = pg_temp.asset(1)), 'available fair', 'the item has the new condition');
select throws_ok($$select public.open_case(jsonb_build_object('organization_id', pg_temp.org('a'), 'asset_id', pg_temp.asset(9), 'title', 'x'))$$, 'P0001', 'ASSET_NOT_FOUND', 'cross-org: not for another organization''s item');
select throws_ok($$select public.decide_case(pg_temp.got('case')::uuid, '{"decision":"pray"}')$$, 'P0001', 'VALIDATION_FAILED', 'an unknown decision is refused');
select throws_ok($$select public.decide_case(pg_temp.got('case')::uuid, '{"decision":"repair","cost_cents":-1}')$$, 'P0001', 'VALIDATION_FAILED', 'so is a negative cost');
select throws_ok($$select public.decide_case(pg_temp.got('case')::uuid, '{"decision":"repair","currency":"eur"}')$$, 'P0001', 'VALIDATION_FAILED', 'a currency has three capital letters');
select throws_ok($$select public.decide_case(pg_temp.got('case')::uuid, '{"decision":"repair","currency":""}')$$, 'P0001', 'VALIDATION_FAILED', 'an empty one is refused');
select throws_ok($$select public.decide_case(pg_temp.got('case')::uuid, '{"decision":"repair","supplier_id":"0d000000-0000-0000-0000-0000000000d9"}')$$, 'P0001', 'VALIDATION_FAILED', 'cross-org: not another organization''s supplier');
select public.decide_case(pg_temp.got('case')::uuid, '{"decision":"repair","note":"Door","cost_cents":64000,"currency":"CHF","supplier_id":"0d000000-0000-0000-0000-0000000000d1","due_on":"2030-01-07"}');
select public.decide_case(pg_temp.got('case')::uuid, '{"decision":"repair","cost_cents":70000}');
select results_eq($$select status, decision, decision_note, cost_cents, currency, due_on from public.asset_cases where id = pg_temp.got('case')::uuid$$,
  $$values ('decided', 'repair', 'Door', 70000::bigint, 'CHF', date '2030-01-07')$$, 'a decision can be changed; what is left out stays, the currency too');
select is((select status::text from public.assets where id = pg_temp.asset(1)), 'maintenance', 'a repair takes the item out of stock');
select throws_ok($$select public.close_case(pg_temp.got('case')::uuid, null)$$, 'P0001', 'VALIDATION_FAILED', 'closing states the condition');
select public.close_case(pg_temp.got('case')::uuid, 'good');
select is((select status::text || ' ' || condition::text from public.assets where id = pg_temp.asset(1)), 'available good', 'the repaired item is back in stock');
select throws_ok($$select public.decide_case(pg_temp.got('case')::uuid, '{"decision":"keep"}')$$, 'P0001', 'VALIDATION_FAILED', 'a closed case stays closed');

-- A reported problem becomes a case and is resolved with it.
select pg_temp.keep('h2', public.submit_handover(jsonb_build_object('client_id', gen_random_uuid(), 'organization_id', pg_temp.org('a'), 'type', 'issue',
    'asset_id', pg_temp.asset(3), 'sender_member_id', pg_temp.m('a2'), 'receiver_member_id', pg_temp.m('a4'),
    'sender_ack', jsonb_build_object('client_id', gen_random_uuid(), 'condition', 'new'))) ->> 'id');
select pg_temp.login('a4');
select public.respond_to_handover(jsonb_build_object('handover_id', pg_temp.got('h2'), 'client_id', gen_random_uuid(), 'decision', 'accepted_with_discrepancies', 'condition', 'fair',
  'discrepancies', jsonb_build_array(jsonb_build_object('type', 'damage', 'description', 'Scratched'))));
select pg_temp.login('a2');
select pg_temp.keep('d', (select id from public.handover_discrepancies)::text);
select throws_ok($$select public.open_case(jsonb_build_object('organization_id', pg_temp.org('a'), 'asset_id', pg_temp.asset(1), 'title', 'x', 'discrepancy_id', pg_temp.got('d')))$$, 'P0001', 'VALIDATION_FAILED', 'a problem belongs to its item');
select pg_temp.keep('case2', public.open_case(jsonb_build_object('organization_id', pg_temp.org('a'), 'asset_id', pg_temp.asset(3), 'title', 'Scratched', 'discrepancy_id', pg_temp.got('d')))::text);
select results_eq($$select condition_before::text, condition_after::text from public.asset_cases where id = pg_temp.got('case2')::uuid$$, $$values ('new', 'fair')$$, 'the conditions are the ones both sides recorded');
select throws_ok($$select public.open_case(jsonb_build_object('organization_id', pg_temp.org('a'), 'asset_id', pg_temp.asset(3), 'title', 'x', 'discrepancy_id', pg_temp.got('d')))$$, 'P0001', 'VALIDATION_FAILED', 'one case per problem');
select public.close_case(pg_temp.got('case2')::uuid, 'fair');
select is((select resolution_note from public.handover_discrepancies), 'Case closed: Scratched', 'the problem is resolved with the case');
select is((select status::text from public.assets where id = pg_temp.asset(3)), 'assigned', 'Carol still holds the ladder');

select * from finish();
rollback;
