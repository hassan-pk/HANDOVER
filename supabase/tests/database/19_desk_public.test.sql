-- Desk: what works without an account (guest signing, early access) and the owner console.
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

create function pg_temp.sign(tok text, more jsonb default '{}') returns jsonb language sql as
  $f$ select public.sign_loan_link(tok, jsonb_build_object('name', 'Petra Klein', 'signature', pg_temp.png(), 'condition', 'good') || more) $f$;
create function pg_temp.link(kind text) returns text language sql as
  $f$ select public.create_loan_link(pg_temp.got('loan')::uuid, kind) ->> 'token' $f$;

set local role authenticated;
select pg_temp.login('a2');
select pg_temp.keep('loan', pg_temp.loan(1, 'c1', 0, 3, '{}')::text);
select throws_ok($$select pg_temp.link('out')$$, 'P0001', 'LOAN_STATE', 'a request has no link yet');
select public.move_loan(pg_temp.got('loan')::uuid, 'approved');
select throws_ok($$select pg_temp.link('back')$$, 'P0001', 'LOAN_STATE', 'nothing to return yet');
select throws_ok($$select public.move_loan(pg_temp.got('loan')::uuid, 'out')$$, 'P0001', 'LOAN_STATE', 'an outside borrower signs first');
select pg_temp.keep('old', pg_temp.link('out'));
select pg_temp.keep('tok', pg_temp.link('out'));
select is(length(pg_temp.got('tok')), 32, 'the token has 192 bits');
select results_eq($$select expires_at, revoked_at from public.loan_links order by revoked_at nulls last$$,
  $$values (now() + interval '14 days', now()), (now() + interval '14 days', null)$$, 'a new link ends the one before; both last 14 days');
select throws_ok($$select token_hash from public.loan_links$$, '42501', null, 'not even managers read the hash');
reset role;
select is((select count(*)::int from public.loan_links where token_hash = encode(extensions.digest(pg_temp.got('tok'), 'sha256'), 'hex')), 1, 'only the SHA-256 is stored');
select is((select count(*)::int from public.audit_logs where after ? 'token_hash' or after::text like '%' || pg_temp.got('tok') || '%'), 0, 'and neither is audited');

-- ══ A guest looks ══
set local role anon;
select pg_temp.login(null);
select is(public.loan_link_view(pg_temp.got('tok')), jsonb_build_object('kind', 'out', 'organization_name', 'Org A', 'item_name', 'Drill', 'item_tag', 'TL-1',
  'category', 'Tools', 'condition', 'good', 'lender_name', 'Mia Manager', 'borrower_name', 'Petra Klein', 'due_on', pg_temp.day(3), 'signed_at', null),
  'a guest sees exactly GuestView');
select set_config('response.status', '', true);
select pg_temp.keep('invalid', public.loan_link_view('AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA')::text);
select is(pg_temp.got('invalid')::jsonb - 'details', '{"code":"P0001","message":"LINK_INVALID","hint":null}', 'an unknown token is an error body');
select is(current_setting('response.status'), '400', 'with status 400, so that the attempt still counts');
select is(public.loan_link_view(x)::text, pg_temp.got('invalid'), 'the same answer for: ' || coalesce(left(x, 10), 'null'))
from unnest(array[null, '', 'x', repeat('a', 5000), '''; drop table loans --', pg_temp.got('old')]) x;
select throws_ok($$select * from public.loans$$, '42501', null, 'a guest reads no table');
select throws_ok($$select * from public.loan_links$$, '42501', null, 'not the links either');
select throws_ok($$select public.desk_data(pg_temp.org('a'))$$, '42501', null, 'nor the Desk');

-- ══ A guest signs ══
select is(pg_temp.sign(pg_temp.got('tok'), x) ->> 'message', 'VALIDATION_FAILED', 'refused: ' || left(x::text, 40)) from unnest(array[
  '{"name":" "}', '{"name":5}', '{"condition":"shiny"}', '{"condition":null}', '{"signature":"data:text/html;base64,AAAA"}', '{"signature":"data:image/png;base64,AAAA"}',
  jsonb_build_object('note', repeat('x', 1001)), jsonb_build_object('name', repeat('x', 121)),
  jsonb_build_object('signature', 'data:image/png;base64,iVBORw0KGgo' || repeat('A', 82000)), jsonb_build_object('extra', repeat('x', 120000))]::jsonb[]) x;
select is(pg_temp.sign('AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA') ->> 'message', 'LINK_INVALID', 'an unknown token signs nothing');
reset role;
select is((select status from public.loans), 'approved', 'until they sign, nothing moved');
select is((select status::text from public.assets where id = pg_temp.asset(1)), 'available', 'and the item is in stock');
set local role anon;
select is(pg_temp.sign(pg_temp.got('tok'), '{"note":"Case is scratched","condition":"fair"}'), jsonb_build_object('signed_at', now()), 'the guest signs');
select is(pg_temp.sign(pg_temp.got('tok')) ->> 'message', 'LINK_USED', 'once');
select is(public.loan_link_view(pg_temp.got('tok')) ->> 'signed_at', to_jsonb(now()) #>> '{}', 'the link then shows when it was signed');
reset role;
select results_eq($$select status, condition_out::text, out_at from public.loans$$, $$values ('out', 'fair', now())$$, 'the loan is out');
select results_eq($$select signed_name, kind, condition::text, note, signature from public.loan_signatures$$, $$values ('Petra Klein', 'out', 'fair', 'Case is scratched', pg_temp.png())$$, 'the signature is kept');
select is((select count(*)::int from public.audit_logs where after ? 'signature'), 0, 'the image is not audited');
select throws_ok($$update public.loan_signatures set note = null$$, 'P0001', 'APPEND_ONLY', 'signatures are append-only');

-- ══ Outside custody and everything that existed before ══
select results_eq($$select status::text, condition::text from public.assets where id = pg_temp.asset(1)$$, $$values ('assigned', 'fair')$$, 'phones show the item as assigned');
select is((select count(*)::int from public.asset_assignments), 0, 'without an assignment');
set local role authenticated;
select pg_temp.login('a2');
select results_eq($$select holder_member_id, holder_name, status::text from public.report_assets(pg_temp.org('a')) where asset_id = pg_temp.asset(1)$$, $$values (null::uuid, null::text, 'assigned')$$, 'the report names no holder');
select is((public.dashboard_summary(pg_temp.org('a')) ->> 'assigned')::int, 1, 'the dashboard counts it as assigned');
select is((select sum(assets_held)::int from public.report_members(pg_temp.org('a'))), 0, 'nobody of the team holds it');
select throws_ok($$select pg_temp.handover('issue', 1, 'a2', 'a3')$$, 'P0001', 'ASSET_NOT_AVAILABLE', 'it cannot be issued');
select throws_ok($$select pg_temp.handover('return', 1, 'a3', 'a2')$$, 'P0001', 'SENDER_NOT_HOLDER', 'or returned by someone who does not have it');
select throws_ok($$update public.assets set status = 'available' where id = pg_temp.asset(1)$$, 'P0001', 'ASSET_STATUS_MANAGED', 'or freed by hand');
select throws_ok($$update public.assets set archived_at = now() where id = pg_temp.asset(1)$$, 'P0001', 'ASSET_ASSIGNED', 'or archived');
select throws_ok($$select public.take_back_asset(pg_temp.asset(1), '{"reason":"lost","note":"x"}')$$, 'P0001', 'LOAN_STATE', 'or taken back from a member');
select ok(not (details::text like '%Petra%'), 'history, which every member reads, does not name the borrower') from public.asset_history where event = 'lent_out';
select pg_temp.login('a1');
select lives_ok($$select public.set_member_status(pg_temp.m('a3'), 'removed')$$, 'members can leave meanwhile');
select pg_temp.login('a1');
select is(public.account_deletion_preflight() -> 'blockers' -> 0 ->> 'code', 'OWNER_MUST_TRANSFER', 'account deletion sees no held items');

-- ══ The return ══
select pg_temp.login('a2');
select pg_temp.keep('tok2', pg_temp.link('back'));
set local role anon;
select pg_temp.login(null);
select is(pg_temp.sign(pg_temp.got('tok2'), '{"signature":null,"condition":"damaged"}'), jsonb_build_object('signed_at', now()), 'the guest signs the return, here with the typed name only');
reset role;
select results_eq($$select l.status, l.condition_back::text, a.status::text from public.loans l join public.assets a on a.id = l.asset_id$$, $$values ('back', 'damaged', 'maintenance')$$, 'the item is back; damaged, so not in stock');

-- ══ The manager checks it in ══
set local role authenticated;
select pg_temp.login('a2');
select pg_temp.keep('loan', pg_temp.loan(3, 'c1', 0, 3)::text);
select pg_temp.keep('tok3', pg_temp.link('out'));
reset role;
update public.loan_links set expires_at = now() where token_hash = private.sha256_hex(pg_temp.got('tok3'));
update public.organizations set require_signature = true where id = pg_temp.org('a');
select is(public.loan_link_view(pg_temp.got('tok3')) ->> 'message', 'LINK_EXPIRED', 'after 14 days a link is over');
select is(pg_temp.sign(pg_temp.got('tok3')) ->> 'message', 'LINK_EXPIRED', 'for signing too');
set local role authenticated;
select pg_temp.login('a2');
select pg_temp.keep('tok3', pg_temp.link('out'));
select is(pg_temp.sign(pg_temp.got('tok3'), '{"signature":null}') ->> 'message', 'SIGNATURE_REQUIRED', 'an organization that requires signatures gets one');
select ok(pg_temp.sign(pg_temp.got('tok3')) ? 'signed_at', 'signed');
select pg_temp.keep('tok4', pg_temp.link('back'));
select lives_ok($$select public.move_loan(pg_temp.got('loan')::uuid, 'back', '{"condition":"good","note":"Left at the gate"}')$$, 'a manager checks an item in without the guest');
select results_eq($$select l.status, l.note, a.status::text from public.loans l join public.assets a on a.id = l.asset_id where l.id = pg_temp.got('loan')::uuid$$, $$values ('back', 'Left at the gate', 'available')$$, 'it is in stock');
select is(pg_temp.sign(pg_temp.got('tok4')) ->> 'message', 'LINK_INVALID', 'the open link ends with it');
select is((select details ->> 'signed' from public.asset_history where event = 'brought_back' and asset_id = pg_temp.asset(3)), 'false', 'the record says that nobody signed');

-- ══ Erasing a contact ══
select pg_temp.keep('loan', pg_temp.loan(5, 'c1', 0, 3)::text);
select pg_temp.keep('live', pg_temp.link('out'));
select pg_temp.keep('later', pg_temp.loan(5, 'c1', 10, 11)::text), pg_temp.keep('wish', pg_temp.loan(5, 'c1', 20, 21, '{}')::text);
select public.save_contact(jsonb_build_object('organization_id', pg_temp.org('a'), 'id', '0c000000-0000-0000-0000-0000000000c1', 'name', 'Petra Klein', 'title', 'Zahlmeisterin', 'phone', '030 555 0111', 'email', 'petra2@klein.test'));
select public.add_contact_entry(jsonb_build_object('organization_id', pg_temp.org('a'), 'kind', 'call', 'title', 'Petra called', 'body', 'Petra is on holiday', 'contact_id', '0c000000-0000-0000-0000-0000000000c1'));
select public.add_contact_entry(jsonb_build_object('organization_id', pg_temp.org('a'), 'kind', 'note', 'title', 'Invoice paid', 'company_id', '0d000000-0000-0000-0000-0000000000d1'));
select pg_temp.keep('signed', pg_temp.link('out'));
select pg_temp.sign(pg_temp.got('signed'), '{"note":"Ring is bent"}');
select throws_ok($$select public.erase_contact('0c000000-0000-0000-0000-0000000000c1')$$, 'P0001', 'CONTACT_HOLDS_ITEMS', 'not while they have something');
select is((select name from public.contacts where id = '0c000000-0000-0000-0000-0000000000c1'), 'Petra Klein', 'then nothing changes');
select public.move_loan(pg_temp.got('loan')::uuid, 'back');
select pg_temp.keep('loan', pg_temp.got('later'));
select pg_temp.keep('live', pg_temp.link('out'));
select pg_temp.login('a4');
select throws_ok($$select public.erase_contact('0c000000-0000-0000-0000-0000000000c1')$$, 'P0001', 'NOT_AUTHORIZED', 'a member cannot erase');
select pg_temp.login('b1');
select throws_ok($$select public.erase_contact('0c000000-0000-0000-0000-0000000000c1')$$, 'P0001', 'NOT_AUTHORIZED', 'cross-org: nor another organization''s owner');
select throws_ok($$select public.erase_contact(gen_random_uuid())$$, 'P0001', 'NOT_AUTHORIZED', 'an unknown contact answers the same');
select pg_temp.login('a2');
select lives_ok($$select public.erase_contact('0c000000-0000-0000-0000-0000000000c1')$$, 'a manager erases them');
select lives_ok($$select public.erase_contact('0c000000-0000-0000-0000-0000000000c1')$$, 'twice is fine');
select results_eq($$select name, title, email, phone, archived_at is not null from public.contacts where id = '0c000000-0000-0000-0000-0000000000c1'$$,
  $$values ('Former contact', null::text, null::text, null::text, true)$$, 'nothing of them is left on the contact');
select results_eq($$select distinct signed_name, signature, note from public.loan_signatures$$, $$values ('Former contact', null::text, null::text)$$, 'nor on what they signed');
select cmp_ok((select count(*)::int from public.loan_signatures where signed_at is not null and condition is not null), '>', 0, 'that, when and in which condition something was signed stays');
select results_eq($$select kind, title, body from public.contact_entries order by kind$$, $$values ('note', 'Invoice paid', null::text)$$, 'their entries are gone, the company''s are not');
select is((select count(*)::int from public.loans where contact_id = '0c000000-0000-0000-0000-0000000000c1' and status = 'back' and out_at is not null), 3, 'past loans stay');
select results_eq($$select status from public.loans where id in (pg_temp.got('later')::uuid, pg_temp.got('wish')::uuid)$$, $$values ('cancelled'), ('cancelled')$$, 'open ones are cancelled');
select is(public.loan_link_view(pg_temp.got('live')) ->> 'message', 'LINK_INVALID', 'the open link is dead');
select is(public.loan_link_view(pg_temp.got('signed')) ->> 'borrower_name', 'Former contact', 'a signed one names nobody');
select ok(public.desk_data(pg_temp.org('a'))::text !~ 'Petra|Zahlmeisterin|030 555|iVBOR', 'the Desk shows nothing of them');
select throws_ok($$select pg_temp.loan(4, 'c1', 0, 1)$$, 'P0001', 'VALIDATION_FAILED', 'they cannot borrow any more');
select throws_ok($$select public.save_contact(jsonb_build_object('organization_id', pg_temp.org('a'), 'id', '0c000000-0000-0000-0000-0000000000c1', 'name', 'Petra'))$$, 'P0001', 'VALIDATION_FAILED', 'nor be filled in again');
select throws_ok($$select public.add_contact_entry(jsonb_build_object('organization_id', pg_temp.org('a'), 'kind', 'note', 'title', 'Petra', 'contact_id', '0c000000-0000-0000-0000-0000000000c1'))$$, 'P0001', 'VALIDATION_FAILED', 'nor get new entries');
select pg_temp.keep('c2', public.save_contact(jsonb_build_object('organization_id', pg_temp.org('a'), 'name', 'Tim'))::text);
reset role;
select is((select count(*)::int from public.audit_logs where coalesce(before::text, '') || coalesce(after::text, '') ~ 'Petra|Zahlmeisterin|030 555|klein\.test|iVBOR|email_sha256'), 0, 'the audit log never held any of it');
select is((select after -> 'personal_fields_changed' from public.audit_logs where action = 'insert' and entity_type = 'contacts' and entity_id = pg_temp.got('c2')::uuid), '["name"]', 'it says which fields were filled in');
select is((select count(*)::int from public.audit_logs where action = 'rpc:erase_contact'), 1, 'and that they were erased');
select throws_ok($$update public.loan_signatures set signed_name = 'Former contact', signature = null, note = null$$, 'P0001', 'APPEND_ONLY', 'only erasing changes a signature');
select set_config('handover.erasure', 'on', true);
select throws_ok($$update public.loan_signatures set signed_name = 'Someone else', signature = null, note = null$$, 'P0001', 'APPEND_ONLY', 'and only to remove it');
select throws_ok($$delete from public.loan_signatures$$, 'P0001', 'APPEND_ONLY', 'never the row');
select set_config('handover.erasure', '', true);
set local role authenticated;

-- ══ Attempts are limited ══
select pg_temp.login('a2');
select pg_temp.keep('loan', public.ask_for_loan(jsonb_build_object('organization_id', pg_temp.org('a'), 'asset_id', pg_temp.asset(4), 'contact_id', pg_temp.got('c2'), 'starts_on', pg_temp.day(0), 'due_on', pg_temp.day(3), 'book', true))::text);
select pg_temp.keep('tok5', pg_temp.link('out'));
set local role anon;
select is((select count(*)::int from generate_series(1, 20) where pg_temp.sign(pg_temp.got('tok5'), '{"name":""}') ->> 'message' = 'VALIDATION_FAILED'), 20, 'twenty attempts per link');
select is(pg_temp.sign(pg_temp.got('tok5')) ->> 'message', 'RATE_LIMITED', 'then a pause');
select set_config('request.headers', '{"cf-connecting-ip":"203.0.113.7"}', true);
select is((select count(*)::int from generate_series(1, 300) where public.loan_link_view('AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA') ->> 'message' = 'LINK_INVALID'), 300, 'guessing from one address');
select is(public.loan_link_view('AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA') ->> 'message', 'RATE_LIMITED', 'is stopped');
reset role;
select is((select count(*)::int from private.rate_limits where key like '%203.0%'), 0, 'addresses are stored as keyed hashes');

-- ══ Early access ══
create function pg_temp.early(more jsonb default '{}') returns jsonb language sql as $f$
  select public.request_early_access('{"name":"Ada","email":"Ada@Shop.test","company":"Shop","hands_over":["Tools","Keys and cards"],"team_size":"4-10"}'::jsonb || more) $f$;
set local role anon;
select set_config('request.headers', '', true);
select is(pg_temp.early(), '{"ok":true}', 'a request is taken');
select is(pg_temp.early('{"company":"Shop 2"}'), '{"ok":true}', 'the same answer for a known address');
select is(pg_temp.early('{"email":"bot@x.test","website":"http://spam"}'), '{"ok":true}', 'and for a bot');
select is(pg_temp.early(x) ->> 'message', 'VALIDATION_FAILED', 'refused: ' || left(x::text, 40)) from unnest(array['{"name":""}', '{"email":"ada"}', '{"company":null}',
  '{"hands_over":[]}', '{"hands_over":"Tools"}', '{"team_size":"lots"}', jsonb_build_object('name', repeat('x', 9000))]::jsonb[]) x;
reset role;
select results_eq($$select email, company, status from public.early_access_requests$$, $$values ('ada@shop.test', 'Shop 2', 'new')$$, 'one row per address, corrected; the bot left nothing');
update public.early_access_requests set status = 'invited';
set local role anon;
select is(pg_temp.early('{"company":"Evil"}'), '{"ok":true}', 'later changes get the same answer');
reset role;
select is((select company from public.early_access_requests), 'Shop 2', 'but change nothing');
set local role anon;
select set_config('request.headers', '{"cf-connecting-ip":"203.0.113.9"}', true);
select is((select count(*)::int from generate_series(1, 11) n where pg_temp.early(jsonb_build_object('email', 'n' || n || '@x.test')) ? 'ok'), 10, 'ten an hour from one address');

-- ══ Owner console ══
set local role authenticated;
select pg_temp.login('a1');
select is(public.is_platform_admin(), false, 'an owner of an organization is no platform admin');
select throws_ok($$select public.hq_data()$$, 'P0001', 'NOT_AUTHORIZED', 'and sees no console');
select throws_ok($$select public.set_early_access_status(gen_random_uuid(), 'invited')$$, 'P0001', 'NOT_AUTHORIZED', 'nor changes requests');
select throws_ok($$select * from public.platform_admins$$, '42501', null, 'nor reads who is');
select throws_ok($$insert into public.platform_admins (user_id) values (pg_temp.u('a1'))$$, '42501', null, 'nor becomes one');
select throws_ok($$select * from public.early_access_requests$$, '42501', null, 'nor reads the list');
reset role;
insert into public.platform_admins (user_id) values (pg_temp.u('b2'));
update public.subscriptions set status = 'on_hold' where organization_id = pg_temp.org('b');
set local role authenticated;
select pg_temp.login('b2');
select is(public.is_platform_admin(), true, 'a row makes an admin');
select results_eq($$select x ->> 'name', x ->> 'plan', (x -> 'members')::int, (x -> 'member_limit')::int, (x -> 'items')::int, (x -> 'item_limit')::int, (x -> 'handovers')::int, (x -> 'handovers30d')::int, (x -> 'payment_problem')::boolean
    from jsonb_array_elements(public.hq_data() -> 'accounts') x where x ->> 'organization_id' in (pg_temp.org('a')::text, pg_temp.org('b')::text) order by 1$$,
  $$values ('Org A', 'business', 3, 250, 5, 5000, 0, 0, false), ('Org B', 'free', 2, 3, 1, 25, 0, 0, true)$$, 'counts per organization');
select ok(public.hq_data()::text !~ 'Drill|Petra|Olivia|TL-1|iVBOR', 'never an item, a person or a signature');
select lives_ok($$select public.set_early_access_status((select (x ->> 'id')::uuid from jsonb_array_elements(public.hq_data() -> 'requests') x where x ->> 'email' = 'ada@shop.test'), 'joined')$$, 'a request moves on');
select throws_ok($$select public.set_early_access_status(gen_random_uuid(), 'sold')$$, 'P0001', 'VALIDATION_FAILED', 'to a known status');
select throws_ok($$select public.desk_data(pg_temp.org('a'))$$, 'P0001', 'NOT_AUTHORIZED', 'a platform admin does not open a customer''s Desk');

-- ── Early access requests are kept for 12 months ──
reset role;
delete from public.early_access_requests;
insert into public.early_access_requests (name, email, company, hands_over, team_size, status, created_at)
select 'Old', st || '-' || extract(days from now() - (now() - age))::int || '@keep.test', 'Shop', '{Tools}', '1-3', st, now() - age
from unnest(array['new', 'invited', 'declined', 'joined']) st,
     unnest(array['11 months', '12 months 1 day', '3 years']::interval[]) age;
select is(private.delete_old_early_access_requests(), 6, 'everyone past 12 months goes, except who became a customer');
select results_eq($$select status, count(*)::int from public.early_access_requests group by 1 order by 1$$,
  $$values ('declined', 1), ('invited', 1), ('joined', 3), ('new', 1)$$, 'who is left');
select is(private.delete_old_early_access_requests(), 0, 'running again changes nothing');
set local role authenticated;
select throws_ok($$select private.delete_old_early_access_requests()$$, '42501', null, 'nobody can call it through the API');
reset role;
-- Only where pg_cron exists; a plain test database has no cron schema, so the query is text.
select is((xpath('//n/text()', query_to_xml($$select count(*) as n from cron.job where jobname = 'delete-old-early-access-requests'
    and schedule = '17 3 * * *' and active$$, false, true, '')))[1]::text, '1', 'it runs every day')
  from pg_extension where extname = 'pg_cron';

select * from finish();
rollback;
