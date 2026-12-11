-- Phase 3: bulk asset import (import_assets) and export (export_assets).
begin;
create extension if not exists pgtap with schema extensions;
select plan(76);

create temp table vars (k text primary key, v jsonb);
grant all on vars to authenticated, anon;

-- ── Fixtures (as table owner) ──
-- Org A (business plan): owner a1, manager a2, member a3. Org B (business): owner b1.
-- Org C (free plan, 25 assets): owner a1.
insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-0000000008a1', 'imp-owner-a@example.com',   '{"full_name":"Ann Owner"}'),
  ('00000000-0000-0000-0000-0000000008a2', 'imp-manager-a@example.com', '{"full_name":"Max Manager"}'),
  ('00000000-0000-0000-0000-0000000008a3', 'imp-member-a@example.com',  '{"full_name":"Mia Member"}'),
  ('00000000-0000-0000-0000-0000000008b1', 'imp-owner-b@example.com',   '{"full_name":"Bo Other"}');

insert into public.organizations (id, name, created_by) values
  ('a8000000-0000-0000-0000-000000000000', 'Org A', '00000000-0000-0000-0000-0000000008a1'),
  ('b8000000-0000-0000-0000-000000000000', 'Org B', '00000000-0000-0000-0000-0000000008b1'),
  ('c8000000-0000-0000-0000-000000000000', 'Org C', '00000000-0000-0000-0000-0000000008a1');
insert into public.organization_members (id, organization_id, user_id, role) values
  ('a8a00000-0000-0000-0000-000000000001', 'a8000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000008a1', 'owner'),
  ('a8a00000-0000-0000-0000-000000000002', 'a8000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000008a2', 'manager'),
  ('a8a00000-0000-0000-0000-000000000003', 'a8000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000008a3', 'member'),
  ('b8b00000-0000-0000-0000-000000000001', 'b8000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000008b1', 'owner'),
  ('c8c00000-0000-0000-0000-000000000001', 'c8000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000008a1', 'owner');
insert into public.subscriptions (organization_id, tier, status) values
  ('a8000000-0000-0000-0000-000000000000', 'business', 'active'),
  ('b8000000-0000-0000-0000-000000000000', 'business', 'active'),
  ('c8000000-0000-0000-0000-000000000000', 'free', 'active');
insert into public.locations (id, organization_id, name, archived_at) values
  ('a8100000-0000-0000-0000-000000000001', 'a8000000-0000-0000-0000-000000000000', 'HQ', null),
  ('a8100000-0000-0000-0000-000000000002', 'a8000000-0000-0000-0000-000000000000', 'Closed site', now()),
  ('b8100000-0000-0000-0000-000000000001', 'b8000000-0000-0000-0000-000000000000', 'B HQ', null);
insert into public.departments (id, organization_id, name) values
  ('a8200000-0000-0000-0000-000000000001', 'a8000000-0000-0000-0000-000000000000', 'IT'),
  ('b8200000-0000-0000-0000-000000000001', 'b8000000-0000-0000-0000-000000000000', 'B Sales');

insert into vars select 'cid0',
  to_jsonb(private.import_client_id('a8000000-0000-0000-0000-000000000000', 'a8400000-0000-0000-0000-000000000002', 0));

-- The mixed file used by the validation tests (index: expectation).
insert into vars values ('mixed', $json$[
  {"asset_tag":"IMP-1","name":"Laptop 1","category":"Laptop","condition":"New","location":"hq","department":"it","brand":"Dell"},
  {"name":"Chair","category":"Furniture","condition":"GOOD"},
  {"category":"Laptop"},
  {"name":"No category"},
  {"name":"__LONG_NAME__","category":"X"},
  {"name":"X","category":"__LONG_CATEGORY__"},
  {"name":"X","category":"X","asset_tag":"__LONG_TAG__"},
  {"name":"X","category":"X","brand":"__LONG_120__","model":"__LONG_120__","serial_number":"__LONG_120__"},
  {"name":"X","category":"X","description":"__LONG_DESC__"},
  {"name":"X","category":"X","condition":"broken"},
  {"name":"X","category":"X","asset_tag":" imp-1 "},
  {"name":"X","category":"X","asset_tag":"EXIST-1"},
  {"name":"X","category":"X","location":"Nowhere"},
  {"name":"X","category":"X","location":"closed site"},
  {"name":"X","category":"X","department":"Sales"},
  {"name":"X","category":"X","colour":"red"},
  {"name":{"a":1},"category":"X"},
  "not an object",
  {"name":"Router","category":"Network","serial_number":12345,"condition":"  fair ","location":"  HQ "},
  {"name":"X","category":"X","location":"B HQ","department":"B Sales"}
]$json$);
update vars set v = replace(replace(replace(replace(replace(v::text,
  '__LONG_NAME__', repeat('n', 121)), '__LONG_CATEGORY__', repeat('c', 61)), '__LONG_TAG__', repeat('t', 33)),
  '__LONG_120__', repeat('b', 121)), '__LONG_DESC__', repeat('d', 2001))::jsonb
where k = 'mixed';

create temp view dry_rows as
  select (r ->> 'index')::int as idx, r ->> 'status' as status,
         coalesce((select array_agg(e ->> 'code' order by e ->> 'code') from jsonb_array_elements(r -> 'errors') e), '{}') as codes,
         coalesce((select array_agg(coalesce(e ->> 'field', '') order by e ->> 'code') from jsonb_array_elements(r -> 'errors') e), '{}') as fields
  from vars, jsonb_array_elements(v -> 'rows') r where k = 'dry';
grant select on dry_rows to authenticated;

-- ══ Privileges ══
select ok(not has_function_privilege('anon', 'public.import_assets(uuid, jsonb, boolean, uuid)', 'EXECUTE'),
  'anon cannot execute import_assets');
select ok(not has_function_privilege('anon', 'public.export_assets(uuid, boolean)', 'EXECUTE'),
  'anon cannot execute export_assets');
select ok(position('qr_token' in pg_get_function_result('public.export_assets(uuid, boolean)'::regprocedure)) = 0,
  'export_assets has no qr_token column');

-- ══ Role gating ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000008a3","role":"authenticated"}';
select throws_ok(
  $$select public.import_assets('a8000000-0000-0000-0000-000000000000', '[{"name":"X","category":"Y"}]')$$,
  'P0001', 'NOT_AUTHORIZED', 'members cannot import');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000008b1","role":"authenticated"}';
select throws_ok(
  $$select public.import_assets('a8000000-0000-0000-0000-000000000000', '[{"name":"X","category":"Y"}]')$$,
  'P0001', 'NOT_AUTHORIZED', 'owner of another organization cannot import into A');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000008a2","role":"authenticated"}';
select lives_ok(
  $$select public.create_asset('{"client_id":"a8300000-0000-0000-0000-000000000001","organization_id":"a8000000-0000-0000-0000-000000000000",
    "asset_tag":"exist-1","name":"Existing","category":"Laptop"}')$$,
  'manager creates a pre-existing asset');

-- ══ Input shape ══
select throws_ok(
  $$select public.import_assets('a8000000-0000-0000-0000-000000000000', '{"name":"X"}')$$,
  'P0001', 'VALIDATION_FAILED', 'p_rows must be an array');
select throws_ok(
  $$select public.import_assets('a8000000-0000-0000-0000-000000000000', '[]')$$,
  'P0001', 'VALIDATION_FAILED', 'an empty import is rejected');
select throws_ok(
  $$select public.import_assets('a8000000-0000-0000-0000-000000000000',
      (select jsonb_agg(jsonb_build_object('name', 'Item ' || g, 'category', 'Bulk')) from generate_series(1, 1001) g))$$,
  'P0001', 'VALIDATION_FAILED', '1001 rows are rejected');
select lives_ok(
  $$select public.import_assets('a8000000-0000-0000-0000-000000000000',
      (select jsonb_agg(jsonb_build_object('name', 'Item ' || g, 'category', 'Bulk')) from generate_series(1, 1000) g))$$,
  '1000 rows are accepted (dry run)');
select throws_ok(
  $$select public.import_assets('a8000000-0000-0000-0000-000000000000', '[{"name":"X","category":"Y"}]', false)$$,
  'P0001', 'VALIDATION_FAILED', 'a real import needs an import id');

-- ══ Dry run: per-row validation ══
insert into vars select 'dry', public.import_assets('a8000000-0000-0000-0000-000000000000', (select v from vars where k = 'mixed'));


select is((select v -> 'dry_run' from vars where k = 'dry'), 'true'::jsonb, 'dry_run defaults to true');
select ok((select private.try_uuid(v ->> 'import_id') is not null from vars where k = 'dry'),
  'a dry run without an import id returns a fresh one');
select is((select v -> 'summary' from vars where k = 'dry'),
  '{"total":20,"valid":3,"invalid":17,"created":0,"skipped_duplicates":0,"plan_limit_exceeded":false,"slots_available":4999}'::jsonb,
  'dry-run summary counts valid and invalid rows and free slots');
select is((select count(*)::int from public.assets where organization_id = 'a8000000-0000-0000-0000-000000000000'), 1,
  'a dry run creates no assets');

select is((select status from dry_rows where idx = 0), 'valid', 'row 0: full row with mixed-case condition, location and department is valid');
select is((select status from dry_rows where idx = 1), 'valid', 'row 1: upper-case condition GOOD is valid');
select is((select status from dry_rows where idx = 18), 'valid', 'row 18: numeric serial, padded condition and location are valid');
select results_eq($$select codes, fields from dry_rows where idx = 2$$, $$values ('{REQUIRED}'::text[], '{name}'::text[])$$,
  'row 2: missing name');
select results_eq($$select codes, fields from dry_rows where idx = 3$$, $$values ('{REQUIRED}'::text[], '{category}'::text[])$$,
  'row 3: missing category');
select results_eq($$select codes, fields from dry_rows where idx = 4$$, $$values ('{TOO_LONG}'::text[], '{name}'::text[])$$,
  'row 4: name over 120 characters');
select results_eq($$select codes, fields from dry_rows where idx = 5$$, $$values ('{TOO_LONG}'::text[], '{category}'::text[])$$,
  'row 5: category over 60 characters');
select results_eq($$select codes, fields from dry_rows where idx = 6$$, $$values ('{TOO_LONG}'::text[], '{asset_tag}'::text[])$$,
  'row 6: asset tag over 32 characters');
select is((select codes from dry_rows where idx = 7), '{TOO_LONG,TOO_LONG,TOO_LONG}'::text[],
  'row 7: brand, model and serial number over 120 characters each reported');
select results_eq($$select codes, fields from dry_rows where idx = 8$$, $$values ('{TOO_LONG}'::text[], '{description}'::text[])$$,
  'row 8: description over 2000 characters');
select results_eq($$select codes, fields from dry_rows where idx = 9$$, $$values ('{INVALID_CONDITION}'::text[], '{condition}'::text[])$$,
  'row 9: unknown condition');
select results_eq($$select codes, fields from dry_rows where idx = 10$$, $$values ('{DUPLICATE_IN_FILE}'::text[], '{asset_tag}'::text[])$$,
  'row 10: tag repeated within the file (case-insensitive, trimmed)');
select results_eq($$select codes, fields from dry_rows where idx = 11$$, $$values ('{ASSET_TAG_TAKEN}'::text[], '{asset_tag}'::text[])$$,
  'row 11: tag clashes with an existing asset (case-insensitive)');
select results_eq($$select codes, fields from dry_rows where idx = 12$$, $$values ('{UNKNOWN_LOCATION}'::text[], '{location}'::text[])$$,
  'row 12: unknown location');
select results_eq($$select codes from dry_rows where idx = 13$$, $$values ('{UNKNOWN_LOCATION}'::text[])$$,
  'row 13: archived location is unknown');
select results_eq($$select codes, fields from dry_rows where idx = 14$$, $$values ('{UNKNOWN_DEPARTMENT}'::text[], '{department}'::text[])$$,
  'row 14: unknown department');
select results_eq($$select codes, fields from dry_rows where idx = 15$$, $$values ('{UNKNOWN_FIELD}'::text[], '{colour}'::text[])$$,
  'row 15: unknown column');
select ok((select 'INVALID_TYPE' = any (codes) from dry_rows where idx = 16), 'row 16: non-text value');
select results_eq($$select codes from dry_rows where idx = 17$$, $$values ('{INVALID_ROW}'::text[])$$,
  'row 17: a row that is not an object');
select is((select codes from dry_rows where idx = 19), '{UNKNOWN_DEPARTMENT,UNKNOWN_LOCATION}'::text[],
  'row 19: another organization''s location and department are unknown');
select is((select count(*)::int from dry_rows where status = 'invalid' and cardinality(codes) = 0), 0,
  'every invalid row carries at least one error');
select ok((select bool_and(jsonb_typeof(r -> 'errors') = 'array' and not r ? 'asset_id')
           from vars, jsonb_array_elements(v -> 'rows') r where k = 'dry'),
  'dry-run rows have an errors array and no asset_id');

-- ══ Real import with invalid rows: all-or-nothing ══
insert into vars select 'bad', public.import_assets('a8000000-0000-0000-0000-000000000000', (select v from vars where k = 'mixed'),
  false, 'a8400000-0000-0000-0000-000000000001');
select is((select v -> 'summary' ->> 'created' from vars where k = 'bad'), '0', 'nothing is created when any row is invalid');
select is((select v -> 'rows' -> 0 ->> 'status' from vars where k = 'bad'), 'valid', 'valid rows stay "valid" in a rejected import');
select is((select v ->> 'import_id' from vars where k = 'bad'), 'a8400000-0000-0000-0000-000000000001', 'the given import id is echoed');
select is((select count(*)::int from public.assets where organization_id = 'a8000000-0000-0000-0000-000000000000'), 1,
  'no assets exist after the rejected import');

-- ══ Real import ══
insert into vars values ('good', $json$[
  {"asset_tag":"IMP-1","name":"Laptop 1","category":"Laptop","condition":"New","location":"hq","department":"it"},
  {"name":"Chair","category":"Furniture","condition":"GOOD"},
  {"name":"Router","category":"Network","serial_number":12345}
]$json$);
insert into vars select 'run1', public.import_assets('a8000000-0000-0000-0000-000000000000', (select v from vars where k = 'good'),
  false, 'a8400000-0000-0000-0000-000000000002');

select is((select v -> 'summary' from vars where k = 'run1'),
  '{"total":3,"valid":3,"invalid":0,"created":3,"skipped_duplicates":0,"plan_limit_exceeded":false,"slots_available":4999}'::jsonb,
  'real import creates every row');
select is((select v -> 'dry_run' from vars where k = 'run1'), 'false'::jsonb, 'report says it was not a dry run');
select ok((select bool_and(r ->> 'status' = 'created' and private.try_uuid(r ->> 'asset_id') is not null)
           from vars, jsonb_array_elements(v -> 'rows') r where k = 'run1'),
  'every row is "created" with its asset id');
select results_eq(
  $$select a.asset_tag, a.condition::text, a.location_id, a.department_id, a.serial_number, a.created_by
    from public.assets a where a.id = (select (v -> 'rows' -> 0 ->> 'asset_id')::uuid from vars where k = 'run1')$$,
  $$values ('IMP-1'::text, 'new'::text, 'a8100000-0000-0000-0000-000000000001'::uuid, 'a8200000-0000-0000-0000-000000000001'::uuid,
            null::text, 'a8a00000-0000-0000-0000-000000000002'::uuid)$$,
  'row 0 resolved condition, location and department case-insensitively; created_by is the caller');
select is((select asset_tag from public.assets where id = (select (v -> 'rows' -> 1 ->> 'asset_id')::uuid from vars where k = 'run1')),
  'AST-0001', 'a row without a tag gets a generated tag');
select is((select condition::text from public.assets where id = (select (v -> 'rows' -> 1 ->> 'asset_id')::uuid from vars where k = 'run1')),
  'good', 'GOOD is stored as good');
select is((select serial_number from public.assets where id = (select (v -> 'rows' -> 2 ->> 'asset_id')::uuid from vars where k = 'run1')),
  '12345', 'a numeric serial number is stored as text');
select is((select count(*)::int from public.asset_history h
           where h.event = 'created' and h.asset_id in (select (r ->> 'asset_id')::uuid from vars, jsonb_array_elements(v -> 'rows') r where k = 'run1')),
  3, 'each imported asset has a created history event');
select is((select count(distinct client_id)::int from public.assets
           where id in (select (r ->> 'asset_id')::uuid from vars, jsonb_array_elements(v -> 'rows') r where k = 'run1')),
  3, 'each imported asset has its own client_id');
select is((select client_id from public.assets where id = (select (v -> 'rows' -> 0 ->> 'asset_id')::uuid from vars where k = 'run1')),
  (select (v #>> '{}')::uuid from vars where k = 'cid0'),
  'client_id is derived from organization, import id and row index');

-- ══ Idempotent re-run ══
insert into vars select 'run2', public.import_assets('a8000000-0000-0000-0000-000000000000', (select v from vars where k = 'good'),
  false, 'a8400000-0000-0000-0000-000000000002');
select is((select v -> 'summary' from vars where k = 'run2'),
  '{"total":3,"valid":0,"invalid":0,"created":0,"skipped_duplicates":3,"plan_limit_exceeded":false,"slots_available":4996}'::jsonb,
  're-running the same import id creates nothing');
select is((select array_agg(r ->> 'status') from vars, jsonb_array_elements(v -> 'rows') r where k = 'run2'),
  '{duplicate,duplicate,duplicate}'::text[], 'rows of the earlier run are reported as duplicates');
select is((select v -> 'rows' -> 0 ->> 'asset_id' from vars where k = 'run2'), (select v -> 'rows' -> 0 ->> 'asset_id' from vars where k = 'run1'),
  'duplicates point at the asset created earlier');
select is(public.import_assets('a8000000-0000-0000-0000-000000000000', (select v from vars where k = 'good'), true,
             'a8400000-0000-0000-0000-000000000002') -> 'summary' ->> 'skipped_duplicates', '3', 'a dry run with the same import id also reports the duplicates');
select is((select count(*)::int from public.assets where organization_id = 'a8000000-0000-0000-0000-000000000000'), 4,
  'still 4 assets after the re-runs');
select is(public.import_assets('a8000000-0000-0000-0000-000000000000', (select v from vars where k = 'good'))
             -> 'summary' ->> 'invalid', '1', 'a new import of the same file now clashes on IMP-1');

-- ══ Audit (read as the owner) ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000008a1","role":"authenticated"}';
select is((select count(*)::int from public.audit_logs where action = 'rpc:import_assets'
           and organization_id = 'a8000000-0000-0000-0000-000000000000'), 3,
  'every real import call is audited once (rejected, created, re-run); dry runs are not');
select results_eq(
  $$select entity_type, (after ->> 'created')::int, (after ->> 'total')::int, after ? 'rows', actor_user_id
    from public.audit_logs where action = 'rpc:import_assets' and entity_id = 'a8400000-0000-0000-0000-000000000002'
    order by id limit 1$$,
  $$values ('asset_import'::text, 3, 3, false, '00000000-0000-0000-0000-0000000008a2'::uuid)$$,
  'the import audit entry holds the summary, not the rows');
select is((select count(*)::int from public.audit_logs where action = 'insert' and entity_type = 'assets'
           and entity_id in (select (r ->> 'asset_id')::uuid from vars, jsonb_array_elements(v -> 'rows') r where k = 'run1')),
  3, 'each imported asset has its row audit entry');

-- ══ Plan limit (Org C, free: 25) ══
select lives_ok(
  $$insert into public.assets (client_id, organization_id, name, category)
    select gen_random_uuid(), 'c8000000-0000-0000-0000-000000000000', 'Desk ' || g, 'Furniture' from generate_series(1, 23) g$$,
  'owner fills Org C to 23 of 25');
insert into vars values ('three', '[{"name":"A","category":"X"},{"name":"B","category":"X"},{"name":"C","category":"X"}]');
select is((public.import_assets('c8000000-0000-0000-0000-000000000000', (select v from vars where k = 'three')) -> 'summary')
             - '{total,invalid,created,skipped_duplicates}'::text[],
  '{"valid":3,"plan_limit_exceeded":true,"slots_available":2}'::jsonb,
  'a dry run reports that the plan limit would be exceeded');
select throws_ok(
  $$select public.import_assets('c8000000-0000-0000-0000-000000000000', (select v from vars where k = 'three'), false,
      'c8400000-0000-0000-0000-000000000001')$$,
  'P0001', 'PLAN_LIMIT_REACHED', 'a real import over the plan limit raises');
select is((select count(*)::int from public.assets where organization_id = 'c8000000-0000-0000-0000-000000000000'), 23,
  'nothing was created by the refused import');
select is((select (x.v -> 'summary' ->> 'created')::int from (select public.import_assets('c8000000-0000-0000-0000-000000000000',
             '[{"name":"A","category":"X"},{"name":"B","category":"X"}]', false, 'c8400000-0000-0000-0000-000000000002') as v) x),
  2, 'an import that fits the remaining slots succeeds');

-- ══ Cross-organization isolation ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000008b1","role":"authenticated"}';
select is((select (x.v -> 'summary' ->> 'valid')::int from (select public.import_assets('b8000000-0000-0000-0000-000000000000',
             '[{"asset_tag":"IMP-1","name":"X","category":"Y","location":"b hq","department":"b sales"}]') as v) x),
  1, 'tags are per organization: IMP-1 is free in Org B, and B''s own names resolve');
select is((select (x.v -> 'summary' ->> 'skipped_duplicates')::int from (select public.import_assets('b8000000-0000-0000-0000-000000000000',
             (select v from vars where k = 'good'), true, 'a8400000-0000-0000-0000-000000000002') as v) x),
  0, 'reusing another organization''s import id does not see its assets');

-- ══ Export ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000008a1","role":"authenticated"}';
update public.assets set archived_at = now() where client_id = 'a8300000-0000-0000-0000-000000000001';

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000008a3","role":"authenticated"}';
select is((select count(*)::int from public.export_assets('a8000000-0000-0000-0000-000000000000')), 3,
  'members can export; archived assets are excluded by default');
select is((select count(*)::int from public.export_assets('a8000000-0000-0000-0000-000000000000', true)), 4,
  'p_include_archived includes archived assets');
select results_eq(
  $$select asset_tag, location, department, status::text, condition::text from public.export_assets('a8000000-0000-0000-0000-000000000000')
    where asset_tag = 'IMP-1'$$,
  $$values ('IMP-1'::text, 'HQ'::text, 'IT'::text, 'available'::text, 'new'::text)$$,
  'export carries location and department names and the current status');
select ok((select bool_and(not to_jsonb(e) ? 'qr_token') from public.export_assets('a8000000-0000-0000-0000-000000000000', true) e),
  'exported rows never contain qr_token');
select is((select array_agg(asset_tag) from public.export_assets('a8000000-0000-0000-0000-000000000000', true)),
  '{AST-0001,AST-0002,exist-1,IMP-1}'::text[], 'rows are ordered by asset tag');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000008b1","role":"authenticated"}';
select throws_ok($$select * from public.export_assets('a8000000-0000-0000-0000-000000000000')$$,
  'P0001', 'NOT_AUTHORIZED', 'another organization cannot export Org A');
select is((select count(*)::int from public.export_assets('b8000000-0000-0000-0000-000000000000', true)), 0,
  'Org B export shows none of Org A''s assets');

reset role;
set local role anon;
set local request.jwt.claims = '{"role":"anon"}';
select throws_ok($$select * from public.export_assets('a8000000-0000-0000-0000-000000000000')$$,
  '42501', null, 'anon cannot export');
select throws_ok($$select public.import_assets('a8000000-0000-0000-0000-000000000000', '[]')$$,
  '42501', null, 'anon cannot import');

select * from finish();
rollback;
