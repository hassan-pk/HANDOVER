-- M2: assets, asset photos, asset history, QR codes and the asset-photos storage bucket.
begin;
create extension if not exists pgtap with schema extensions;
select plan(113);

create temp table vars (k text primary key, v jsonb);
grant all on vars to authenticated, anon;

-- ── Fixtures (as table owner) ──
-- Org A: owner a1, manager a2, member a3. Org B: owner b1. Org C (plan-limit tests): owner a1.
insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-0000000002a1', 'owner-a@example.com',   '{"full_name":"Ann Owner"}'),
  ('00000000-0000-0000-0000-0000000002a2', 'manager-a@example.com', '{"full_name":"Max Manager"}'),
  ('00000000-0000-0000-0000-0000000002a3', 'member-a@example.com',  '{"full_name":"Mia Member"}'),
  ('00000000-0000-0000-0000-0000000002b1', 'owner-b@example.com',   '{"full_name":"Bo Other"}');

insert into public.organizations (id, name, created_by) values
  ('a2000000-0000-0000-0000-000000000000', 'Org A', '00000000-0000-0000-0000-0000000002a1'),
  ('b2000000-0000-0000-0000-000000000000', 'Org B', '00000000-0000-0000-0000-0000000002b1'),
  ('c2000000-0000-0000-0000-000000000000', 'Org C', '00000000-0000-0000-0000-0000000002a1');
insert into public.organization_members (id, organization_id, user_id, role) values
  ('a2a00000-0000-0000-0000-000000000001', 'a2000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000002a1', 'owner'),
  ('a2a00000-0000-0000-0000-000000000002', 'a2000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000002a2', 'manager'),
  ('a2a00000-0000-0000-0000-000000000003', 'a2000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000002a3', 'member'),
  ('b2b00000-0000-0000-0000-000000000001', 'b2000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000002b1', 'owner'),
  ('c2c00000-0000-0000-0000-000000000001', 'c2000000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-0000000002a1', 'owner');
insert into public.subscriptions (organization_id) values
  ('a2000000-0000-0000-0000-000000000000'), ('b2000000-0000-0000-0000-000000000000'), ('c2000000-0000-0000-0000-000000000000');
insert into public.locations (id, organization_id, name, archived_at) values
  ('a2100000-0000-0000-0000-000000000001', 'a2000000-0000-0000-0000-000000000000', 'HQ', null),
  ('a2100000-0000-0000-0000-000000000002', 'a2000000-0000-0000-0000-000000000000', 'Closed site', now()),
  ('b2100000-0000-0000-0000-000000000001', 'b2000000-0000-0000-0000-000000000000', 'B HQ', null);
insert into public.departments (id, organization_id, name) values
  ('a2200000-0000-0000-0000-000000000001', 'a2000000-0000-0000-0000-000000000000', 'IT'),
  ('b2200000-0000-0000-0000-000000000001', 'b2000000-0000-0000-0000-000000000000', 'B IT');

-- ══ Anonymous callers ══
select ok(not has_function_privilege('anon', 'public.create_asset(jsonb)', 'EXECUTE'), 'anon cannot execute create_asset');
select ok(not has_function_privilege('anon', 'public.resolve_qr(text)', 'EXECUTE'), 'anon cannot execute resolve_qr');
select ok(not has_function_privilege('anon', 'public.rotate_qr_token(uuid)', 'EXECUTE'), 'anon cannot execute rotate_qr_token');
select ok(not has_function_privilege('anon', 'public.asset_categories(uuid)', 'EXECUTE'), 'anon cannot execute asset_categories');

set local role anon;
set local request.jwt.claims = '{"role":"anon"}';
select throws_ok($$select public.resolve_qr('x')$$, '42501', null, 'anon call to resolve_qr is refused');
select throws_ok($$select * from public.assets$$, '42501', null, 'anon cannot read assets');

-- ══ Plain member cannot create ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000002a3","role":"authenticated"}';
select throws_ok(
  $$insert into public.assets (client_id, organization_id, name, category)
    values ('a3000000-0000-0000-0000-0000000000ff', 'a2000000-0000-0000-0000-000000000000', 'Sneaky', 'Laptop')$$,
  'P0001', 'NOT_AUTHORIZED', 'members cannot insert assets');
select throws_ok(
  $$select public.create_asset('{"client_id":"a3000000-0000-0000-0000-0000000000fe","organization_id":"a2000000-0000-0000-0000-000000000000","name":"X","category":"Y"}')$$,
  'P0001', 'NOT_AUTHORIZED', 'members cannot create assets through the RPC');

-- ══ Manager creates assets ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000002a2","role":"authenticated"}';

select throws_ok(
  $$insert into public.assets (client_id, organization_id, name, category, created_by)
    values ('a3000000-0000-0000-0000-0000000000fd', 'a2000000-0000-0000-0000-000000000000', 'Spoof', 'Laptop',
            'a2a00000-0000-0000-0000-000000000001')$$,
  '42501', null, 'created_by cannot be written by clients');
select throws_ok(
  $$insert into public.assets (client_id, organization_id, name, category, status)
    values ('a3000000-0000-0000-0000-0000000000fc', 'a2000000-0000-0000-0000-000000000000', 'Spoof', 'Laptop', 'assigned')$$,
  '42501', null, 'status cannot be set on insert by clients');

select lives_ok(
  $$insert into public.assets (client_id, organization_id, name, category, brand, serial_number, location_id, department_id, condition)
    values ('a3000000-0000-0000-0000-000000000001', 'a2000000-0000-0000-0000-000000000000', '  Dell XPS 13 ', ' Laptop ',
            '  ', ' SN-1 ', 'a2100000-0000-0000-0000-000000000001', 'a2200000-0000-0000-0000-000000000001', 'new')$$,
  'manager can insert an asset');
select lives_ok(
  $$insert into public.assets (client_id, organization_id, asset_tag, name, category)
    values ('a3000000-0000-0000-0000-000000000002', 'a2000000-0000-0000-0000-000000000000', '   ', 'ThinkPad', 'Laptop')$$,
  'blank asset tag is generated');
select lives_ok(
  $$insert into public.assets (client_id, organization_id, asset_tag, name, category)
    values ('a3000000-0000-0000-0000-000000000003', 'a2000000-0000-0000-0000-000000000000', ' LAP-0042 ', 'MacBook', 'Laptop')$$,
  'explicit asset tag is accepted');

select results_eq(
  $$select asset_tag, name, category, brand, serial_number, status::text, condition::text, created_by
    from public.assets where client_id = 'a3000000-0000-0000-0000-000000000001'$$,
  $$values ('AST-0001'::text, 'Dell XPS 13'::text, 'Laptop'::text, null::text, 'SN-1'::text, 'available'::text, 'new'::text,
            'a2a00000-0000-0000-0000-000000000002'::uuid)$$,
  'first asset gets AST-0001, trimmed fields, status available and the caller as creator');
select is((select asset_tag from public.assets where client_id = 'a3000000-0000-0000-0000-000000000002'), 'AST-0002',
  'second generated tag is AST-0002');
select is((select asset_tag from public.assets where client_id = 'a3000000-0000-0000-0000-000000000003'), 'LAP-0042',
  'explicit tag is kept (trimmed)');
select is((select length(qr_token) from public.assets where client_id = 'a3000000-0000-0000-0000-000000000001'), 22,
  'qr_token is a 22-character random token');

select throws_ok(
  $$insert into public.assets (client_id, organization_id, asset_tag, name, category)
    values ('a3000000-0000-0000-0000-0000000000fb', 'a2000000-0000-0000-0000-000000000000', 'lap-0042', 'Dup', 'Laptop')$$,
  'P0001', 'ASSET_TAG_TAKEN', 'asset tags are unique per organization, case-insensitively');
select throws_ok(
  $$update public.assets set asset_tag = 'ast-0001' where client_id = 'a3000000-0000-0000-0000-000000000002'$$,
  'P0001', 'ASSET_TAG_TAKEN', 'renaming to a taken tag is rejected');
select throws_ok(
  $$insert into public.assets (client_id, organization_id, name, category, location_id)
    values ('a3000000-0000-0000-0000-0000000000fa', 'a2000000-0000-0000-0000-000000000000', 'X', 'Laptop',
            'b2100000-0000-0000-0000-000000000001')$$,
  'P0001', 'VALIDATION_FAILED', 'location from another organization is rejected');
select throws_ok(
  $$insert into public.assets (client_id, organization_id, name, category, location_id)
    values ('a3000000-0000-0000-0000-0000000000f9', 'a2000000-0000-0000-0000-000000000000', 'X', 'Laptop',
            'a2100000-0000-0000-0000-000000000002')$$,
  'P0001', 'VALIDATION_FAILED', 'archived location is rejected');
select throws_ok(
  $$update public.assets set department_id = 'b2200000-0000-0000-0000-000000000001'
    where client_id = 'a3000000-0000-0000-0000-000000000001'$$,
  'P0001', 'VALIDATION_FAILED', 'department from another organization is rejected on update');
select throws_ok(
  $$insert into public.assets (client_id, organization_id, name, category)
    values ('a3000000-0000-0000-0000-0000000000f8', 'a2000000-0000-0000-0000-000000000000', '   ', 'Laptop')$$,
  'P0001', 'VALIDATION_FAILED', 'blank name is rejected');
select throws_ok(
  $$insert into public.assets (client_id, organization_id, name, category)
    values ('a3000000-0000-0000-0000-0000000000f7', 'a2000000-0000-0000-0000-000000000000', 'X', repeat('c', 61))$$,
  'P0001', 'VALIDATION_FAILED', 'category over 60 characters is rejected');
select throws_ok(
  $$insert into public.assets (client_id, organization_id, name, category)
    values ('a3000000-0000-0000-0000-0000000000f6', 'b2000000-0000-0000-0000-000000000000', 'X', 'Laptop')$$,
  'P0001', 'NOT_AUTHORIZED', 'manager of A cannot create assets in B');

-- ══ create_asset RPC ══
insert into vars select 'c4', public.create_asset(
  '{"client_id":"a3000000-0000-0000-0000-000000000004","organization_id":"a2000000-0000-0000-0000-000000000000",
    "name":"iPhone 15","category":"Phone","condition":"good","created_by":"a2a00000-0000-0000-0000-000000000001",
    "status":"assigned"}');
select ok((select v ? 'id' and v ? 'qr_token' and v ? 'asset_tag' and v ? 'updated_at' from vars where k = 'c4'),
  'create_asset returns the asset row');
select is((select v ->> 'asset_tag' from vars where k = 'c4'), 'AST-0003', 'create_asset generates the next tag');
select results_eq(
  $$select created_by, status::text from public.assets where client_id = 'a3000000-0000-0000-0000-000000000004'$$,
  $$values ('a2a00000-0000-0000-0000-000000000002'::uuid, 'available'::text)$$,
  'create_asset ignores created_by and status from the payload');
insert into vars select 'c4_again', public.create_asset(
  '{"client_id":"a3000000-0000-0000-0000-000000000004","organization_id":"a2000000-0000-0000-0000-000000000000",
    "name":"iPhone 15","category":"Phone"}');
select is((select v ->> 'id' from vars where k = 'c4_again'), (select v ->> 'id' from vars where k = 'c4'),
  'replaying create_asset returns the same asset');
select is((select count(*)::int from public.assets where client_id = 'a3000000-0000-0000-0000-000000000004'), 1,
  'replaying create_asset creates no duplicate');
select throws_ok($$select public.create_asset('{"client_id":"a3000000-0000-0000-0000-0000000000f5","organization_id":"a2000000-0000-0000-0000-000000000000","category":"X"}')$$,
  'P0001', 'VALIDATION_FAILED', 'create_asset requires a name');
select throws_ok($$select public.create_asset('{"client_id":"nope","organization_id":"a2000000-0000-0000-0000-000000000000","name":"X","category":"X"}')$$,
  'P0001', 'VALIDATION_FAILED', 'create_asset requires a UUID client_id');
select throws_ok($$select public.create_asset('{"client_id":"a3000000-0000-0000-0000-0000000000f4","organization_id":"a2000000-0000-0000-0000-000000000000","name":"X","category":"X","condition":"shiny"}')$$,
  'P0001', 'VALIDATION_FAILED', 'create_asset rejects an unknown condition');

-- Explicit tag that collides with the sequence: the generator skips it.
select lives_ok(
  $$insert into public.assets (client_id, organization_id, asset_tag, name, category)
    values ('a3000000-0000-0000-0000-000000000005', 'a2000000-0000-0000-0000-000000000000', 'ast-0004', 'Dell U2720', 'Monitor')$$,
  'tag in the generator''s format can be chosen explicitly');
select lives_ok(
  $$insert into public.assets (client_id, organization_id, name, category)
    values ('a3000000-0000-0000-0000-000000000006', 'a2000000-0000-0000-0000-000000000000', 'Old Printer', 'Printer')$$,
  'another generated asset');
select is((select asset_tag from public.assets where client_id = 'a3000000-0000-0000-0000-000000000006'), 'AST-0005',
  'generator skips tags already taken');

-- PostgREST replay: POST with Prefer: resolution=ignore-duplicates, on_conflict=client_id.
select lives_ok(
  $$insert into public.assets (client_id, organization_id, asset_tag, name, category)
    values ('a3000000-0000-0000-0000-000000000003', 'a2000000-0000-0000-0000-000000000000', 'LAP-0042', 'MacBook', 'Laptop')
    on conflict (client_id) do nothing$$,
  'replayed POST with ignore-duplicates succeeds');
select is((select count(*)::int from public.assets where organization_id = 'a2000000-0000-0000-0000-000000000000'), 6,
  'replayed POST adds no row');

-- ══ Updates, status rules, archive ══
select lives_ok(
  $$update public.assets set name = 'Dell XPS 13 (2024)', condition = 'good' where client_id = 'a3000000-0000-0000-0000-000000000001'$$,
  'manager can edit an asset');
select throws_ok(
  $$update public.assets set name = ' ' where client_id = 'a3000000-0000-0000-0000-000000000001'$$,
  'P0001', 'VALIDATION_FAILED', 'blank name is rejected on update');
select throws_ok(
  $$update public.assets set qr_token = 'chosen' where client_id = 'a3000000-0000-0000-0000-000000000001'$$,
  '42501', null, 'qr_token cannot be written by clients');
select throws_ok(
  $$update public.assets set status = 'assigned' where client_id = 'a3000000-0000-0000-0000-000000000002'$$,
  'P0001', 'ASSET_STATUS_MANAGED', 'clients cannot set status to assigned');
select lives_ok(
  $$update public.assets set status = 'maintenance' where client_id = 'a3000000-0000-0000-0000-000000000005'$$,
  'clients can set other statuses');
set local handover.internal = 'on';
select lives_ok(
  $$update public.assets set status = 'assigned' where client_id = 'a3000000-0000-0000-0000-000000000002'$$,
  'handover RPCs (handover.internal) can set status to assigned');
set local handover.internal = 'off';
select throws_ok(
  $$update public.assets set status = 'available' where client_id = 'a3000000-0000-0000-0000-000000000002'$$,
  'P0001', 'ASSET_STATUS_MANAGED', 'clients cannot move an asset out of assigned');
select throws_ok(
  $$update public.assets set archived_at = now() where client_id = 'a3000000-0000-0000-0000-000000000002'$$,
  'P0001', 'ASSET_ASSIGNED', 'an assigned asset cannot be archived');
select lives_ok(
  $$update public.assets set archived_at = '2001-01-01' where client_id = 'a3000000-0000-0000-0000-000000000006'$$,
  'manager can archive an asset');
select ok((select archived_at > now() - interval '1 minute' from public.assets where client_id = 'a3000000-0000-0000-0000-000000000006'),
  'archived_at comes from the server clock');
select lives_ok(
  $$update public.assets set archived_at = null where client_id = 'a3000000-0000-0000-0000-000000000005'$$,
  'clearing archived_at on an active asset is harmless');

-- ══ Photos ══
insert into vars select 'asset1', to_jsonb(id::text) from public.assets where client_id = 'a3000000-0000-0000-0000-000000000001';
insert into vars select 'asset5', to_jsonb(id::text) from public.assets where client_id = 'a3000000-0000-0000-0000-000000000005';

select lives_ok(
  $$insert into public.asset_photos (organization_id, asset_id, storage_path, is_primary)
    select 'a2000000-0000-0000-0000-000000000000', a.id, 'a2000000-0000-0000-0000-000000000000/' || a.id || '/p1.jpg', true
    from public.assets a where a.client_id = 'a3000000-0000-0000-0000-000000000001'$$,
  'manager can add a photo');
select lives_ok(
  $$insert into public.asset_photos (organization_id, asset_id, storage_path, is_primary)
    select 'a2000000-0000-0000-0000-000000000000', a.id, 'a2000000-0000-0000-0000-000000000000/' || a.id || '/p2.WEBP', true
    from public.assets a where a.client_id = 'a3000000-0000-0000-0000-000000000001'$$,
  'a second primary photo is accepted');
select results_eq(
  $$select storage_path like '%/p2.WEBP' from public.asset_photos where asset_id = (select (v#>>'{}')::uuid from vars where k = 'asset1') and is_primary$$,
  $$values (true)$$,
  'only the newest primary photo stays primary');
select lives_ok(
  $$update public.asset_photos set is_primary = true where storage_path like '%/p1.jpg'$$,
  'primary photo can be switched back');
select is((select storage_path like '%/p1.jpg' from public.asset_photos where asset_id = (select (v#>>'{}')::uuid from vars where k = 'asset1') and is_primary),
  true, 'switching the primary photo clears the previous one');
select ok((select created_by = 'a2a00000-0000-0000-0000-000000000002' from public.asset_photos where storage_path like '%/p1.jpg'),
  'photo created_by is the caller');

select throws_ok(
  $$insert into public.asset_photos (organization_id, asset_id, storage_path)
    select 'a2000000-0000-0000-0000-000000000000', a.id, 'b2000000-0000-0000-0000-000000000000/' || a.id || '/x.jpg'
    from public.assets a where a.client_id = 'a3000000-0000-0000-0000-000000000001'$$,
  'P0001', 'VALIDATION_FAILED', 'photo path must start with the organization id');
select throws_ok(
  $$insert into public.asset_photos (organization_id, asset_id, storage_path)
    select 'a2000000-0000-0000-0000-000000000000', a.id, 'a2000000-0000-0000-0000-000000000000/' || a.id || '/x.gif'
    from public.assets a where a.client_id = 'a3000000-0000-0000-0000-000000000001'$$,
  'P0001', 'VALIDATION_FAILED', 'photo path must have an image extension');
select throws_ok(
  $$insert into public.asset_photos (organization_id, asset_id, storage_path)
    select 'a2000000-0000-0000-0000-000000000000', a.id, 'a2000000-0000-0000-0000-000000000000/' || a.id || '/../x.jpg'
    from public.assets a where a.client_id = 'a3000000-0000-0000-0000-000000000001'$$,
  'P0001', 'VALIDATION_FAILED', 'photo path cannot contain further folders');
select throws_ok(
  $$insert into public.asset_photos (organization_id, asset_id, storage_path)
    select 'a2000000-0000-0000-0000-000000000000', a.id,
      'a2000000-0000-0000-0000-000000000000/' || (select id from public.assets where client_id = 'a3000000-0000-0000-0000-000000000002') || '/x.jpg'
    from public.assets a where a.client_id = 'a3000000-0000-0000-0000-000000000001'$$,
  'P0001', 'VALIDATION_FAILED', 'photo path must name the photo''s asset');

-- Ten photos per asset at most (2 exist).
select lives_ok(
  $$insert into public.asset_photos (organization_id, asset_id, storage_path)
    select 'a2000000-0000-0000-0000-000000000000', a.id, 'a2000000-0000-0000-0000-000000000000/' || a.id || '/m' || g || '.jpg'
    from public.assets a, generate_series(1, 8) g where a.client_id = 'a3000000-0000-0000-0000-000000000001'$$,
  'up to 10 photos per asset');
select throws_ok(
  $$insert into public.asset_photos (organization_id, asset_id, storage_path)
    select 'a2000000-0000-0000-0000-000000000000', a.id, 'a2000000-0000-0000-0000-000000000000/' || a.id || '/m11.jpg'
    from public.assets a where a.client_id = 'a3000000-0000-0000-0000-000000000001'$$,
  'P0001', 'VALIDATION_FAILED', 'the 11th photo is rejected');
select lives_ok($$delete from public.asset_photos where storage_path like '%/m8.jpg'$$, 'manager can remove a photo');

-- ══ History ══
select results_eq(
  $$select event, actor_member_id from public.asset_history
    where asset_id = (select (v#>>'{}')::uuid from vars where k = 'asset1') order by occurred_at, event$$,
  $$select e, 'a2a00000-0000-0000-0000-000000000002'::uuid
    from unnest(array['created', 'photo_added', 'photo_added', 'photo_added', 'photo_added', 'photo_added', 'photo_added',
                      'photo_added', 'photo_added', 'photo_added', 'photo_added', 'photo_removed', 'updated']) e$$,
  'history records creation, photo changes and edits with the acting member');
select is(
  (select details -> 'changes' from public.asset_history
   where asset_id = (select (v#>>'{}')::uuid from vars where k = 'asset1') and event = 'updated'),
  '{"name": {"new": "Dell XPS 13 (2024)", "old": "Dell XPS 13"}, "condition": {"new": "good", "old": "new"}}'::jsonb,
  'updated event lists the changed fields old → new');
select is(
  (select array_agg(event order by event) from public.asset_history
   where asset_id = (select id from public.assets where client_id = 'a3000000-0000-0000-0000-000000000002')),
  array['created', 'status_changed'], 'status changes are recorded');
select is(
  (select details from public.asset_history
   where asset_id = (select id from public.assets where client_id = 'a3000000-0000-0000-0000-000000000002') and event = 'status_changed'),
  '{"from": "available", "to": "assigned"}'::jsonb, 'status_changed records from and to');
select is(
  (select count(*)::int from public.asset_history
   where asset_id = (select id from public.assets where client_id = 'a3000000-0000-0000-0000-000000000006') and event = 'archived'),
  1, 'archiving is recorded');
select throws_ok(
  $$insert into public.asset_history (organization_id, asset_id, event)
    values ('a2000000-0000-0000-0000-000000000000', (select (v#>>'{}')::uuid from vars where k = 'asset1'), 'forged')$$,
  '42501', null, 'clients cannot write history');

-- ══ resolve_qr / rotate_qr_token ══
insert into vars select 'tok1', to_jsonb(qr_token) from public.assets where client_id = 'a3000000-0000-0000-0000-000000000001';
insert into vars select 'tok6', to_jsonb(qr_token) from public.assets where client_id = 'a3000000-0000-0000-0000-000000000006';

-- ══ As the plain member of A ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000002a3","role":"authenticated"}';
select is((select count(*)::int from public.assets), 6, 'members read all assets of their organization');
select is((select count(*)::int from public.asset_photos), 9, 'members read photos');
select ok((select count(*) from public.asset_history) > 0, 'members read history');

select is(public.resolve_qr((select v#>>'{}' from vars where k = 'tok1')),
  jsonb_build_object('asset_id', (select v#>>'{}' from vars where k = 'asset1'), 'organization_id', 'a2000000-0000-0000-0000-000000000000'),
  'resolve_qr returns asset and organization for a member');
select is(public.resolve_qr((select v#>>'{}' from vars where k = 'tok6')) ->> 'organization_id', 'a2000000-0000-0000-0000-000000000000',
  'archived assets still resolve');
select throws_ok($$select public.resolve_qr('does-not-exist')$$, 'P0001', 'ASSET_NOT_FOUND', 'unknown token is ASSET_NOT_FOUND');
select throws_ok($$select public.rotate_qr_token((select (v#>>'{}')::uuid from vars where k = 'asset1'))$$,
  'P0001', 'NOT_AUTHORIZED', 'members cannot rotate QR tokens');

-- Member writes that RLS hides affect no rows (verified as table owner below).
update public.assets set name = 'Member edit' where client_id = 'a3000000-0000-0000-0000-000000000003';
delete from public.asset_photos;
select throws_ok(
  $$insert into public.asset_photos (organization_id, asset_id, storage_path)
    values ('a2000000-0000-0000-0000-000000000000', (select (v#>>'{}')::uuid from vars where k = 'asset5'),
            'a2000000-0000-0000-0000-000000000000/' || (select v#>>'{}' from vars where k = 'asset5') || '/x.jpg')$$,
  'P0001', 'NOT_AUTHORIZED', 'members cannot add photos');

select results_eq($$select * from public.asset_categories('a2000000-0000-0000-0000-000000000000')$$,
  $$values ('Laptop'::text), ('Monitor'), ('Phone')$$,
  'asset_categories orders by usage then name and skips archived assets');

-- ══ As the owner of B ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000002b1","role":"authenticated"}';
select is((select count(*)::int from public.assets), 0, 'other organizations cannot read assets of A');
select is((select count(*)::int from public.asset_photos), 0, 'other organizations cannot read photos of A');
select is((select count(*)::int from public.asset_history), 0, 'other organizations cannot read history of A');
select throws_ok($$select public.resolve_qr((select v#>>'{}' from vars where k = 'tok1'))$$,
  'P0001', 'ASSET_NOT_FOUND', 'tokens of another organization are ASSET_NOT_FOUND');
select throws_ok($$select public.rotate_qr_token((select (v#>>'{}')::uuid from vars where k = 'asset1'))$$,
  'P0001', 'ASSET_NOT_FOUND', 'cannot rotate tokens of another organization');
select throws_ok($$select * from public.asset_categories('a2000000-0000-0000-0000-000000000000')$$,
  'P0001', 'NOT_AUTHORIZED', 'asset_categories is for members only');
select throws_ok(
  $$select public.create_asset('{"client_id":"a3000000-0000-0000-0000-000000000001","organization_id":"b2000000-0000-0000-0000-000000000000","name":"X","category":"X"}')$$,
  'P0001', 'VALIDATION_FAILED', 'create_asset does not reveal another organization''s asset by client_id');
select throws_ok(
  $$insert into public.asset_photos (organization_id, asset_id, storage_path)
    values ('b2000000-0000-0000-0000-000000000000', (select (v#>>'{}')::uuid from vars where k = 'asset5'),
            'b2000000-0000-0000-0000-000000000000/' || (select v#>>'{}' from vars where k = 'asset5') || '/x.jpg')$$,
  'P0001', 'VALIDATION_FAILED', 'photo organization must match the asset''s organization');
update public.assets set name = 'Hijacked';

-- ══ Rotation (manager of A) ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000002a2","role":"authenticated"}';
insert into vars select 'rot', public.rotate_qr_token((select (v#>>'{}')::uuid from vars where k = 'asset1'));
select is(length((select v ->> 'qr_token' from vars where k = 'rot')), 22, 'rotate_qr_token returns a new 22-character token');
select throws_ok($$select public.resolve_qr((select v#>>'{}' from vars where k = 'tok1'))$$,
  'P0001', 'ASSET_NOT_FOUND', 'the old token stops resolving');
select is(public.resolve_qr((select v ->> 'qr_token' from vars where k = 'rot')) ->> 'asset_id',
  (select v#>>'{}' from vars where k = 'asset1'), 'the new token resolves');
select is((select count(*)::int from public.asset_history
           where asset_id = (select (v#>>'{}')::uuid from vars where k = 'asset1') and event = 'qr_rotated'),
  1, 'rotation is recorded in history');
select throws_ok(
  $$update public.assets set status = 'available' where client_id = 'a3000000-0000-0000-0000-000000000002'$$,
  'P0001', 'ASSET_STATUS_MANAGED', 'rotation does not leave the status guard open');

-- ══ Storage policies ══
-- Recent Supabase Storage versions block direct SQL deletes unless this is set (the Storage API sets it).
set local storage.allow_delete_query = 'true';
select lives_ok(
  $$insert into storage.objects (bucket_id, name)
    values ('asset-photos', 'a2000000-0000-0000-0000-000000000000/' || (select v#>>'{}' from vars where k = 'asset1') || '/p1.jpg')$$,
  'manager can upload into the organization folder');
select throws_ok(
  $$insert into storage.objects (bucket_id, name) values ('asset-photos', 'b2000000-0000-0000-0000-000000000000/x/p.jpg')$$,
  '42501', null, 'manager cannot upload into another organization''s folder');
select throws_ok(
  $$insert into storage.objects (bucket_id, name) values ('asset-photos', 'not-a-uuid/x/p.jpg')$$,
  '42501', null, 'a malformed folder is denied');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000002a3","role":"authenticated"}';
select throws_ok(
  $$insert into storage.objects (bucket_id, name) values ('asset-photos', 'a2000000-0000-0000-0000-000000000000/x/p.jpg')$$,
  '42501', null, 'members cannot upload asset photos');
select is((select count(*)::int from storage.objects where bucket_id = 'asset-photos'), 1, 'members can see their organization''s photo files');
delete from storage.objects;

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000002b1","role":"authenticated"}';
select is((select count(*)::int from storage.objects), 0, 'other organizations cannot see photo files');
delete from storage.objects;

-- ══ Plan limit (Org C, free plan = 25 active assets) ══
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-0000000002a1","role":"authenticated"}';
select lives_ok(
  $$insert into public.assets (client_id, organization_id, name, category)
    select gen_random_uuid(), 'c2000000-0000-0000-0000-000000000000', 'Chair ' || g, 'Furniture' from generate_series(1, 25) g$$,
  'free plan allows 25 assets');
select throws_ok(
  $$insert into public.assets (client_id, organization_id, name, category)
    values (gen_random_uuid(), 'c2000000-0000-0000-0000-000000000000', 'Chair 26', 'Furniture')$$,
  'P0001', 'PLAN_LIMIT_REACHED', 'the 26th asset is refused');
update public.assets set archived_at = now() where organization_id = 'c2000000-0000-0000-0000-000000000000' and name = 'Chair 1';
select lives_ok(
  $$insert into public.assets (client_id, organization_id, name, category)
    values (gen_random_uuid(), 'c2000000-0000-0000-0000-000000000000', 'Chair 26', 'Furniture')$$,
  'archived assets do not count against the plan');
select throws_ok(
  $$update public.assets set archived_at = null where organization_id = 'c2000000-0000-0000-0000-000000000000' and name = 'Chair 1'$$,
  'P0001', 'PLAN_LIMIT_REACHED', 'restoring an asset over the limit is refused');
select is((select max(asset_tag) from public.assets where organization_id = 'c2000000-0000-0000-0000-000000000000'), 'AST-0026',
  'tag sequences are per organization');
select throws_ok(
  $$update public.organizations set next_asset_seq = 1 where id = 'c2000000-0000-0000-0000-000000000000'$$,
  '42501', null, 'the asset tag counter cannot be changed directly');

-- ══ As table owner: immutable columns, append-only history, effects of hidden writes ══
reset role;
select throws_ok(
  $$update public.assets set organization_id = 'b2000000-0000-0000-0000-000000000000' where client_id = 'a3000000-0000-0000-0000-000000000003'$$,
  'P0001', 'VALIDATION_FAILED', 'organization_id is immutable');
select throws_ok(
  $$update public.assets set qr_token = 'chosen' where client_id = 'a3000000-0000-0000-0000-000000000003'$$,
  'P0001', 'VALIDATION_FAILED', 'qr_token changes only through rotate_qr_token');
select throws_ok(
  $$update public.assets set created_by = 'a2a00000-0000-0000-0000-000000000001' where client_id = 'a3000000-0000-0000-0000-000000000003'$$,
  'P0001', 'VALIDATION_FAILED', 'created_by is immutable');
select throws_ok($$update public.asset_history set event = 'tampered'$$, 'P0001', 'APPEND_ONLY', 'history rows cannot be edited');
select throws_ok($$delete from public.asset_history$$, 'P0001', 'APPEND_ONLY', 'history rows cannot be deleted');
select is((select name from public.assets where client_id = 'a3000000-0000-0000-0000-000000000003'), 'MacBook',
  'members and other organizations cannot edit assets');
select is((select count(*)::int from public.asset_photos), 9, 'members cannot delete photos');
select is((select count(*)::int from storage.objects), 1, 'members and other organizations cannot delete photo files');
select results_eq(
  $$select public, file_size_limit, allowed_mime_types from storage.buckets where id = 'asset-photos'$$,
  $$values (false, 5242880::bigint, array['image/jpeg', 'image/png', 'image/webp'])$$,
  'asset-photos bucket is private, 5 MB, images only');
select is_empty(
  $$select 1 from pg_policies where schemaname = 'storage' and tablename = 'objects' and policyname like 'asset_photos%' and cmd = 'UPDATE'$$,
  'photo files are immutable (no update policy)');
select is(
  (select count(*)::int from public.audit_logs where entity_type = 'assets' and action = 'insert'
     and organization_id = 'a2000000-0000-0000-0000-000000000000'),
  6, 'asset inserts are audited');

select * from finish();
rollback;
