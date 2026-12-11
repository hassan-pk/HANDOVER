-- Handover — M2: assets, asset photos, asset history, the asset-photos storage bucket and QR codes.
--
--   Tables (PostgREST, under RLS): assets, asset_photos, asset_history (read-only)
--   create_asset(p jsonb) → asset row (idempotent on client_id)
--   resolve_qr(p_token) → {asset_id, organization_id}
--   rotate_qr_token(p_asset_id) → {qr_token}
--   asset_categories(p_organization_id) → setof text
--
-- Error codes: NOT_AUTHORIZED, VALIDATION_FAILED, PLAN_LIMIT_REACHED, ASSET_NOT_FOUND, ASSET_TAG_TAKEN,
-- ASSET_STATUS_MANAGED, ASSET_ASSIGNED.
--
-- Transaction-local settings honoured by the asset triggers (never settable by app clients, which
-- cannot call set_config through PostgREST):
--   handover.internal = 'on'      lets the handover RPCs (M3) move an asset to or from 'assigned'.
--   handover.handover_id = <uuid> recorded as asset_history.handover_id for events in that transaction.
--   handover.qr_rotation = 'on'   lets rotate_qr_token replace qr_token.

-- ── Organizations: per-organization asset tag counter (not client-writable) ───
alter table public.organizations
  add column next_asset_seq bigint not null default 1 check (next_asset_seq > 0);

-- ── Helpers ───────────────────────────────────────────────────────────────────
-- Text → uuid without raising; null when the text is not a UUID.
create function private.try_uuid(value text)
returns uuid
language sql
immutable
set search_path = ''
as $$
  select case
    when value ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' then value::uuid
  end;
$$;

-- ── Assets ────────────────────────────────────────────────────────────────────
create table public.assets (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references public.organizations (id) on delete cascade,
  client_id        uuid not null unique,   -- idempotency key generated on the device
  asset_tag        text not null check (length(asset_tag) between 1 and 32),
  name             text not null check (length(trim(name)) between 1 and 120),
  category         text not null check (length(trim(category)) between 1 and 60),
  brand            text check (brand is null or length(brand) <= 120),
  model            text check (model is null or length(model) <= 120),
  serial_number    text check (serial_number is null or length(serial_number) <= 120),
  description      text check (description is null or length(description) <= 2000),
  condition        public.asset_condition not null default 'good',
  status           public.asset_status not null default 'available',
  location_id      uuid references public.locations (id) on delete set null,
  department_id    uuid references public.departments (id) on delete set null,
  qr_token         text not null unique default private.random_token(16),
  created_by       uuid not null references public.organization_members (id),
  created_at       timestamptz not null default now(),
  updated_at       timestamptz not null default now(),
  archived_at      timestamptz
);
create unique index assets_org_tag_uq on public.assets (organization_id, lower(asset_tag));
create index assets_org_updated_idx on public.assets (organization_id, updated_at);
create index assets_org_status_idx on public.assets (organization_id, status) where archived_at is null;
create index assets_org_serial_idx on public.assets (organization_id, serial_number) where serial_number is not null;
create index assets_search_idx on public.assets using gin (to_tsvector('simple'::regconfig,
  coalesce(name, '') || ' ' || coalesce(asset_tag, '') || ' ' || coalesce(brand, '') || ' ' ||
  coalesce(model, '') || ' ' || coalesce(serial_number, '')));

-- Shared validation of the free-text fields and references. Trims text, turns blank optional
-- fields into null and raises VALIDATION_FAILED with a readable detail.
create function private.assets_normalize(a public.assets)
returns public.assets
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
  a.asset_tag     := nullif(trim(a.asset_tag), '');
  a.name          := trim(a.name);
  a.category      := trim(a.category);
  a.brand         := nullif(trim(a.brand), '');
  a.model         := nullif(trim(a.model), '');
  a.serial_number := nullif(trim(a.serial_number), '');
  a.description   := nullif(trim(a.description), '');

  if a.name is null or length(a.name) not between 1 and 120 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Name must be between 1 and 120 characters.';
  end if;
  if a.category is null or length(a.category) not between 1 and 60 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Category must be between 1 and 60 characters.';
  end if;
  if a.asset_tag is not null and length(a.asset_tag) > 32 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Asset tag must be at most 32 characters.';
  end if;
  if length(a.brand) > 120 or length(a.model) > 120 or length(a.serial_number) > 120 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'Brand, model and serial number must be at most 120 characters.';
  end if;
  if length(a.description) > 2000 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Description must be at most 2000 characters.';
  end if;
  return a;
end;
$$;

-- Location and department must belong to the asset's organization and not be archived.
create function private.assets_check_refs(a public.assets, old_location uuid, old_department uuid)
returns void
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
  if a.location_id is not null and a.location_id is distinct from old_location and not exists (
    select 1 from public.locations l
    where l.id = a.location_id and l.organization_id = a.organization_id and l.archived_at is null
  ) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown location.';
  end if;
  if a.department_id is not null and a.department_id is distinct from old_department and not exists (
    select 1 from public.departments d
    where d.id = a.department_id and d.organization_id = a.organization_id and d.archived_at is null
  ) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown department.';
  end if;
end;
$$;

-- Raises PLAN_LIMIT_REACHED if one more non-archived asset would exceed the plan.
-- The caller must hold the organization row lock.
create function private.assets_check_plan_limit(org_id uuid)
returns void
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  asset_limit int := private.plan_limit(org_id, 'assets');
  used        int;
begin
  if asset_limit is null then
    return;
  end if;
  select count(*) into used from public.assets a where a.organization_id = org_id and a.archived_at is null;
  if used >= asset_limit then
    raise exception 'PLAN_LIMIT_REACHED' using errcode = 'P0001',
      detail = format('Your plan allows %s active assets.', asset_limit);
  end if;
end;
$$;

create function private.assets_before_insert()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  me       public.organization_members := private.current_member(new.organization_id);
  existing public.assets;
  seq      bigint;
begin
  if me.id is null or me.role not in ('owner', 'admin', 'manager') then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners, admins and managers can add assets.';
  end if;

  new.created_by := me.id;   -- never trust the client's value
  new.status := 'available';

  -- Replay of an already-synced asset (POST with Prefer: resolution=ignore-duplicates, on_conflict=client_id):
  -- skip the checks so that ON CONFLICT DO NOTHING can discard the row without side effects.
  select a.* into existing from public.assets a where a.client_id = new.client_id;
  if existing.id is not null then
    new.asset_tag := coalesce(nullif(trim(new.asset_tag), ''), existing.asset_tag);
    return new;
  end if;

  new := private.assets_normalize(new);
  new.archived_at := null;
  perform private.assets_check_refs(new, null, null);

  -- Serialize asset creation per organization: plan limit and tag sequence.
  select o.next_asset_seq into seq from public.organizations o where o.id = new.organization_id for update;

  perform private.assets_check_plan_limit(new.organization_id);

  if new.asset_tag is null then
    loop
      new.asset_tag := 'AST-' || lpad(seq::text, 4, '0');
      seq := seq + 1;
      exit when not exists (
        select 1 from public.assets a
        where a.organization_id = new.organization_id and lower(a.asset_tag) = lower(new.asset_tag)
      );
    end loop;
    update public.organizations set next_asset_seq = seq where id = new.organization_id;
  elsif exists (
    select 1 from public.assets a
    where a.organization_id = new.organization_id and lower(a.asset_tag) = lower(new.asset_tag)
  ) then
    raise exception 'ASSET_TAG_TAKEN' using errcode = 'P0001',
      detail = format('Asset tag %s is already used in this organization.', new.asset_tag);
  end if;

  return new;
end;
$$;

create function private.assets_before_update()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  internal boolean := coalesce(current_setting('handover.internal', true), '') = 'on';
begin
  if new.organization_id is distinct from old.organization_id
     or new.client_id is distinct from old.client_id
     or new.created_by is distinct from old.created_by
     or new.created_at is distinct from old.created_at
     or (new.qr_token is distinct from old.qr_token
         and coalesce(current_setting('handover.qr_rotation', true), '') <> 'on') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'organization_id, client_id, qr_token, created_by and created_at cannot be changed.';
  end if;

  if new.status is distinct from old.status and 'assigned' in (old.status, new.status) and not internal then
    raise exception 'ASSET_STATUS_MANAGED' using errcode = 'P0001',
      detail = 'The assigned status is set only by completing a handover.';
  end if;

  if new.archived_at is not null and old.archived_at is null then
    if new.status = 'assigned' then
      raise exception 'ASSET_ASSIGNED' using errcode = 'P0001',
        detail = 'Return this asset before archiving it.';
    end if;
    new.archived_at := now();   -- server clock
  elsif new.archived_at is not null then
    new.archived_at := old.archived_at;
  elsif old.archived_at is not null then
    -- Restoring counts against the plan again.
    perform 1 from public.organizations o where o.id = new.organization_id for update;
    perform private.assets_check_plan_limit(new.organization_id);
  end if;

  new := private.assets_normalize(new);
  if new.asset_tag is null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Asset tag cannot be blank.';
  end if;
  if lower(new.asset_tag) <> lower(old.asset_tag) and exists (
    select 1 from public.assets a
    where a.organization_id = new.organization_id and lower(a.asset_tag) = lower(new.asset_tag) and a.id <> new.id
  ) then
    raise exception 'ASSET_TAG_TAKEN' using errcode = 'P0001',
      detail = format('Asset tag %s is already used in this organization.', new.asset_tag);
  end if;

  perform private.assets_check_refs(new, old.location_id, old.department_id);
  return new;
end;
$$;

create trigger assets_before_insert before insert on public.assets
  for each row execute function private.assets_before_insert();
create trigger assets_before_update before update on public.assets
  for each row execute function private.assets_before_update();
create trigger assets_set_updated_at before update on public.assets
  for each row execute function private.set_updated_at();
create trigger assets_audit after insert or update or delete on public.assets
  for each row execute function private.audit_row_change();

-- ── Asset photos ──────────────────────────────────────────────────────────────
create table public.asset_photos (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references public.organizations (id) on delete cascade,
  asset_id         uuid not null references public.assets (id) on delete cascade,
  storage_path     text not null unique,   -- object name in the asset-photos bucket: {org}/{asset}/{file}
  is_primary       boolean not null default false,
  created_by       uuid not null references public.organization_members (id),
  created_at       timestamptz not null default now()
);
create unique index asset_photos_one_primary_uq on public.asset_photos (asset_id) where is_primary;
create index asset_photos_asset_idx on public.asset_photos (asset_id, created_at);
create index asset_photos_org_created_idx on public.asset_photos (organization_id, created_at);

create function private.asset_photos_before_write()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  me     public.organization_members;
  asset  public.assets;
  prefix text;
begin
  if tg_op = 'INSERT' then
    me := private.current_member(new.organization_id);
    if me.id is null or me.role not in ('owner', 'admin', 'manager') then
      raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
        detail = 'Only owners, admins and managers can add asset photos.';
    end if;
    new.created_by := me.id;
    new.created_at := now();

    -- Lock the asset: serializes the photo count and the primary-photo switch.
    select a.* into asset from public.assets a where a.id = new.asset_id for update;
    if asset.id is null or asset.organization_id <> new.organization_id then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown asset.';
    end if;

    prefix := new.organization_id::text || '/' || new.asset_id::text || '/';
    if new.storage_path is null
       or left(new.storage_path, length(prefix)) <> prefix
       or substr(new.storage_path, length(prefix) + 1) !~* '^[A-Za-z0-9_-][A-Za-z0-9._-]{0,99}\.(jpg|jpeg|png|webp)$' then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
        detail = 'Photo path must be {organization_id}/{asset_id}/{file}.jpg|.jpeg|.png|.webp';
    end if;

    if (select count(*) from public.asset_photos p where p.asset_id = new.asset_id) >= 10 then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'An asset can have at most 10 photos.';
    end if;
  else
    if new.organization_id is distinct from old.organization_id
       or new.asset_id is distinct from old.asset_id
       or new.storage_path is distinct from old.storage_path
       or new.created_by is distinct from old.created_by
       or new.created_at is distinct from old.created_at then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Only is_primary can be changed on a photo.';
    end if;
    if not new.is_primary or old.is_primary then
      return new;
    end if;
    perform 1 from public.assets a where a.id = new.asset_id for update;
  end if;

  if new.is_primary then
    update public.asset_photos p set is_primary = false
    where p.asset_id = new.asset_id and p.is_primary and p.id <> new.id;
  end if;
  return new;
end;
$$;

-- Photo changes move the parent asset's updated_at, so incremental sync (assets?updated_at=gt.…)
-- tells the device to refetch that asset's photos. Also records photo_added / photo_removed.
create function private.asset_photos_after_write()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  p public.asset_photos := case when tg_op = 'DELETE' then old else new end;
begin
  if tg_op in ('INSERT', 'DELETE') then
    insert into public.asset_history (organization_id, asset_id, event, actor_member_id, handover_id, details)
    values (p.organization_id, p.asset_id,
            case tg_op when 'INSERT' then 'photo_added' else 'photo_removed' end,
            (private.current_member(p.organization_id)).id,
            private.try_uuid(current_setting('handover.handover_id', true)),
            jsonb_build_object('photo_id', p.id, 'storage_path', p.storage_path));
  end if;
  update public.assets a set updated_at = now() where a.id = p.asset_id;
  return null;
end;
$$;

create trigger asset_photos_before_write before insert or update on public.asset_photos
  for each row execute function private.asset_photos_before_write();
create trigger asset_photos_audit after insert or update or delete on public.asset_photos
  for each row execute function private.audit_row_change();

-- ── Asset history (append-only) ───────────────────────────────────────────────
create table public.asset_history (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references public.organizations (id) on delete restrict,
  asset_id         uuid not null references public.assets (id) on delete restrict,
  -- created | updated | status_changed | archived | restored | qr_rotated | photo_added | photo_removed
  -- (M3 adds handover_* events)
  event            text not null check (length(event) between 1 and 60),
  actor_member_id  uuid references public.organization_members (id),
  handover_id      uuid,
  details          jsonb not null default '{}',
  occurred_at      timestamptz not null default now()
);
comment on column public.asset_history.handover_id is
  'The handover that caused the event. The foreign key to public.handovers is added in M3, with that table.';
create index asset_history_asset_idx on public.asset_history (asset_id, occurred_at desc);
create index asset_history_org_idx on public.asset_history (organization_id, occurred_at desc);

create trigger asset_history_append_only before update or delete on public.asset_history
  for each row execute function private.forbid_mutation();

create trigger asset_photos_after_write after insert or update of is_primary or delete on public.asset_photos
  for each row execute function private.asset_photos_after_write();

create function private.assets_record_history()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  actor    uuid := (private.current_member(new.organization_id)).id;
  ho_id    uuid := private.try_uuid(current_setting('handover.handover_id', true));
  changes  jsonb;
begin
  if tg_op = 'INSERT' then
    insert into public.asset_history (organization_id, asset_id, event, actor_member_id, handover_id, details)
    values (new.organization_id, new.id, 'created', actor, ho_id,
            jsonb_build_object('asset_tag', new.asset_tag, 'name', new.name, 'category', new.category));
    return null;
  end if;

  if new.status is distinct from old.status then
    insert into public.asset_history (organization_id, asset_id, event, actor_member_id, handover_id, details)
    values (new.organization_id, new.id, 'status_changed', actor, ho_id,
            jsonb_build_object('from', old.status, 'to', new.status));
  end if;

  if new.archived_at is not null and old.archived_at is null then
    insert into public.asset_history (organization_id, asset_id, event, actor_member_id, handover_id)
    values (new.organization_id, new.id, 'archived', actor, ho_id);
  elsif new.archived_at is null and old.archived_at is not null then
    insert into public.asset_history (organization_id, asset_id, event, actor_member_id, handover_id)
    values (new.organization_id, new.id, 'restored', actor, ho_id);
  end if;

  if new.qr_token is distinct from old.qr_token then
    insert into public.asset_history (organization_id, asset_id, event, actor_member_id, handover_id)
    values (new.organization_id, new.id, 'qr_rotated', actor, ho_id);
  end if;

  select jsonb_object_agg(n.key, jsonb_build_object('old', o.value, 'new', n.value))
  into changes
  from jsonb_each(to_jsonb(new) - array['updated_at', 'status', 'archived_at', 'qr_token']) n
  join jsonb_each(to_jsonb(old)) o on o.key = n.key
  where n.value is distinct from o.value;

  if changes is not null then
    insert into public.asset_history (organization_id, asset_id, event, actor_member_id, handover_id, details)
    values (new.organization_id, new.id, 'updated', actor, ho_id, jsonb_build_object('changes', changes));
  end if;
  return null;
end;
$$;

create trigger assets_record_history after insert or update on public.assets
  for each row execute function private.assets_record_history();

revoke all on function private.try_uuid(text), private.assets_normalize(public.assets),
  private.assets_check_refs(public.assets, uuid, uuid), private.assets_check_plan_limit(uuid),
  private.assets_before_insert(), private.assets_before_update(), private.asset_photos_before_write(),
  private.asset_photos_after_write(), private.assets_record_history() from public;
-- try_uuid is used by the storage policies and random_token by the qr_token column default; both are
-- evaluated as the requesting user.
grant execute on function private.try_uuid(text), private.random_token(int) to authenticated, service_role;

-- ── Row-level security ────────────────────────────────────────────────────────
alter table public.assets        enable row level security;
alter table public.asset_photos  enable row level security;
alter table public.asset_history enable row level security;

revoke all on public.assets, public.asset_photos, public.asset_history from anon, authenticated;

-- assets: members read (scanning any QR in the org works); managers and above create and edit.
-- No delete: archive with archived_at. status 'assigned' is managed by handovers only (trigger).
grant select on public.assets to authenticated;
grant insert (client_id, organization_id, asset_tag, name, category, brand, model, serial_number, description,
  condition, location_id, department_id) on public.assets to authenticated;
grant update (asset_tag, name, category, brand, model, serial_number, description, condition, location_id,
  department_id, status, archived_at) on public.assets to authenticated;

create policy assets_select on public.assets for select to authenticated
  using (organization_id in (select private.member_org_ids()));
create policy assets_insert on public.assets for insert to authenticated
  with check (organization_id in (select private.org_ids_with_role('{owner,admin,manager}')));
create policy assets_update on public.assets for update to authenticated
  using (organization_id in (select private.org_ids_with_role('{owner,admin,manager}')))
  with check (organization_id in (select private.org_ids_with_role('{owner,admin,manager}')));

-- asset_photos: members read; managers and above add, choose the primary photo and remove.
grant select on public.asset_photos to authenticated;
grant insert (organization_id, asset_id, storage_path, is_primary) on public.asset_photos to authenticated;
grant update (is_primary) on public.asset_photos to authenticated;
grant delete on public.asset_photos to authenticated;

create policy asset_photos_select on public.asset_photos for select to authenticated
  using (organization_id in (select private.member_org_ids()));
create policy asset_photos_insert on public.asset_photos for insert to authenticated
  with check (organization_id in (select private.org_ids_with_role('{owner,admin,manager}')));
create policy asset_photos_update on public.asset_photos for update to authenticated
  using (organization_id in (select private.org_ids_with_role('{owner,admin,manager}')))
  with check (organization_id in (select private.org_ids_with_role('{owner,admin,manager}')));
create policy asset_photos_delete on public.asset_photos for delete to authenticated
  using (organization_id in (select private.org_ids_with_role('{owner,admin,manager}')));

-- asset_history: members read; written only by triggers and RPCs.
grant select on public.asset_history to authenticated;

create policy asset_history_select on public.asset_history for select to authenticated
  using (organization_id in (select private.member_org_ids()));

grant all on public.assets, public.asset_photos to service_role;
grant select, insert on public.asset_history to service_role;

-- ── Storage: asset-photos bucket ──────────────────────────────────────────────
-- Object names: {organization_id}/{asset_id}/{file}.jpg. Files are immutable (no update policy):
-- a new photo gets a new name.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('asset-photos', 'asset-photos', false, 5242880, array['image/jpeg', 'image/png', 'image/webp'])
on conflict (id) do nothing;

create policy asset_photos_objects_select on storage.objects for select to authenticated
  using (bucket_id = 'asset-photos'
         and private.try_uuid((storage.foldername(name))[1]) in (select private.member_org_ids()));
create policy asset_photos_objects_insert on storage.objects for insert to authenticated
  with check (bucket_id = 'asset-photos'
              and private.try_uuid((storage.foldername(name))[1])
                  in (select private.org_ids_with_role('{owner,admin,manager}')));
create policy asset_photos_objects_delete on storage.objects for delete to authenticated
  using (bucket_id = 'asset-photos'
         and private.try_uuid((storage.foldername(name))[1])
             in (select private.org_ids_with_role('{owner,admin,manager}')));

-- ══ RPCs ══════════════════════════════════════════════════════════════════════

-- ── create_asset ──────────────────────────────────────────────────────────────
create function public.create_asset(p jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller     uuid := auth.uid();
  v_client   uuid := private.try_uuid(p ->> 'client_id');
  v_org      uuid := private.try_uuid(p ->> 'organization_id');
  v_location uuid := private.try_uuid(nullif(p ->> 'location_id', ''));
  v_dept     uuid := private.try_uuid(nullif(p ->> 'department_id', ''));
  v_cond     public.asset_condition;
  existing   public.assets;
  created    public.assets;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to add assets.';
  end if;

  if p is null or jsonb_typeof(p) <> 'object' or v_client is null or v_org is null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'client_id and organization_id must be UUIDs.';
  end if;

  -- Replay: return the asset created by an earlier call with this client_id.
  select a.* into existing from public.assets a where a.client_id = v_client;
  if existing.id is not null then
    if existing.organization_id in (select private.member_org_ids()) then
      return to_jsonb(existing);
    end if;
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'client_id is already in use.';
  end if;

  if (nullif(p ->> 'location_id', '') is not null and v_location is null)
     or (nullif(p ->> 'department_id', '') is not null and v_dept is null) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'location_id and department_id must be UUIDs.';
  end if;

  if nullif(trim(p ->> 'name'), '') is null or nullif(trim(p ->> 'category'), '') is null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'name and category are required.';
  end if;

  if nullif(p ->> 'condition', '') is not null then
    if not (p ->> 'condition') = any (enum_range(null::public.asset_condition)::text[]) then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown condition.';
    end if;
    v_cond := (p ->> 'condition')::public.asset_condition;
  end if;

  -- The insert triggers enforce role, plan limit, tag rules and references (RLS is bypassed here).
  insert into public.assets (client_id, organization_id, asset_tag, name, category, brand, model, serial_number,
    description, condition, location_id, department_id)
  values (v_client, v_org, p ->> 'asset_tag', p ->> 'name', p ->> 'category', p ->> 'brand', p ->> 'model',
    p ->> 'serial_number', p ->> 'description', coalesce(v_cond, 'good'), v_location, v_dept)
  on conflict (client_id) do nothing
  returning * into created;

  if created.id is null then
    -- A concurrent call with the same client_id won the race.
    select a.* into created from public.assets a
    where a.client_id = v_client and a.organization_id in (select private.member_org_ids());
    if created.id is null then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'client_id is already in use.';
    end if;
    return to_jsonb(created);
  end if;

  perform private.audit_action(created.organization_id, 'rpc:create_asset', 'assets', created.id,
    jsonb_build_object('client_id', created.client_id, 'asset_tag', created.asset_tag));

  return to_jsonb(created);
end;
$$;

-- ── resolve_qr ────────────────────────────────────────────────────────────────
-- Same error whether the token is unknown or belongs to another organization.
create function public.resolve_qr(p_token text)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  result jsonb;
begin
  if auth.uid() is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to scan assets.';
  end if;

  select jsonb_build_object('asset_id', a.id, 'organization_id', a.organization_id)
  into result
  from public.assets a
  where p_token is not null and a.qr_token = p_token
    and a.organization_id in (select private.member_org_ids());

  if result is null then
    raise exception 'ASSET_NOT_FOUND' using errcode = 'P0001', detail = 'No asset matches this code.';
  end if;
  return result;
end;
$$;

-- ── rotate_qr_token ───────────────────────────────────────────────────────────
create function public.rotate_qr_token(p_asset_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  asset     public.assets;
  me        public.organization_members;
  new_token text;
begin
  if auth.uid() is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to manage assets.';
  end if;

  select a.* into asset from public.assets a where a.id = p_asset_id for update;
  if asset.id is not null then
    me := private.current_member(asset.organization_id);
  end if;
  if me.id is null then
    raise exception 'ASSET_NOT_FOUND' using errcode = 'P0001', detail = 'Asset not found.';
  end if;
  if me.role not in ('owner', 'admin', 'manager') then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners, admins and managers can replace QR codes.';
  end if;

  new_token := private.random_token(16);
  perform set_config('handover.qr_rotation', 'on', true);
  update public.assets set qr_token = new_token where id = asset.id;
  perform set_config('handover.qr_rotation', 'off', true);

  perform private.audit_action(asset.organization_id, 'rpc:rotate_qr_token', 'assets', asset.id, null);

  return jsonb_build_object('qr_token', new_token);
end;
$$;

-- ── asset_categories ──────────────────────────────────────────────────────────
create function public.asset_categories(p_organization_id uuid)
returns setof text
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
  if auth.uid() is null or p_organization_id is null
     or p_organization_id not in (select private.member_org_ids()) then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'You are not a member of this organization.';
  end if;

  return query
    select a.category
    from public.assets a
    where a.organization_id = p_organization_id and a.archived_at is null
    group by a.category
    order by count(*) desc, a.category;
end;
$$;

-- ── Privileges ────────────────────────────────────────────────────────────────
revoke all on function public.create_asset(jsonb) from public, anon;
revoke all on function public.resolve_qr(text) from public, anon;
revoke all on function public.rotate_qr_token(uuid) from public, anon;
revoke all on function public.asset_categories(uuid) from public, anon;

grant execute on function public.create_asset(jsonb) to authenticated;
grant execute on function public.resolve_qr(text) to authenticated;
grant execute on function public.rotate_qr_token(uuid) to authenticated;
grant execute on function public.asset_categories(uuid) to authenticated;
