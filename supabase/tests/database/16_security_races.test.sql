-- Two sessions at once: membership changes, invitations and handovers against each other
-- (20270101000001_invitation_security.sql, 20270101000002_custody_and_timezone.sql).
--
-- A race needs real sessions and committed rows, so this file opens two connections with dblink, works
-- in an organization of its own and deletes it afterwards. Local test databases only: it signs in with
-- the local default password, and skips itself where that is not possible.
begin;
create extension if not exists pgtap with schema extensions;
create extension if not exists dblink with schema extensions;
select plan(15);

create function pg_temp.connected() returns boolean language plpgsql as $$
begin
  perform extensions.dblink_connect(c, format('host=%s port=%s dbname=%s user=postgres password=postgres application_name=race_%s',
    host(inet_server_addr()), inet_server_port(), current_database(), c)) from unnest(array['a', 'b', 'w']) c;
  return true;
exception when others then
  raise notice 'races skipped: %', sqlerrm;
  return false;
end $$;
create temp table mode as select pg_temp.connected() as on;

create function pg_temp.run(c text, q text) returns void language plpgsql as $$
begin perform extensions.dblink_exec(c, q); end $$;
-- Runs one query on a connection: its text result, or the error message.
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
create function pg_temp.act_as(c text, n int) returns void language sql as $$
  select pg_temp.run(c, format($q$set role authenticated; set request.jwt.claims = '{"role":"authenticated","sub":"00000000-0000-0000-0000-0000001600b%s"}'$q$, n));
$$;
-- Waits until the connection is stuck on a lock. True if it is.
create function pg_temp.blocked(c text) returns boolean language plpgsql as $$
begin
  for i in 1..100 loop
    if pg_temp.ask('w', format($q$select count(*)::text from pg_stat_activity where application_name = 'race_%s' and wait_event_type = 'Lock'$q$, c)) = '1' then
      return true;
    end if;
    perform pg_sleep(0.05);
  end loop;
  return false;
end $$;
create function pg_temp.cleanup() returns void language sql as $$
  select pg_temp.run('w', $q$
    set session_replication_role = replica;
    do $d$ declare t text; begin
      for t in select table_name from information_schema.columns c join information_schema.tables using (table_schema, table_name)
               where table_schema = 'public' and column_name = 'organization_id' and table_type = 'BASE TABLE' loop
        execute format('delete from public.%I where organization_id = ''16f00000-0000-0000-0000-000000000000''', t);
      end loop;
    end $d$;
    delete from public.organizations where id = '16f00000-0000-0000-0000-000000000000';
    delete from public.audit_logs where entity_id = '16f00000-0000-0000-0000-000000000000';
    delete from public.profiles where email like '%@race.test';
    delete from auth.users where email like '%@race.test';
    set session_replication_role = origin;
  $q$);
$$;
-- A fresh handover of the asset from Olga to Rita, waiting for her answer.
create function pg_temp.new_handover(n int) returns text language sql as $$
  select pg_temp.ask('w', format($q$
    select (public.submit_handover(jsonb_build_object('client_id', '16c00000-0000-0000-0000-00000000000%1$s',
      'organization_id', '16f00000-0000-0000-0000-000000000000', 'type', 'issue', 'asset_id', '16d00000-0000-0000-0000-000000000001',
      'sender_member_id', '16e00000-0000-0000-0000-0000000000f1', 'receiver_member_id', '16e00000-0000-0000-0000-0000000000f2',
      'sender_ack', jsonb_build_object('client_id', '16c00000-0000-0000-0000-0000000000a%1$s', 'condition', 'good')))) ->> 'id'$q$, n));
$$;
create function pg_temp.respond(handover text, n int) returns text language sql as $$
  select format($q$select public.respond_to_handover(jsonb_build_object('handover_id', %L, 'client_id',
    '16c00000-0000-0000-0000-0000000000b%s', 'decision', 'confirmed', 'condition', 'good')) ->> 'status'$q$, handover, n);
$$;

create temp table got (k text primary key, v text);
do $$
declare h text;
begin
  if not (select mode.on from mode) then return; end if;
  perform pg_temp.cleanup();
  -- Olga owns the organization, Rita receives, Ivan is invited.
  perform pg_temp.run('w', $q$
    insert into auth.users (id, email, raw_user_meta_data, email_confirmed_at) values
      ('00000000-0000-0000-0000-0000001600b1', 'olga@race.test', '{"full_name":"Olga"}', now()),
      ('00000000-0000-0000-0000-0000001600b2', 'rita@race.test', '{"full_name":"Rita"}', now()),
      ('00000000-0000-0000-0000-0000001600b3', 'ivan@race.test', '{"full_name":"Ivan"}', now());
    insert into public.organizations (id, name, created_by) values
      ('16f00000-0000-0000-0000-000000000000', 'Races', '00000000-0000-0000-0000-0000001600b1');
    insert into public.organization_members (id, organization_id, user_id, role) values
      ('16e00000-0000-0000-0000-0000000000f1', '16f00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000001600b1', 'owner'),
      ('16e00000-0000-0000-0000-0000000000f2', '16f00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000001600b2', 'member');
    insert into public.subscriptions (organization_id, tier) values ('16f00000-0000-0000-0000-000000000000', 'business');
    set request.jwt.claims = '{"role":"authenticated","sub":"00000000-0000-0000-0000-0000001600b1"}';
    insert into public.assets (id, organization_id, client_id, name, category) values
      ('16d00000-0000-0000-0000-000000000001', '16f00000-0000-0000-0000-000000000000', gen_random_uuid(), 'Drill', 'Tools');
  $q$);
  perform pg_temp.act_as('a', 1);   -- Olga

  -- ── Rita is being removed while she accepts ──
  h := pg_temp.new_handover(1);
  perform pg_temp.act_as('b', 2);
  perform pg_temp.run('a', 'begin');
  insert into got values ('removed', pg_temp.ask('a', $q$select public.set_member_status('16e00000-0000-0000-0000-0000000000f2', 'removed') ->> 'status'$q$));
  perform extensions.dblink_send_query('b', pg_temp.respond(h, 1));
  insert into got values ('accept_waits', pg_temp.blocked('b')::text);
  perform pg_temp.run('a', 'commit');
  insert into got values ('accept_after_removal', pg_temp.answer('b'));
  insert into got values ('held_by_removed', pg_temp.ask('w', $q$select count(*)::text from public.asset_assignments
    where organization_id = '16f00000-0000-0000-0000-000000000000' and ended_at is null$q$));
  insert into got values ('asset_after_removal', pg_temp.ask('w', $q$select status::text from public.assets where id = '16d00000-0000-0000-0000-000000000001'$q$));

  -- ── Olga cancels while Rita accepts: the accept holds the asset and waits for the handover ──
  perform pg_temp.ask('a', $q$select public.set_member_status('16e00000-0000-0000-0000-0000000000f2', 'active') ->> 'status'$q$);
  perform pg_temp.run('a', 'begin');
  perform pg_temp.run('a', 'reset role');
  perform pg_temp.ask('a', format('select id::text from public.handovers where id = %L for update', h));
  perform extensions.dblink_send_query('b', pg_temp.respond(h, 2));
  insert into got values ('accept_waits_for_cancel', pg_temp.blocked('b')::text);
  insert into got values ('cancel', pg_temp.ask('a', format('select public.cancel_handover(%L) ->> ''status''', h)));
  perform pg_temp.run('a', 'commit');
  insert into got values ('accept_after_cancel', pg_temp.answer('b'));

  -- ── Rita accepts first; the removal has to see it ──
  h := pg_temp.new_handover(2);
  perform pg_temp.act_as('a', 1);
  perform pg_temp.run('b', 'begin');
  insert into got values ('accept_first', pg_temp.ask('b', pg_temp.respond(h, 3)));
  perform extensions.dblink_send_query('a', $q$select public.set_member_status('16e00000-0000-0000-0000-0000000000f2', 'removed') ->> 'status'$q$);
  insert into got values ('removal_waits', pg_temp.blocked('a')::text);
  perform pg_temp.run('b', 'commit');
  insert into got values ('removal_after_accept', pg_temp.answer('a'));

  -- ── Ivan accepts his invitation while Olga invites him again ──
  insert into got values ('token', pg_temp.ask('a', $q$select public.create_invitation('16f00000-0000-0000-0000-000000000000', 'ivan@race.test') ->> 'token'$q$));
  perform pg_temp.act_as('b', 3);
  perform pg_temp.run('a', 'begin');
  perform pg_temp.run('a', 'reset role');
  perform pg_temp.ask('a', $q$select id::text from public.organizations where id = '16f00000-0000-0000-0000-000000000000' for update$q$);
  perform extensions.dblink_send_query('b', format('select public.accept_invitation(%L)::text', (select v from got where k = 'token')));
  insert into got values ('join_waits', pg_temp.blocked('b')::text);
  insert into got values ('reinvite', pg_temp.ask('a', $q$select (public.create_invitation('16f00000-0000-0000-0000-000000000000', 'ivan@race.test') ? 'token')::text$q$));
  perform pg_temp.run('a', 'commit');
  insert into got values ('join_after_reinvite', pg_temp.answer('b'));

  perform pg_temp.cleanup();
  perform extensions.dblink_disconnect(c) from unnest(array['a', 'b', 'w']) c;
end $$;

create function pg_temp.expect(key text, want text, what text) returns text language sql as $$
  select case when (select mode.on from mode) then is((select v from got where k = key), want, what)
              else skip('no second connection to this database', 1) end;
$$;
select pg_temp.expect('removed', 'removed', 'a member who holds nothing can be removed');
select pg_temp.expect('accept_waits', 'true', 'an acceptance at that moment waits for the removal');
select pg_temp.expect('accept_after_removal', 'NOT_HANDOVER_PARTY', 'and is then refused');
select pg_temp.expect('held_by_removed', '0', 'the removed person does not end up with the asset');
select pg_temp.expect('asset_after_removal', 'available', 'which is still in stock');
select pg_temp.expect('accept_waits_for_cancel', 'true', 'an acceptance waits for a cancellation in progress');
select pg_temp.expect('cancel', 'cancelled', 'cancelling does not deadlock with it');
select pg_temp.expect('accept_after_cancel', 'HANDOVER_NOT_PENDING', 'the acceptance then finds it cancelled');
select pg_temp.expect('accept_first', 'completed', 'the acceptance that comes first completes');
select pg_temp.expect('removal_waits', 'true', 'a removal at that moment waits for it');
select pg_temp.expect('removal_after_accept', 'MEMBER_HOLDS_ASSETS', 'and is then refused: the member holds the asset');
select pg_temp.expect('join_waits', 'true', 'joining waits for a new invitation in progress');
select pg_temp.expect('reinvite', 'true', 'inviting again does not deadlock with joining');
select pg_temp.expect('join_after_reinvite', 'INVITATION_INVALID', 'the replaced invitation no longer joins');
select case when (select mode.on from mode) then
  is((select count(*)::int from public.organizations where id = '16f00000-0000-0000-0000-000000000000'), 0, 'nothing is left behind')
  else skip('no second connection to this database', 1) end;

select * from finish();
rollback;
