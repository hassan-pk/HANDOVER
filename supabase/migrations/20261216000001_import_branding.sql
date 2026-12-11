-- Handover — Phase 3: bulk asset import/export (the first integration) and custom branding.
--
--   import_assets(p_organization_id, p_rows, p_dry_run, p_import_id) → jsonb report
--       Validates up to 1000 rows; dry run by default; all-or-nothing; idempotent per import_id.
--   export_assets(p_organization_id, p_include_archived) → table (CSV-ready, never includes qr_token)
--   organization_branding(p_organization_id) → {enabled, tier, logo_path, brand_color}
--   organizations.brand_color, org-branding storage bucket, Pro-plan gating of branding.
--
-- Error codes: NOT_AUTHORIZED, VALIDATION_FAILED, PLAN_LIMIT_REACHED, PLAN_FEATURE_UNAVAILABLE.
-- Per-row import error codes (returned in the report, never raised): see docs/api/import-export.md.

-- ══ Shared helpers ════════════════════════════════════════════════════════════

-- The plan tier an organization currently gets. Consistent with private.plan_limit: an active or
-- grace-period subscription counts; a lapsed or missing subscription means 'free'.
create function private.effective_tier(org_id uuid)
returns public.plan_tier
language sql
stable
security definer
set search_path = ''
as $$
  select coalesce(
    (select s.tier
     from public.subscriptions s
     where s.organization_id = org_id
       and s.status in ('active', 'grace_period')),
    'free'::public.plan_tier
  );
$$;

-- ══ (A) Import / export ═══════════════════════════════════════════════════════

-- Deterministic client_id for row `idx` of import `import_id` in organization `org_id`: an MD5-based
-- UUID with the version nibble set to 5 and the RFC 4122 variant. Re-running the same import yields
-- the same client_ids, which makes the import idempotent. The organization is part of the input, so
-- two organizations that happen to reuse an import id never collide.
create function private.import_client_id(org_id uuid, import_id uuid, idx int)
returns uuid
language sql
immutable
set search_path = ''
as $$
  select (substr(h, 1, 8) || '-' || substr(h, 9, 4) || '-5' || substr(h, 14, 3) || '-'
          || to_hex((get_byte(decode(substr(h, 17, 2), 'hex'), 0) & 63) | 128) || substr(h, 19, 2) || '-'
          || substr(h, 21, 12))::uuid
  from (select md5('handover-import:' || org_id::text || ':' || import_id::text || ':' || idx::text) as h) x;
$$;

create function public.import_assets(
  p_organization_id uuid,
  p_rows jsonb,
  p_dry_run boolean default true,
  p_import_id uuid default null
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  allowed_keys constant text[] := array['asset_tag', 'name', 'category', 'brand', 'model', 'serial_number',
                                        'description', 'condition', 'location', 'department'];
  dry_run      boolean := coalesce(p_dry_run, true);
  import_id    uuid := coalesce(p_import_id, gen_random_uuid());
  me           public.organization_members;
  row_count    int;
  r            record;
  rec          jsonb;
  errs         jsonb;
  bad_key      text;
  v_tag        text;
  v_name       text;
  v_category   text;
  v_brand      text;
  v_model      text;
  v_serial     text;
  v_desc       text;
  v_cond_text  text;
  v_cond       public.asset_condition;
  v_location   text;
  v_location_id uuid;
  v_department text;
  v_department_id uuid;
  v_client     uuid;
  existing_id  uuid;
  first_index  int;
  seen_tags    jsonb := '{}'::jsonb;
  -- One entry per row: {index, status, errors, asset_id?} plus the resolved values for creation.
  results      jsonb := '[]'::jsonb;
  n_valid      int := 0;
  n_invalid    int := 0;
  n_created    int := 0;
  n_duplicate  int := 0;
  asset_limit  int;
  used         int;
  slots        int;
  exceeded     boolean := false;
  created_id   uuid;
  report_rows  jsonb;
  summary      jsonb;
begin
  if auth.uid() is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to import assets.';
  end if;

  me := private.current_member(p_organization_id);
  if me.id is null or me.role not in ('owner', 'admin', 'manager') then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners, admins and managers can import assets.';
  end if;

  if p_rows is null or jsonb_typeof(p_rows) <> 'array' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'p_rows must be a JSON array of row objects.';
  end if;
  row_count := jsonb_array_length(p_rows);
  if row_count = 0 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'The import has no rows.';
  end if;
  if row_count > 1000 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = format('An import can have at most 1000 rows; this one has %s.', row_count);
  end if;
  if not dry_run and p_import_id is null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'p_import_id is required when p_dry_run is false.';
  end if;

  -- A real import serializes with every other asset creation in the organization (same lock as the
  -- asset insert trigger), so the duplicate, tag and plan checks below stay true until the inserts.
  if not dry_run then
    perform 1 from public.organizations o where o.id = p_organization_id for update;
  end if;

  -- ── Validate every row ──
  for r in select e.value as v, (e.ord - 1)::int as idx from jsonb_array_elements(p_rows) with ordinality as e(value, ord)
  loop
    errs := '[]';
    rec := r.v;

    -- Already created by an earlier run of this import?
    v_client := private.import_client_id(p_organization_id, import_id, r.idx);
    select a.id into existing_id from public.assets a
    where a.client_id = v_client and a.organization_id = p_organization_id;
    if existing_id is not null then
      n_duplicate := n_duplicate + 1;
      results := results || jsonb_build_array(jsonb_build_object(
        'index', r.idx, 'status', 'duplicate', 'errors', '[]'::jsonb, 'asset_id', existing_id));
      continue;
    end if;

    if jsonb_typeof(rec) is distinct from 'object' then
      n_invalid := n_invalid + 1;
      results := results || jsonb_build_array(jsonb_build_object('index', r.idx, 'status', 'invalid',
        'errors', jsonb_build_array(jsonb_build_object('field', null, 'code', 'INVALID_ROW',
          'message', 'Each row must be a JSON object.'))));
      continue;
    end if;

    for bad_key in select k from jsonb_object_keys(rec) k where k <> all (allowed_keys) order by k
    loop
      errs := errs || jsonb_build_array(jsonb_build_object('field', bad_key, 'code', 'UNKNOWN_FIELD',
        'message', format('Unknown column "%s".', bad_key)));
    end loop;
    for bad_key in select k from jsonb_each(rec) j(k, val)
                   where k = any (allowed_keys) and jsonb_typeof(val) not in ('string', 'number', 'null') order by k
    loop
      errs := errs || jsonb_build_array(jsonb_build_object('field', bad_key, 'code', 'INVALID_TYPE',
        'message', format('"%s" must be text.', bad_key)));
    end loop;

    -- Trimmed text; blank means absent. (Non-scalar values were reported above and read as null.)
    v_tag        := nullif(trim(case when jsonb_typeof(rec -> 'asset_tag') in ('string', 'number') then rec ->> 'asset_tag' end), '');
    v_name       := nullif(trim(case when jsonb_typeof(rec -> 'name') in ('string', 'number') then rec ->> 'name' end), '');
    v_category   := nullif(trim(case when jsonb_typeof(rec -> 'category') in ('string', 'number') then rec ->> 'category' end), '');
    v_brand      := nullif(trim(case when jsonb_typeof(rec -> 'brand') in ('string', 'number') then rec ->> 'brand' end), '');
    v_model      := nullif(trim(case when jsonb_typeof(rec -> 'model') in ('string', 'number') then rec ->> 'model' end), '');
    v_serial     := nullif(trim(case when jsonb_typeof(rec -> 'serial_number') in ('string', 'number') then rec ->> 'serial_number' end), '');
    v_desc       := nullif(trim(case when jsonb_typeof(rec -> 'description') in ('string', 'number') then rec ->> 'description' end), '');
    v_cond_text  := nullif(lower(trim(case when jsonb_typeof(rec -> 'condition') in ('string', 'number') then rec ->> 'condition' end)), '');
    v_location   := nullif(trim(case when jsonb_typeof(rec -> 'location') in ('string', 'number') then rec ->> 'location' end), '');
    v_department := nullif(trim(case when jsonb_typeof(rec -> 'department') in ('string', 'number') then rec ->> 'department' end), '');
    v_cond := null;
    v_location_id := null;
    v_department_id := null;

    if v_name is null then
      errs := errs || jsonb_build_array(jsonb_build_object('field', 'name', 'code', 'REQUIRED', 'message', 'Name is required.'));
    elsif length(v_name) > 120 then
      errs := errs || jsonb_build_array(jsonb_build_object('field', 'name', 'code', 'TOO_LONG',
        'message', 'Name must be at most 120 characters.'));
    end if;
    if v_category is null then
      errs := errs || jsonb_build_array(jsonb_build_object('field', 'category', 'code', 'REQUIRED', 'message', 'Category is required.'));
    elsif length(v_category) > 60 then
      errs := errs || jsonb_build_array(jsonb_build_object('field', 'category', 'code', 'TOO_LONG',
        'message', 'Category must be at most 60 characters.'));
    end if;
    if length(v_brand) > 120 then
      errs := errs || jsonb_build_array(jsonb_build_object('field', 'brand', 'code', 'TOO_LONG',
        'message', 'Brand must be at most 120 characters.'));
    end if;
    if length(v_model) > 120 then
      errs := errs || jsonb_build_array(jsonb_build_object('field', 'model', 'code', 'TOO_LONG',
        'message', 'Model must be at most 120 characters.'));
    end if;
    if length(v_serial) > 120 then
      errs := errs || jsonb_build_array(jsonb_build_object('field', 'serial_number', 'code', 'TOO_LONG',
        'message', 'Serial number must be at most 120 characters.'));
    end if;
    if length(v_desc) > 2000 then
      errs := errs || jsonb_build_array(jsonb_build_object('field', 'description', 'code', 'TOO_LONG',
        'message', 'Description must be at most 2000 characters.'));
    end if;

    if v_cond_text is not null then
      if v_cond_text = any (enum_range(null::public.asset_condition)::text[]) then
        v_cond := v_cond_text::public.asset_condition;
      else
        errs := errs || jsonb_build_array(jsonb_build_object('field', 'condition', 'code', 'INVALID_CONDITION',
          'message', 'Condition must be one of: new, good, fair, poor, damaged, unusable.'));
      end if;
    end if;

    if v_tag is not null then
      if length(v_tag) > 32 then
        errs := errs || jsonb_build_array(jsonb_build_object('field', 'asset_tag', 'code', 'TOO_LONG',
          'message', 'Asset tag must be at most 32 characters.'));
      elsif seen_tags ? lower(v_tag) then
        first_index := (seen_tags ->> lower(v_tag))::int;
        errs := errs || jsonb_build_array(jsonb_build_object('field', 'asset_tag', 'code', 'DUPLICATE_IN_FILE',
          'message', format('Asset tag %s is also used by row %s of this file.', v_tag, first_index)));
      else
        seen_tags := seen_tags || jsonb_build_object(lower(v_tag), r.idx);
        if exists (select 1 from public.assets a
                   where a.organization_id = p_organization_id and lower(a.asset_tag) = lower(v_tag)) then
          errs := errs || jsonb_build_array(jsonb_build_object('field', 'asset_tag', 'code', 'ASSET_TAG_TAKEN',
            'message', format('Asset tag %s is already used in this organization.', v_tag)));
        end if;
      end if;
    end if;

    if v_location is not null then
      select l.id into v_location_id from public.locations l
      where l.organization_id = p_organization_id and l.archived_at is null and lower(l.name) = lower(v_location);
      if v_location_id is null then
        errs := errs || jsonb_build_array(jsonb_build_object('field', 'location', 'code', 'UNKNOWN_LOCATION',
          'message', format('No location named "%s".', v_location)));
      end if;
    end if;
    if v_department is not null then
      select d.id into v_department_id from public.departments d
      where d.organization_id = p_organization_id and d.archived_at is null and lower(d.name) = lower(v_department);
      if v_department_id is null then
        errs := errs || jsonb_build_array(jsonb_build_object('field', 'department', 'code', 'UNKNOWN_DEPARTMENT',
          'message', format('No department named "%s".', v_department)));
      end if;
    end if;

    if jsonb_array_length(errs) > 0 then
      n_invalid := n_invalid + 1;
      results := results || jsonb_build_array(jsonb_build_object('index', r.idx, 'status', 'invalid', 'errors', errs));
    else
      n_valid := n_valid + 1;
      results := results || jsonb_build_array(jsonb_build_object('index', r.idx, 'status', 'valid', 'errors', '[]'::jsonb,
        '_new', jsonb_build_object('client_id', v_client, 'asset_tag', v_tag, 'name', v_name, 'category', v_category,
          'brand', v_brand, 'model', v_model, 'serial_number', v_serial, 'description', v_desc,
          'condition', coalesce(v_cond, 'good'), 'location_id', v_location_id, 'department_id', v_department_id)));
    end if;
  end loop;

  -- ── Plan limit: would creating every valid row exceed the active-asset limit? ──
  asset_limit := private.plan_limit(p_organization_id, 'assets');
  if asset_limit is not null then
    select count(*) into used from public.assets a where a.organization_id = p_organization_id and a.archived_at is null;
    slots := greatest(asset_limit - used, 0);
    exceeded := n_valid > slots;
  end if;

  if not dry_run and n_invalid = 0 and exceeded then
    raise exception 'PLAN_LIMIT_REACHED' using errcode = 'P0001',
      detail = format('Your plan allows %s active assets. %s slots are available; this import needs %s.',
                      asset_limit, slots, n_valid);
  end if;

  -- ── Create (all-or-nothing): only when nothing is invalid ──
  if not dry_run and n_invalid = 0 then
    for r in select e.value as v, (e.ord - 1)::int as pos from jsonb_array_elements(results) with ordinality as e(value, ord)
    loop
      continue when r.v ->> 'status' <> 'valid';
      rec := r.v -> '_new';
      -- Same insert path as create_asset: the M2 triggers set created_by, generate tags, re-check
      -- references and the plan limit, and write history and the row audit entry.
      insert into public.assets (client_id, organization_id, asset_tag, name, category, brand, model, serial_number,
        description, condition, location_id, department_id)
      values ((rec ->> 'client_id')::uuid, p_organization_id, rec ->> 'asset_tag', rec ->> 'name', rec ->> 'category',
        rec ->> 'brand', rec ->> 'model', rec ->> 'serial_number', rec ->> 'description',
        (rec ->> 'condition')::public.asset_condition, (rec ->> 'location_id')::uuid, (rec ->> 'department_id')::uuid)
      returning id into created_id;

      results := jsonb_set(results, array[r.pos::text],
        (r.v - '_new') || jsonb_build_object('status', 'created', 'asset_id', created_id));
      n_created := n_created + 1;
    end loop;
  end if;

  select coalesce(jsonb_agg(e.value - '_new' order by e.ord), '[]') into report_rows
  from jsonb_array_elements(results) with ordinality as e(value, ord);

  summary := jsonb_build_object(
    'total', row_count,
    'valid', n_valid,
    'invalid', n_invalid,
    'created', n_created,
    'skipped_duplicates', n_duplicate,
    'plan_limit_exceeded', exceeded,
    'slots_available', slots);

  if not dry_run then
    perform private.audit_action(p_organization_id, 'rpc:import_assets', 'asset_import', import_id,
      jsonb_build_object('import_id', import_id) || summary);
  end if;

  return jsonb_build_object('dry_run', dry_run, 'import_id', import_id, 'summary', summary, 'rows', report_rows);
end;
$$;

-- Export for spreadsheets. SECURITY INVOKER: it reads through the caller's RLS. Column names match
-- the import columns where they overlap, so an export can be edited and re-imported elsewhere.
-- qr_token is deliberately NOT exported: a token in a spreadsheet is a bearer secret that outlives
-- the file's audience. Labels are printed from the app or web dashboard.
create function public.export_assets(p_organization_id uuid, p_include_archived boolean default false)
returns table (
  id             uuid,
  asset_tag      text,
  name           text,
  category       text,
  brand          text,
  model          text,
  serial_number  text,
  description    text,
  condition      public.asset_condition,
  status         public.asset_status,
  location       text,
  department     text,
  created_at     timestamptz,
  updated_at     timestamptz,
  archived_at    timestamptz
)
language plpgsql
stable
set search_path = ''
as $$
begin
  if auth.uid() is null or p_organization_id is null
     or p_organization_id not in (select private.member_org_ids()) then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'You are not a member of this organization.';
  end if;

  return query
    select a.id, a.asset_tag, a.name, a.category, a.brand, a.model, a.serial_number, a.description,
           a.condition, a.status, l.name, d.name, a.created_at, a.updated_at, a.archived_at
    from public.assets a
    left join public.locations l on l.id = a.location_id
    left join public.departments d on d.id = a.department_id
    where a.organization_id = p_organization_id
      and (coalesce(p_include_archived, false) or a.archived_at is null)
    order by lower(a.asset_tag);
end;
$$;

-- ══ (B) Branding ══════════════════════════════════════════════════════════════

alter table public.organizations
  add column brand_color text check (brand_color is null or brand_color ~ '^#[0-9A-Fa-f]{6}$');

-- organizations_update (owners and admins) already governs every client-writable column.
grant update (brand_color) on public.organizations to authenticated;

-- Custom branding is a Pro (and above) feature. Setting a logo or colour needs a paid effective tier;
-- clearing them is always allowed, and existing values survive a downgrade (renderers check the tier,
-- see public.organization_branding). Applies to every role, the service role included.
create function private.organizations_branding_guard()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  new.logo_path   := nullif(trim(new.logo_path), '');
  new.brand_color := upper(nullif(trim(new.brand_color), ''));

  if (new.logo_path is not null and (tg_op = 'INSERT' or new.logo_path is distinct from old.logo_path))
     or (new.brand_color is not null and (tg_op = 'INSERT' or new.brand_color is distinct from old.brand_color)) then
    if private.effective_tier(new.id) = 'free' then
      raise exception 'PLAN_FEATURE_UNAVAILABLE' using errcode = 'P0001',
        detail = 'Custom branding requires the Pro plan.';
    end if;
  end if;

  if new.brand_color is not null and new.brand_color !~ '^#[0-9A-F]{6}$' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'Brand colour must be a hex colour like #1A73E8.';
  end if;
  if new.logo_path is not null
     and (tg_op = 'INSERT' or new.logo_path is distinct from old.logo_path)
     and new.logo_path !~ ('^' || new.id::text || '/logo\.(png|jpg|jpeg|webp)$') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'Logo path must be {organization_id}/logo.png|.jpg|.jpeg|.webp';
  end if;
  return new;
end;
$$;

create trigger organizations_branding_guard before insert or update of logo_path, brand_color on public.organizations
  for each row execute function private.organizations_branding_guard();

-- What receipts and the web dashboard should render. Branding is "enabled" only while the effective
-- tier is paid; values kept from an earlier paid period are returned but must not be shown.
create function public.organization_branding(p_organization_id uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  org  public.organizations;
  tier public.plan_tier;
begin
  if auth.uid() is null or p_organization_id is null
     or p_organization_id not in (select private.member_org_ids()) then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'You are not a member of this organization.';
  end if;

  select o.* into org from public.organizations o where o.id = p_organization_id;
  tier := private.effective_tier(p_organization_id);
  return jsonb_build_object(
    'organization_id', org.id,
    'tier', tier,
    'enabled', tier <> 'free',
    'logo_path', org.logo_path,
    'brand_color', org.brand_color);
end;
$$;

-- ── Storage: org-branding bucket ──────────────────────────────────────────────
-- Object name: {organization_id}/logo.{png|jpg|jpeg|webp}. 1 MB. SVG is not allowed: an SVG can carry
-- script, and logos are shown in the web dashboard. A logo is replaced in place (upsert), so UPDATE is
-- allowed; uploading or replacing needs a paid plan, deleting does not.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('org-branding', 'org-branding', false, 1048576, array['image/png', 'image/jpeg', 'image/webp'])
on conflict (id) do nothing;

create policy org_branding_objects_select on storage.objects for select to authenticated
  using (bucket_id = 'org-branding'
         and private.try_uuid((storage.foldername(name))[1]) in (select private.member_org_ids()));
create policy org_branding_objects_insert on storage.objects for insert to authenticated
  with check (bucket_id = 'org-branding'
              and name ~ '^[0-9a-f-]{36}/logo\.(png|jpg|jpeg|webp)$'
              and private.try_uuid((storage.foldername(name))[1]) in (select private.org_ids_with_role('{owner,admin}'))
              and private.effective_tier(private.try_uuid((storage.foldername(name))[1])) <> 'free');
create policy org_branding_objects_update on storage.objects for update to authenticated
  using (bucket_id = 'org-branding'
         and private.try_uuid((storage.foldername(name))[1]) in (select private.org_ids_with_role('{owner,admin}')))
  with check (bucket_id = 'org-branding'
              and name ~ '^[0-9a-f-]{36}/logo\.(png|jpg|jpeg|webp)$'
              and private.try_uuid((storage.foldername(name))[1]) in (select private.org_ids_with_role('{owner,admin}'))
              and private.effective_tier(private.try_uuid((storage.foldername(name))[1])) <> 'free');
create policy org_branding_objects_delete on storage.objects for delete to authenticated
  using (bucket_id = 'org-branding'
         and private.try_uuid((storage.foldername(name))[1]) in (select private.org_ids_with_role('{owner,admin}')));

-- ══ Privileges ════════════════════════════════════════════════════════════════
revoke all on function private.effective_tier(uuid), private.import_client_id(uuid, uuid, int),
  private.organizations_branding_guard() from public;
-- effective_tier is evaluated by the storage policies as the requesting user.
grant execute on function private.effective_tier(uuid) to authenticated, service_role;

revoke all on function public.import_assets(uuid, jsonb, boolean, uuid) from public, anon;
revoke all on function public.export_assets(uuid, boolean) from public, anon;
revoke all on function public.organization_branding(uuid) from public, anon;

grant execute on function public.import_assets(uuid, jsonb, boolean, uuid) to authenticated;
grant execute on function public.export_assets(uuid, boolean) to authenticated;
grant execute on function public.organization_branding(uuid) to authenticated;
