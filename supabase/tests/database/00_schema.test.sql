-- Structural guarantees: every public table has RLS, helpers are not callable anonymously.
begin;
create extension if not exists pgtap with schema extensions;
select plan(5);

select is(
  (select array_agg(c.relname::text order by c.relname)
   from pg_class c join pg_namespace n on n.oid = c.relnamespace
   where n.nspname = 'public' and c.relkind = 'r' and not c.relrowsecurity),
  null,
  'every table in public has row level security enabled'
);

select is(
  (select array_agg(c.relname::text order by c.relname)
   from pg_class c join pg_namespace n on n.oid = c.relnamespace
   where n.nspname = 'public' and c.relkind = 'r'
     and has_table_privilege('anon', c.oid, 'SELECT')),
  null,
  'anonymous users cannot read any table'
);

select ok(
  not has_function_privilege('anon', 'private.member_org_ids()', 'EXECUTE'),
  'anonymous users cannot call authorization helpers'
);

select is(length(private.random_token()), 22, 'random tokens are 22 characters (128 bits)');

select isnt(private.random_token(), private.random_token(), 'random tokens differ');

select * from finish();
rollback;
