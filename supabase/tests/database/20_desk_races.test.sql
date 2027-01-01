-- Two sessions at once on one item: bookings and signatures, and every function that locks the asset
-- against cancel_handover, which holds the handover and then needs the asset (a foreign key lock).
-- Real sessions and committed rows, as in 16_security_races.test.sql: an organization of its own that
-- is deleted afterwards. Skips itself where the local default password does not work.
begin;
create extension if not exists pgtap with schema extensions;
create extension if not exists dblink with schema extensions;
select plan(10);

create function pg_temp.connected() returns boolean language plpgsql as $$
begin
  perform extensions.dblink_connect(c, format('host=%s port=%s dbname=%s user=postgres password=postgres application_name=desk_%s',
    host(inet_server_addr()), inet_server_port(), current_database(), c)) from unnest(array['a', 'b', 'w']) c;
  return true;
exception when others then
  raise notice 'races skipped: %', sqlerrm;
  return false;
end $$;
create temp table mode as select pg_temp.connected() as on;
create function pg_temp.ask(c text, q text) returns text language plpgsql as $$
declare r text;
begin
  select x into r from extensions.dblink(c, q) as t(x text);
  return r;
exception when others then return sqlerrm;
end $$;
create function pg_temp.answer(c text) returns text language plpgsql as $$
declare r text;
begin
  select x into r from extensions.dblink_get_result(c) as t(x text);
  perform x from extensions.dblink_get_result(c) as t(x text);
  return r;
exception when others then
  perform x from extensions.dblink_get_result(c) as t(x text);
  return sqlerrm;
end $$;
create function pg_temp.blocked(c text) returns boolean language plpgsql as $$
begin
  for i in 1..100 loop
    if pg_temp.ask('w', format($q$select count(*)::text from pg_stat_activity where application_name = 'desk_%s' and wait_event_type = 'Lock'$q$, c)) = '1' then
      return true;
    end if;
    perform pg_sleep(0.05);
  end loop;
  return false;
end $$;
create function pg_temp.cleanup() returns void language sql as $$
  select extensions.dblink_exec('w', $q$
    set session_replication_role = replica;
    do $d$ declare t text; begin
      for t in select table_name from information_schema.columns c join information_schema.tables using (table_schema, table_name)
               where table_schema = 'public' and column_name = 'organization_id' and table_type = 'BASE TABLE' loop
        execute format('delete from public.%I where organization_id = ''20f00000-0000-0000-0000-000000000000''', t);
      end loop;
    end $d$;
    delete from public.organizations where id = '20f00000-0000-0000-0000-000000000000';
    delete from public.audit_logs where entity_id = '20f00000-0000-0000-0000-000000000000';
    delete from public.profiles where email like '%@desk-race.test';
    delete from auth.users where email like '%@desk-race.test';
    set session_replication_role = origin;
  $q$);
$$;
-- A booking of the item by contact 1 or 2, overlapping whatever the other one asks.
create function pg_temp.book(n int) returns text language sql as $$
  select format($q$select public.ask_for_loan(jsonb_build_object('organization_id', '20f00000-0000-0000-0000-000000000000', 'asset_id', '20f00000-0000-0000-0000-00000000000a',
    'contact_id', '20f00000-0000-0000-0000-0000000000c%s', 'starts_on', '2031-01-0%s', 'due_on', '2031-01-09', 'book', true))::text$q$, n, n);
$$;

do $$
begin
  if not (select m.on from mode m) then return; end if;
  perform pg_temp.cleanup();
  perform extensions.dblink_exec('w', $q$
    insert into auth.users (id, email, raw_user_meta_data) values ('20f00000-0000-0000-0000-0000000000e1', 'olga@desk-race.test', '{"full_name":"Olga"}'), ('20f00000-0000-0000-0000-0000000000e2', 'rita@desk-race.test', '{"full_name":"Rita"}');
    insert into public.organizations (id, name, created_by) values ('20f00000-0000-0000-0000-000000000000', 'Race', '20f00000-0000-0000-0000-0000000000e1');
    insert into public.organization_members (id, organization_id, user_id, role) values ('20f00000-0000-0000-0000-0000000000f1', '20f00000-0000-0000-0000-000000000000', '20f00000-0000-0000-0000-0000000000e1', 'owner'), ('20f00000-0000-0000-0000-0000000000f2', '20f00000-0000-0000-0000-000000000000', '20f00000-0000-0000-0000-0000000000e2', 'manager');
    insert into public.contacts (id, organization_id, name, created_by_member_id) select ('20f00000-0000-0000-0000-0000000000c' || n)::uuid, '20f00000-0000-0000-0000-000000000000', 'C' || n, '20f00000-0000-0000-0000-0000000000f1' from generate_series(1, 2) n;
    set request.jwt.claims = '{"role":"authenticated","sub":"20f00000-0000-0000-0000-0000000000e1"}';
    insert into public.assets (id, client_id, organization_id, name, category) values ('20f00000-0000-0000-0000-00000000000a', gen_random_uuid(), '20f00000-0000-0000-0000-000000000000', 'Drill', 'Tools');
  $q$);
  perform extensions.dblink_exec(c, $q$set role authenticated; set request.jwt.claims = '{"role":"authenticated","sub":"20f00000-0000-0000-0000-0000000000e1"}'$q$) from unnest(array['a', 'b']) c;
end $$;

create temp table seen (k text, v text);

-- One user acts on connection c as the table owner, who may also lock rows by hand.
create function pg_temp.be(c text, n int) returns void language sql as $$
  select extensions.dblink_exec(c, format($q$reset role; set request.jwt.claims = '{"role":"authenticated","sub":"20f00000-0000-0000-0000-0000000000e%s"}'$q$, n));
$$;
-- A handover of the item that waits for an answer.
create function pg_temp.submit(typ text, sender int, receiver int) returns text language plpgsql as $$
begin
  perform pg_temp.be('w', sender);
  return pg_temp.ask('w', format($q$select public.submit_handover(jsonb_build_object('client_id', gen_random_uuid(), 'organization_id', '20f00000-0000-0000-0000-000000000000', 'type', %L,
    'asset_id', '20f00000-0000-0000-0000-00000000000a', 'sender_member_id', '20f00000-0000-0000-0000-0000000000f%s', 'receiver_member_id', '20f00000-0000-0000-0000-0000000000f%s',
    'sender_ack', jsonb_build_object('client_id', gen_random_uuid(), 'condition', 'good'))) ->> 'id'$q$, typ, sender, receiver));
end $$;
create function pg_temp.accept(h text) returns text language sql as $$
  select format($q$select public.respond_to_handover(jsonb_build_object('handover_id', %L, 'client_id', gen_random_uuid(), 'decision', 'confirmed', 'condition', 'good')) ->> 'status'$q$, h);
$$;

-- cancel_handover is one call, so its two steps are taken apart: session a first locks the handover,
-- as the function does, session b runs the other function up to where it waits, then a cancels.
create function pg_temp.against_cancel(k text, h text, other text) returns void language plpgsql as $$
declare mine text;
begin
  perform extensions.dblink_exec('a', 'begin');
  perform pg_temp.ask('a', format('select id::text from public.handovers where id = %L for update', h));
  perform extensions.dblink_send_query('b', other);
  perform pg_temp.blocked('b');
  mine := pg_temp.ask('a', format('select public.cancel_handover(%L) ->> ''status''', h));
  perform extensions.dblink_exec('a', 'commit');
  insert into seen values (k, mine || ', ' || pg_temp.answer('b'));
end $$;
-- The functions that never wait for a handover: they hold their locks, and a cancels meanwhile.
create function pg_temp.while_open(k text, h text, other text) returns void language plpgsql as $$
begin
  perform extensions.dblink_exec('b', 'begin');
  perform pg_temp.ask('b', other);
  perform extensions.dblink_exec('a', 'set lock_timeout = ''3s''');
  insert into seen values (k, pg_temp.ask('a', format('select public.cancel_handover(%L) ->> ''status''', h)));
  perform extensions.dblink_exec('b', 'rollback');
end $$;
create function pg_temp.races_with_cancel(loan text) returns void language plpgsql as $$
declare tok text; h text; next_loan text;
begin
  perform pg_temp.be('a', 1); perform pg_temp.be('b', 2);
  perform pg_temp.ask('a', format('select public.move_loan(%L, ''back'')::text', loan));
  -- Rita answers while Olga cancels.
  h := pg_temp.submit('issue', 1, 2);
  perform pg_temp.against_cancel('respond', h, pg_temp.accept(h));
  -- Rita holds the item and returns it; Olga takes it back while Rita cancels the return.
  h := pg_temp.submit('issue', 1, 2);
  perform pg_temp.ask('b', pg_temp.accept(h));
  h := pg_temp.submit('return', 2, 1);
  perform pg_temp.be('a', 2); perform pg_temp.be('b', 1);
  perform pg_temp.against_cancel('take_back', h,
    $q$select case when public.take_back_asset('20f00000-0000-0000-0000-00000000000a', '{"reason":"left","note":"x"}') is not null then 'recorded' end$q$);
  -- A booking moves, grows or is signed while the handover is cancelled.
  perform pg_temp.be('a', 1);
  next_loan := pg_temp.ask('a', pg_temp.book(1));
  tok := pg_temp.ask('a', format($q$select public.create_loan_link(%L, 'out') ->> 'token'$q$, next_loan));
  perform pg_temp.while_open('move_loan', pg_temp.submit('issue', 1, 2), format('select public.move_loan(%L, ''ready'')::text', next_loan));
  perform pg_temp.while_open('extend_loan', pg_temp.submit('issue', 1, 2), format('select public.extend_loan(%L, ''2031-01-20'')::text', next_loan));
  perform pg_temp.while_open('sign_loan_link', pg_temp.submit('issue', 1, 2), format($q$select public.sign_loan_link(%L, '{"name":"C1","condition":"good"}')::text$q$, tok));
end $$;
do $$
declare loan text; tok text;
begin
  if not (select m.on from mode m) then return; end if;
  -- Two bookings.
  perform extensions.dblink_exec('a', 'begin');
  loan := pg_temp.ask('a', pg_temp.book(1));
  perform extensions.dblink_send_query('b', pg_temp.book(2));
  insert into seen values ('waits', pg_temp.blocked('b')::text);
  perform extensions.dblink_exec('a', 'commit');
  insert into seen values ('second booking', pg_temp.answer('b'));
  -- Two signatures through one link.
  tok := pg_temp.ask('a', format($q$select public.create_loan_link(%L, 'out') ->> 'token'$q$, loan));
  perform extensions.dblink_exec('a', 'begin');
  insert into seen values ('first signature', pg_temp.ask('a', format($q$select (public.sign_loan_link(%L, '{"name":"C1","condition":"good"}') ? 'signed_at')::text$q$, tok)));
  perform extensions.dblink_send_query('b', format($q$select public.sign_loan_link(%L, '{"name":"C2","condition":"good"}') ->> 'message'$q$, tok));
  perform pg_temp.blocked('b');
  perform extensions.dblink_exec('a', 'commit');
  insert into seen values ('second signature', pg_temp.answer('b'));
  insert into seen values ('signatures', pg_temp.ask('w', $q$select count(*)::text from public.loan_signatures where organization_id = '20f00000-0000-0000-0000-000000000000'$q$));
  perform pg_temp.races_with_cancel(loan);
  perform pg_temp.cleanup();
  perform extensions.dblink_disconnect(c) from unnest(array['a', 'b', 'w']) c;
end $$;

select case when (select m.on from mode m) then is((select v from seen where k = x.k), x.want, x.label) else skip('needs a local database', 1) end
from (values ('waits', 'true', 'a second booking of the same item waits for the first'), ('second booking', 'LOAN_CONFLICT', 'and is then a conflict'),
             ('first signature', 'true', 'one guest signs'), ('second signature', 'LINK_USED', 'the same link at the same moment does not sign twice'),
             ('signatures', '1', 'there is one signature'),
             ('take_back', 'cancelled, recorded', 'take_back_asset and cancel_handover at once: no deadlock, both happen'),
             ('respond', 'cancelled, HANDOVER_NOT_PENDING', 'respond_to_handover and cancel_handover: no deadlock, the answer comes too late'),
             ('move_loan', 'cancelled', 'cancel_handover does not wait for move_loan'),
             ('extend_loan', 'cancelled', 'or for extend_loan'),
             ('sign_loan_link', 'cancelled', 'or for a guest who signs')) x(k, want, label);
select * from finish();
rollback;
