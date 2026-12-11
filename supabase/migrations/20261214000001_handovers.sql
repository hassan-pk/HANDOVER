-- Handover — M3: the handover engine (the ledger).
--
--   Tables (PostgREST, SELECT only, under RLS): handovers, handover_accessories,
--     handover_acknowledgements, handover_photos, handover_discrepancies, asset_assignments, notifications
--   submit_handover(p jsonb)              → handover with children (idempotent on client_id)
--   respond_to_handover(p jsonb)          → handover with children (idempotent on the receiver ack client_id)
--   cancel_handover(p_handover_id, p_reason) → handover with children
--   resolve_discrepancy(p_discrepancy_id, p_note) → discrepancy row
--   mark_notifications_read(p_ids uuid[]) → number of notifications marked
--   dashboard_summary(p_organization_id)  → counts and recent history
--   private.expire_pending_handovers()    → number of handovers expired (pg_cron, every 15 minutes)
--
-- Error codes: NOT_AUTHORIZED, VALIDATION_FAILED, ASSET_NOT_FOUND, ASSET_NOT_AVAILABLE,
-- ASSET_HAS_PENDING_HANDOVER, SENDER_NOT_HOLDER, RECEIVER_NOT_ACTIVE_MEMBER, HANDOVER_NOT_PENDING,
-- HANDOVER_EXPIRED, NOT_HANDOVER_PARTY, SIGNATURE_REQUIRED, APPEND_ONLY.
--
-- Concurrency. Every function that changes custody takes row locks in one fixed order:
--   asset (FOR UPDATE) → handover (FOR UPDATE) → organization (receipt counter, via UPDATE).
-- submit_handover locks only the asset; respond_to_handover locks asset, then handover, then
-- organization; cancel_handover and the expiry job lock only the handover (they never touch the
-- asset row). No function locks in the opposite order, so these paths cannot deadlock. The asset lock
-- serializes everything that decides who holds an asset: two submits for one asset run one after
-- the other, and the second sees the first's pending handover (ASSET_HAS_PENDING_HANDOVER). A
-- response racing a cancel or the expiry job serializes on the handover lock, and the loser sees
-- a non-pending status (HANDOVER_NOT_PENDING). The partial unique indexes
-- handovers_one_pending_per_asset_uq and asset_assignments_one_active_uq back these rules up even
-- if a future code path forgot a lock.
--
-- Transaction-local settings (never settable by app clients, which cannot call set_config):
--   handover.internal = 'on'       set by these RPCs around their writes. Required to change a pending
--                                  handover, an accessory's present_at_receipt, an assignment's end,
--                                  and (M2) to move an asset to or from 'assigned'.
--   handover.handover_id = <uuid>  recorded by the M2 asset triggers as asset_history.handover_id.

-- ══ Tables ════════════════════════════════════════════════════════════════════

create table public.handovers (
  id                  uuid primary key default gen_random_uuid(),
  organization_id     uuid not null references public.organizations (id) on delete restrict,
  client_id           uuid not null unique,   -- idempotency key generated on the device
  receipt_number      text,                   -- assigned at completion, e.g. "HO-2026-000123"
  type                public.handover_type not null,
  status              public.handover_status not null default 'pending',
  asset_id            uuid not null references public.assets (id) on delete restrict,
  sender_member_id    uuid not null references public.organization_members (id),
  receiver_member_id  uuid references public.organization_members (id),
  external_recipient  jsonb,                  -- Phase 2: {name, email, company}; exactly one receiver kind
  location_id         uuid references public.locations (id),
  notes               text check (notes is null or length(notes) <= 2000),
  initiated_by        uuid not null references public.organization_members (id),
  expires_at          timestamptz not null,
  completed_at        timestamptz,
  cancelled_at        timestamptz,
  cancel_reason       text check (cancel_reason is null or length(cancel_reason) <= 500),
  receipt_path        text,
  receipt_sha256      text check (receipt_sha256 is null or receipt_sha256 ~ '^[0-9a-f]{64}$'),
  created_at          timestamptz not null default now(),
  updated_at          timestamptz not null default now(),
  constraint handovers_one_receiver_ck check ((receiver_member_id is null) <> (external_recipient is null)),
  constraint handovers_distinct_parties_ck check (receiver_member_id is distinct from sender_member_id),
  constraint handovers_completed_ck check ((status = 'completed') = (completed_at is not null)),
  constraint handovers_cancelled_ck check ((status = 'cancelled') = (cancelled_at is not null)),
  constraint handovers_receipt_number_ck check (
    (status = 'completed') = (receipt_number is not null)
    and (receipt_number is null or receipt_number ~ '^[A-Z0-9]{1,6}-[0-9]{4}-[0-9]{6,}$')),
  constraint handovers_receipt_path_ck check (
    receipt_path is null or receipt_path = organization_id::text || '/' || id::text || '.pdf'),
  constraint handovers_expiry_ck check (expires_at > created_at)
);
create unique index handovers_one_pending_per_asset_uq on public.handovers (asset_id) where status = 'pending';
create unique index handovers_receipt_uq on public.handovers (organization_id, receipt_number)
  where receipt_number is not null;
create index handovers_org_updated_idx on public.handovers (organization_id, updated_at);
create index handovers_receiver_idx on public.handovers (receiver_member_id, status);
create index handovers_sender_idx on public.handovers (sender_member_id, status);
create index handovers_asset_idx on public.handovers (asset_id, created_at desc);
create index handovers_pending_expiry_idx on public.handovers (expires_at) where status = 'pending';

create table public.handover_accessories (
  id                  uuid primary key default gen_random_uuid(),
  organization_id     uuid not null references public.organizations (id) on delete restrict,
  handover_id         uuid not null references public.handovers (id) on delete restrict,
  name                text not null check (length(trim(name)) between 1 and 120),
  quantity            int not null default 1 check (quantity between 1 and 9999),
  present_at_send     boolean not null,
  present_at_receipt  boolean,              -- null until the receiver inspects; set once
  position            int not null default 0,
  created_at          timestamptz not null default now()
);
create index handover_accessories_handover_idx on public.handover_accessories (handover_id, position);
create index handover_accessories_org_created_idx on public.handover_accessories (organization_id, created_at);

create table public.handover_acknowledgements (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references public.organizations (id) on delete restrict,
  handover_id      uuid not null references public.handovers (id) on delete restrict,
  client_id        uuid not null unique,
  party            public.party_role not null,
  member_id        uuid references public.organization_members (id),   -- null only for external recipients
  user_id          uuid references auth.users (id),                    -- the authenticated identity that confirmed
  decision         public.ack_decision not null,
  condition        public.asset_condition not null,                    -- the party's inspection result
  notes            text check (notes is null or length(notes) <= 2000),
  signature_path   text,
  device_info      jsonb,
  acknowledged_at  timestamptz not null default now(),                 -- server clock, never client-supplied
  unique (handover_id, party),
  constraint handover_acknowledgements_sender_confirms_ck check (party = 'receiver' or decision = 'confirmed')
);
create index handover_acknowledgements_org_idx on public.handover_acknowledgements (organization_id, acknowledged_at);

create table public.handover_photos (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references public.organizations (id) on delete restrict,
  handover_id      uuid not null references public.handovers (id) on delete restrict,
  party            public.party_role not null,
  storage_path     text not null unique,   -- object name in the handover-photos bucket
  caption          text check (caption is null or length(caption) <= 200),
  uploaded_by      uuid not null references public.organization_members (id),
  created_at       timestamptz not null default now()
);
create index handover_photos_handover_idx on public.handover_photos (handover_id);
create index handover_photos_org_created_idx on public.handover_photos (organization_id, created_at);

create table public.handover_discrepancies (
  id                  uuid primary key default gen_random_uuid(),
  organization_id     uuid not null references public.organizations (id) on delete restrict,
  handover_id         uuid not null references public.handovers (id) on delete restrict,
  acknowledgement_id  uuid not null references public.handover_acknowledgements (id) on delete restrict,
  type                public.discrepancy_type not null,
  description         text not null check (length(trim(description)) between 1 and 1000),
  accessory_id        uuid references public.handover_accessories (id),
  photo_id            uuid references public.handover_photos (id),
  reported_by         uuid not null references public.organization_members (id),
  created_at          timestamptz not null default now(),
  resolved_at         timestamptz,          -- resolution is the only allowed update
  resolved_by         uuid references public.organization_members (id),
  resolution_note     text check (resolution_note is null or length(resolution_note) <= 1000),
  constraint handover_discrepancies_resolution_ck check ((resolved_at is null) = (resolved_by is null))
);
create index handover_discrepancies_handover_idx on public.handover_discrepancies (handover_id);
create index handover_discrepancies_open_idx on public.handover_discrepancies (organization_id) where resolved_at is null;

create table public.asset_assignments (
  id                 uuid primary key default gen_random_uuid(),
  organization_id    uuid not null references public.organizations (id) on delete restrict,
  asset_id           uuid not null references public.assets (id) on delete restrict,
  member_id          uuid not null references public.organization_members (id),
  start_handover_id  uuid not null references public.handovers (id),
  end_handover_id    uuid references public.handovers (id),
  started_at         timestamptz not null,
  ended_at           timestamptz,
  check (ended_at is null or ended_at >= started_at),
  check ((ended_at is null) = (end_handover_id is null))
);
-- Rule: an asset has at most one active assignment (holder).
create unique index asset_assignments_one_active_uq on public.asset_assignments (asset_id) where ended_at is null;
create index asset_assignments_member_active_idx on public.asset_assignments (member_id) where ended_at is null;
create index asset_assignments_asset_idx on public.asset_assignments (asset_id, started_at desc);

create table public.notifications (
  id                   uuid primary key default gen_random_uuid(),
  organization_id      uuid not null references public.organizations (id) on delete cascade,
  recipient_member_id  uuid not null references public.organization_members (id) on delete cascade,
  -- handover_request | return_request | handover_completed | handover_rejected | handover_cancelled | handover_expired
  type                 text not null check (length(type) between 1 and 60),
  title                text not null,
  body                 text not null,
  data                 jsonb not null default '{}',   -- {handover_id, asset_id}
  read_at              timestamptz,
  pushed_at            timestamptz,
  created_at           timestamptz not null default now()
);
create index notifications_recipient_idx on public.notifications (recipient_member_id, created_at desc);
create index notifications_unread_idx on public.notifications (recipient_member_id) where read_at is null;

-- The asset's history now links to the handover that caused each event.
alter table public.asset_history
  add constraint asset_history_handover_id_fkey foreign key (handover_id) references public.handovers (id);
create index asset_history_handover_idx on public.asset_history (handover_id) where handover_id is not null;
comment on column public.asset_history.handover_id is 'The handover that caused the event, if any.';

-- ══ Integrity triggers ════════════════════════════════════════════════════════
-- These fire for every role, including the table owner and the service role.

create function private.handover_internal()
returns boolean
language sql
stable
set search_path = ''
as $$
  select coalesce(current_setting('handover.internal', true), '') = 'on';
$$;

-- handovers: a pending handover changes only inside the handover RPCs; a final one never changes,
-- except that the receipt generator (service role) may set receipt_path and receipt_sha256 once.
create function private.handovers_guard()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if tg_op = 'DELETE' then
    raise exception 'APPEND_ONLY' using errcode = 'P0001', detail = 'Handovers cannot be deleted.';
  end if;

  if new.id is distinct from old.id
     or new.organization_id is distinct from old.organization_id
     or new.client_id is distinct from old.client_id
     or new.type is distinct from old.type
     or new.asset_id is distinct from old.asset_id
     or new.sender_member_id is distinct from old.sender_member_id
     or new.receiver_member_id is distinct from old.receiver_member_id
     or new.external_recipient is distinct from old.external_recipient
     or new.location_id is distinct from old.location_id
     or new.notes is distinct from old.notes
     or new.initiated_by is distinct from old.initiated_by
     or new.expires_at is distinct from old.expires_at
     or new.created_at is distinct from old.created_at then
    raise exception 'APPEND_ONLY' using errcode = 'P0001',
      detail = 'The parties, asset and terms of a handover cannot be changed.';
  end if;

  if old.status = 'pending' then
    if not private.handover_internal() then
      raise exception 'APPEND_ONLY' using errcode = 'P0001',
        detail = 'A pending handover changes only through the handover functions.';
    end if;
    if new.receipt_path is not null or new.receipt_sha256 is not null then
      raise exception 'APPEND_ONLY' using errcode = 'P0001', detail = 'A pending handover has no receipt.';
    end if;
    return new;
  end if;

  -- Finalized: only the receipt file reference, once, by the service role.
  if (to_jsonb(new) - array['receipt_path', 'receipt_sha256', 'updated_at'])
     is distinct from (to_jsonb(old) - array['receipt_path', 'receipt_sha256', 'updated_at']) then
    raise exception 'APPEND_ONLY' using errcode = 'P0001',
      detail = format('A %s handover cannot be changed.', old.status);
  end if;
  if current_user <> 'service_role'
     or old.status not in ('completed', 'rejected')
     or (old.receipt_path is not null and new.receipt_path is distinct from old.receipt_path)
     or (old.receipt_sha256 is not null and new.receipt_sha256 is distinct from old.receipt_sha256) then
    raise exception 'APPEND_ONLY' using errcode = 'P0001',
      detail = 'Only the receipt generator can attach a receipt, and only once.';
  end if;
  return new;
end;
$$;

create trigger handovers_guard before update or delete on public.handovers
  for each row execute function private.handovers_guard();
create trigger handovers_set_updated_at before update on public.handovers
  for each row execute function private.set_updated_at();
create trigger handovers_audit after insert or update or delete on public.handovers
  for each row execute function private.audit_row_change();

-- handover_accessories: append-only, except the receiver's present_at_receipt, set once while pending.
create function private.handover_accessories_guard()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if tg_op = 'UPDATE'
     and (to_jsonb(new) - 'present_at_receipt') = (to_jsonb(old) - 'present_at_receipt')
     and old.present_at_receipt is null
     and private.handover_internal()
     and exists (select 1 from public.handovers h where h.id = new.handover_id and h.status = 'pending') then
    return new;
  end if;
  raise exception 'APPEND_ONLY' using errcode = 'P0001',
    detail = format('handover_accessories rows cannot be %s.', lower(tg_op) || 'd');
end;
$$;

create trigger handover_accessories_guard before update or delete on public.handover_accessories
  for each row execute function private.handover_accessories_guard();
create trigger handover_accessories_audit after insert or update or delete on public.handover_accessories
  for each row execute function private.audit_row_change();

create trigger handover_acknowledgements_append_only before update or delete on public.handover_acknowledgements
  for each row execute function private.forbid_mutation();
create trigger handover_acknowledgements_audit after insert on public.handover_acknowledgements
  for each row execute function private.audit_row_change();

create trigger handover_photos_append_only before update or delete on public.handover_photos
  for each row execute function private.forbid_mutation();
create trigger handover_photos_audit after insert on public.handover_photos
  for each row execute function private.audit_row_change();

-- handover_discrepancies: only the resolution may be recorded, once.
create function private.handover_discrepancies_guard()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if tg_op = 'UPDATE'
     and (to_jsonb(new) - array['resolved_at', 'resolved_by', 'resolution_note'])
         = (to_jsonb(old) - array['resolved_at', 'resolved_by', 'resolution_note'])
     and old.resolved_at is null and old.resolved_by is null and old.resolution_note is null
     and new.resolved_at is not null and new.resolved_by is not null then
    return new;
  end if;
  raise exception 'APPEND_ONLY' using errcode = 'P0001',
    detail = 'A discrepancy cannot be changed, except to record its resolution once.';
end;
$$;

create trigger handover_discrepancies_guard before update or delete on public.handover_discrepancies
  for each row execute function private.handover_discrepancies_guard();
create trigger handover_discrepancies_audit after insert or update or delete on public.handover_discrepancies
  for each row execute function private.audit_row_change();

-- asset_assignments: append-only, except ending the active assignment once, inside the handover RPCs.
create function private.asset_assignments_guard()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if tg_op = 'UPDATE'
     and (to_jsonb(new) - array['ended_at', 'end_handover_id']) = (to_jsonb(old) - array['ended_at', 'end_handover_id'])
     and old.ended_at is null and new.ended_at is not null and new.end_handover_id is not null
     and private.handover_internal() then
    return new;
  end if;
  raise exception 'APPEND_ONLY' using errcode = 'P0001',
    detail = 'An assignment cannot be changed, except to end it through a handover.';
end;
$$;

create trigger asset_assignments_guard before update or delete on public.asset_assignments
  for each row execute function private.asset_assignments_guard();
create trigger asset_assignments_audit after insert or update or delete on public.asset_assignments
  for each row execute function private.audit_row_change();

-- notifications: content is fixed; read_at and pushed_at can each be set once.
create function private.notifications_guard()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if (to_jsonb(new) - array['read_at', 'pushed_at']) is distinct from (to_jsonb(old) - array['read_at', 'pushed_at'])
     or (old.read_at is not null and new.read_at is distinct from old.read_at)
     or (old.pushed_at is not null and new.pushed_at is distinct from old.pushed_at) then
    raise exception 'APPEND_ONLY' using errcode = 'P0001',
      detail = 'Only read_at and pushed_at can be set on a notification, once each.';
  end if;
  return new;
end;
$$;

create trigger notifications_guard before update on public.notifications
  for each row execute function private.notifications_guard();

-- ══ Helpers ═══════════════════════════════════════════════════════════════════

-- The caller's active memberships (one per organization).
create function private.my_member_ids()
returns setof uuid
language sql
stable
security definer
set search_path = ''
as $$
  select m.id from public.organization_members m
  where m.user_id = (select auth.uid()) and m.status = 'active';
$$;

-- Handovers in which the caller (through an active membership) is the sender or the receiver.
create function private.party_handovers()
returns table (id uuid, organization_id uuid, client_id uuid)
language sql
stable
security definer
set search_path = ''
as $$
  select h.id, h.organization_id, h.client_id
  from public.handovers h
  join public.organization_members m
    on m.id = h.sender_member_id or m.id = h.receiver_member_id
  where m.user_id = (select auth.uid()) and m.status = 'active' and m.organization_id = h.organization_id;
$$;

create function private.party_handover_ids()
returns setof uuid
language sql
stable
security definer
set search_path = ''
as $$
  select p.id from private.party_handovers() p;
$$;

-- Assets the caller holds or has held.
create function private.held_asset_ids()
returns setof uuid
language sql
stable
security definer
set search_path = ''
as $$
  select distinct a.asset_id
  from public.asset_assignments a
  join public.organization_members m on m.id = a.member_id
  where m.user_id = (select auth.uid()) and m.status = 'active';
$$;

create function private.is_manager(r public.member_role)
returns boolean
language sql
immutable
set search_path = ''
as $$
  select coalesce(r in ('owner', 'admin', 'manager'), false);
$$;

-- A file reference must name an object in the handover's own folder: {org}/{handover_client_id}/{file}.
create function private.handover_file_ok(path text, org_id uuid, handover_client_id uuid)
returns boolean
language sql
immutable
set search_path = ''
as $$
  select coalesce(
    left(path, length(prefix)) = prefix
    and substr(path, length(prefix) + 1) ~* '^[A-Za-z0-9_-][A-Za-z0-9._-]{0,99}\.(jpg|jpeg|png|webp)$',
    false)
  from (select org_id::text || '/' || handover_client_id::text || '/' as prefix) x;
$$;

create function private.member_name(member_id uuid)
returns text
language sql
stable
security definer
set search_path = ''
as $$
  select p.full_name from public.organization_members m join public.profiles p on p.id = m.user_id
  where m.id = member_id;
$$;

-- The handover row with all of its children, as returned by every handover RPC.
create function private.handover_json(p_handover_id uuid)
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
  select to_jsonb(h) || jsonb_build_object(
    'accessories', coalesce((
      select jsonb_agg(to_jsonb(a) order by a.position, a.id)
      from public.handover_accessories a where a.handover_id = h.id), '[]'::jsonb),
    'acknowledgements', coalesce((
      select jsonb_agg(to_jsonb(k) order by k.party)
      from public.handover_acknowledgements k where k.handover_id = h.id), '[]'::jsonb),
    'photos', coalesce((
      select jsonb_agg(to_jsonb(p) order by p.party, p.storage_path)
      from public.handover_photos p where p.handover_id = h.id), '[]'::jsonb),
    'discrepancies', coalesce((
      select jsonb_agg(to_jsonb(d) order by d.created_at, d.description, d.id)
      from public.handover_discrepancies d where d.handover_id = h.id), '[]'::jsonb))
  from public.handovers h
  where h.id = p_handover_id;
$$;

create function private.notify(org_id uuid, recipient uuid, kind text, title text, body text, data jsonb)
returns void
language sql
security definer
set search_path = ''
as $$
  insert into public.notifications (organization_id, recipient_member_id, type, title, body, data)
  values (org_id, recipient, kind, title, body, data);
$$;

create function private.record_history(h public.handovers, event text, actor uuid, details jsonb)
returns void
language sql
security definer
set search_path = ''
as $$
  insert into public.asset_history (organization_id, asset_id, event, actor_member_id, handover_id, details)
  values (h.organization_id, h.asset_id, event, actor, h.id,
          jsonb_build_object('type', h.type, 'sender_member_id', h.sender_member_id,
                             'receiver_member_id', h.receiver_member_id) || coalesce(details, '{}'::jsonb));
$$;

-- Marks overdue pending handovers as expired (all of them, or only those of one asset), records
-- history and tells the sender. The asset never changed hands, so it is left as it is.
create function private.expire_handovers(p_asset_id uuid)
returns int
language plpgsql
security definer
set search_path = ''
as $$
declare
  h       public.handovers;
  expired int := 0;
  asset_name text;
begin
  for h in
    select * from public.handovers
    where status = 'pending' and expires_at <= now() and (p_asset_id is null or asset_id = p_asset_id)
    order by expires_at
    for update skip locked
  loop
    perform set_config('handover.internal', 'on', true);
    update public.handovers set status = 'expired' where id = h.id;
    perform set_config('handover.internal', 'off', true);

    perform private.record_history(h, 'handover_expired', null, jsonb_build_object('expires_at', h.expires_at));
    select a.name into asset_name from public.assets a where a.id = h.asset_id;
    perform private.notify(h.organization_id, h.sender_member_id, 'handover_expired', 'Handover expired',
      format('%s did not respond in time. %s stays with its holder.',
             coalesce(private.member_name(h.receiver_member_id), 'The receiver'), asset_name),
      jsonb_build_object('handover_id', h.id, 'asset_id', h.asset_id));
    perform private.audit_action(h.organization_id, 'rpc:expire_handover', 'handovers', h.id,
      jsonb_build_object('expires_at', h.expires_at));
    expired := expired + 1;
  end loop;
  return expired;
end;
$$;

create function private.expire_pending_handovers()
returns int
language sql
security definer
set search_path = ''
as $$
  select private.expire_handovers(null);
$$;

revoke all on function private.handover_internal(), private.handovers_guard(), private.handover_accessories_guard(),
  private.handover_discrepancies_guard(), private.asset_assignments_guard(), private.notifications_guard(),
  private.my_member_ids(), private.party_handovers(), private.party_handover_ids(), private.held_asset_ids(),
  private.is_manager(public.member_role), private.handover_file_ok(text, uuid, uuid), private.member_name(uuid),
  private.handover_json(uuid), private.notify(uuid, uuid, text, text, text, jsonb),
  private.record_history(public.handovers, text, uuid, jsonb), private.expire_handovers(uuid),
  private.expire_pending_handovers() from public;
-- Used by RLS and storage policies, which run as the requesting user.
grant execute on function private.my_member_ids(), private.party_handovers(), private.party_handover_ids(),
  private.held_asset_ids(), private.handover_internal() to authenticated, service_role;

-- ══ Row-level security ════════════════════════════════════════════════════════
-- Clients only read. Every write goes through the RPCs below.

alter table public.handovers                 enable row level security;
alter table public.handover_accessories      enable row level security;
alter table public.handover_acknowledgements enable row level security;
alter table public.handover_photos           enable row level security;
alter table public.handover_discrepancies    enable row level security;
alter table public.asset_assignments         enable row level security;
alter table public.notifications             enable row level security;

revoke all on public.handovers, public.handover_accessories, public.handover_acknowledgements,
  public.handover_photos, public.handover_discrepancies, public.asset_assignments, public.notifications
  from anon, authenticated, service_role;

grant select on public.handovers, public.handover_accessories, public.handover_acknowledgements,
  public.handover_photos, public.handover_discrepancies, public.asset_assignments, public.notifications
  to authenticated;

-- Managers and above see every handover of their organization; members see those they are party to.
create policy handovers_select on public.handovers for select to authenticated
  using (organization_id in (select private.org_ids_with_role('{owner,admin,manager}'))
         or id in (select private.party_handover_ids()));
create policy handover_accessories_select on public.handover_accessories for select to authenticated
  using (organization_id in (select private.org_ids_with_role('{owner,admin,manager}'))
         or handover_id in (select private.party_handover_ids()));
create policy handover_acknowledgements_select on public.handover_acknowledgements for select to authenticated
  using (organization_id in (select private.org_ids_with_role('{owner,admin,manager}'))
         or handover_id in (select private.party_handover_ids()));
create policy handover_photos_select on public.handover_photos for select to authenticated
  using (organization_id in (select private.org_ids_with_role('{owner,admin,manager}'))
         or handover_id in (select private.party_handover_ids()));
create policy handover_discrepancies_select on public.handover_discrepancies for select to authenticated
  using (organization_id in (select private.org_ids_with_role('{owner,admin,manager}'))
         or handover_id in (select private.party_handover_ids()));

-- Custody: managers and above see all; members see the custody chain of assets they hold or held.
create policy asset_assignments_select on public.asset_assignments for select to authenticated
  using (organization_id in (select private.org_ids_with_role('{owner,admin,manager}'))
         or asset_id in (select private.held_asset_ids()));

-- Notifications: the recipient only. They are marked read through mark_notifications_read().
create policy notifications_select on public.notifications for select to authenticated
  using (recipient_member_id in (select private.my_member_ids()));

-- asset_history (M2: every member reads every event). Events caused by a handover name its parties,
-- so they are now limited like the handover itself: managers and above, or the handover's parties.
-- Events without a handover (created, updated, archived, ...) stay visible to every member.
drop policy asset_history_select on public.asset_history;
create policy asset_history_select on public.asset_history for select to authenticated
  using (organization_id in (select private.member_org_ids())
         and (handover_id is null
              or organization_id in (select private.org_ids_with_role('{owner,admin,manager}'))
              or handover_id in (select private.party_handover_ids())));

-- The service role reads everything and may only attach receipts and record push delivery.
grant select on public.handovers, public.handover_accessories, public.handover_acknowledgements,
  public.handover_photos, public.handover_discrepancies, public.asset_assignments, public.notifications
  to service_role;
grant update (receipt_path, receipt_sha256) on public.handovers to service_role;
grant update (pushed_at) on public.notifications to service_role;

-- ══ Storage ═══════════════════════════════════════════════════════════════════
-- handover-photos: {org}/{handover_client_id}/{file}.jpg   signatures: {org}/{handover_client_id}/{party}.png
-- Files are uploaded before submit/respond (offline outbox), so any active member of the
-- organization may upload into its folder; a file is meaningless until a handover references it.
-- Reading needs manager+ in the organization or being a party of the handover whose client_id
-- names the folder. No client updates or deletes: evidence is immutable.
-- receipts: {org}/{handover_id}.pdf, written only by the receipt generator (service role).
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types) values
  ('handover-photos', 'handover-photos', false, 5242880, array['image/jpeg', 'image/png', 'image/webp']),
  ('signatures', 'signatures', false, 1048576, array['image/png', 'image/jpeg', 'image/webp']),
  ('receipts', 'receipts', false, 10485760, array['application/pdf'])
on conflict (id) do nothing;

create policy handover_files_objects_insert on storage.objects for insert to authenticated
  with check (bucket_id in ('handover-photos', 'signatures')
              and array_length(storage.foldername(name), 1) = 2
              and private.try_uuid((storage.foldername(name))[1]) in (select private.member_org_ids())
              and private.try_uuid((storage.foldername(name))[2]) is not null);

create policy handover_files_objects_select on storage.objects for select to authenticated
  using (bucket_id in ('handover-photos', 'signatures')
         and (private.try_uuid((storage.foldername(name))[1])
                in (select private.org_ids_with_role('{owner,admin,manager}'))
              or (storage.foldername(name))[1] || '/' || (storage.foldername(name))[2]
                in (select p.organization_id::text || '/' || p.client_id::text from private.party_handovers() p)));

create policy receipts_objects_select on storage.objects for select to authenticated
  using (bucket_id = 'receipts'
         and (private.try_uuid((storage.foldername(name))[1])
                in (select private.org_ids_with_role('{owner,admin,manager}'))
              or name in (select p.organization_id::text || '/' || p.id::text || '.pdf' from private.party_handovers() p)));

-- ══ RPCs ══════════════════════════════════════════════════════════════════════

-- ── submit_handover ───────────────────────────────────────────────────────────
-- Replaying a client_id returns the handover created by the first call, provided the replay comes
-- from the same user and describes the same handover; anything else is VALIDATION_FAILED.
create function private.submit_replay(existing public.handovers, p jsonb, ack_client uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
  if not exists (
       select 1 from public.organization_members m
       where m.id = existing.initiated_by and m.user_id = (select auth.uid()))
     or existing.organization_id is distinct from private.try_uuid(p ->> 'organization_id')
     or existing.type::text is distinct from p ->> 'type'
     or existing.asset_id is distinct from private.try_uuid(p ->> 'asset_id')
     or existing.sender_member_id is distinct from private.try_uuid(p ->> 'sender_member_id')
     or existing.receiver_member_id is distinct from private.try_uuid(p ->> 'receiver_member_id')
     or not exists (
       select 1 from public.handover_acknowledgements k
       where k.handover_id = existing.id and k.party = 'sender' and k.client_id = ack_client) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'client_id is already used by a different handover.';
  end if;
  return private.handover_json(existing.id);
end;
$$;

create function public.submit_handover(p jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller      uuid := auth.uid();
  v_client    uuid;
  v_org       uuid;
  v_asset     uuid;
  v_sender    uuid;
  v_receiver  uuid;
  v_location  uuid;
  v_type      public.handover_type;
  v_notes     text;
  v_ack       jsonb;
  v_ack_client uuid;
  v_cond      public.asset_condition;
  v_ack_notes text;
  v_sig       text;
  v_device    jsonb;
  v_acc       jsonb;
  v_photos    jsonb;
  item        jsonb;
  existing    public.handovers;
  me          public.organization_members;
  receiver    public.organization_members;
  org         public.organizations;
  asset       public.assets;
  holder      uuid;
  ho          public.handovers;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to hand over assets.';
  end if;

  -- ── Payload shape ──
  if p is null or jsonb_typeof(p) <> 'object' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'The payload must be a JSON object.';
  end if;
  v_client   := private.try_uuid(p ->> 'client_id');
  v_org      := private.try_uuid(p ->> 'organization_id');
  v_asset    := private.try_uuid(p ->> 'asset_id');
  v_sender   := private.try_uuid(p ->> 'sender_member_id');
  v_receiver := private.try_uuid(p ->> 'receiver_member_id');
  v_ack      := p -> 'sender_ack';
  if v_ack is null or jsonb_typeof(v_ack) <> 'object' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'sender_ack is required.';
  end if;
  v_ack_client := private.try_uuid(v_ack ->> 'client_id');
  if v_client is null or v_org is null or v_asset is null or v_sender is null or v_receiver is null
     or v_ack_client is null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'client_id, organization_id, asset_id, sender_member_id, receiver_member_id and sender_ack.client_id must be UUIDs.';
  end if;
  if coalesce(p ->> 'type', '') <> all (enum_range(null::public.handover_type)::text[]) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'type must be issue, transfer or return.';
  end if;
  v_type := (p ->> 'type')::public.handover_type;

  -- ── Replay (fast path, before any lock) ──
  select h.* into existing from public.handovers h where h.client_id = v_client;
  if existing.id is not null then
    return private.submit_replay(existing, p, v_ack_client);
  end if;

  if coalesce(v_ack ->> 'condition', '') <> all (enum_range(null::public.asset_condition)::text[]) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'sender_ack.condition is required.';
  end if;
  v_cond      := (v_ack ->> 'condition')::public.asset_condition;
  v_notes     := nullif(trim(p ->> 'notes'), '');
  v_ack_notes := nullif(trim(v_ack ->> 'notes'), '');
  v_sig       := nullif(v_ack ->> 'signature_path', '');
  v_device    := nullif(v_ack -> 'device_info', 'null'::jsonb);
  v_acc       := coalesce(nullif(p -> 'accessories', 'null'::jsonb), '[]'::jsonb);
  v_photos    := coalesce(nullif(p -> 'photo_paths', 'null'::jsonb), '[]'::jsonb);

  if length(v_notes) > 2000 or length(v_ack_notes) > 2000 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Notes must be at most 2000 characters.';
  end if;
  if v_device is not null and (jsonb_typeof(v_device) <> 'object' or length(v_device::text) > 2000) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'device_info must be a small JSON object.';
  end if;
  if nullif(p ->> 'location_id', '') is not null then
    v_location := private.try_uuid(p ->> 'location_id');
    if v_location is null or not exists (
      select 1 from public.locations l
      where l.id = v_location and l.organization_id = v_org and l.archived_at is null) then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown location.';
    end if;
  end if;

  if jsonb_typeof(v_acc) <> 'array' or jsonb_array_length(v_acc) > 50 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'accessories must be an array of at most 50 items.';
  end if;
  for item in select value from jsonb_array_elements(v_acc) loop
    if jsonb_typeof(item) <> 'object'
       or length(trim(coalesce(item ->> 'name', ''))) not between 1 and 120
       or jsonb_typeof(item -> 'present_at_send') is distinct from 'boolean'
       or (item ? 'quantity' and (jsonb_typeof(item -> 'quantity') <> 'number'
                                  or (item ->> 'quantity') !~ '^[0-9]{1,4}$'
                                  or (item ->> 'quantity')::int < 1)) then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
        detail = 'Each accessory needs a name (1-120 characters), present_at_send (true/false) and a quantity of 1-9999.';
    end if;
  end loop;

  if jsonb_typeof(v_photos) <> 'array' or jsonb_array_length(v_photos) > 20
     or exists (select 1 from jsonb_array_elements(v_photos) x where jsonb_typeof(x) <> 'string')
     or (select count(distinct x) <> count(*) from jsonb_array_elements_text(v_photos) x) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'photo_paths must be an array of at most 20 distinct paths.';
  end if;
  if exists (select 1 from jsonb_array_elements_text(v_photos) x where not private.handover_file_ok(x, v_org, v_client))
     or (v_sig is not null and not private.handover_file_ok(v_sig, v_org, v_client)) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'Photo and signature paths must be {organization_id}/{handover client_id}/{file}.jpg|.jpeg|.png|.webp';
  end if;

  -- ── Caller ──
  me := private.current_member(v_org);
  if me.id is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'You are not a member of this organization.';
  end if;
  if v_sender <> me.id then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'You can only start a handover as its sender.';
  end if;
  select o.* into org from public.organizations o where o.id = v_org;

  -- ── Lock the asset: serializes every custody decision about it ──
  select a.* into asset from public.assets a where a.id = v_asset for update;
  if asset.id is null or asset.organization_id <> v_org then
    raise exception 'ASSET_NOT_FOUND' using errcode = 'P0001', detail = 'Asset not found.';
  end if;

  -- A concurrent call with the same client_id may have committed while we waited for the lock.
  select h.* into existing from public.handovers h where h.client_id = v_client;
  if existing.id is not null then
    return private.submit_replay(existing, p, v_ack_client);
  end if;
  if exists (select 1 from public.handover_acknowledgements k where k.client_id = v_ack_client) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'sender_ack.client_id is already in use.';
  end if;

  -- An overdue pending handover no longer blocks the asset.
  perform private.expire_handovers(v_asset);

  if asset.archived_at is not null or asset.status in ('retired', 'lost', 'maintenance') then
    raise exception 'ASSET_NOT_AVAILABLE' using errcode = 'P0001',
      detail = format('This asset is %s.', case when asset.archived_at is not null then 'archived' else asset.status::text end);
  end if;
  if exists (select 1 from public.handovers h where h.asset_id = v_asset and h.status = 'pending') then
    raise exception 'ASSET_HAS_PENDING_HANDOVER' using errcode = 'P0001',
      detail = 'This asset already has a handover waiting for a response.';
  end if;

  select m.* into receiver from public.organization_members m
  where m.id = v_receiver and m.organization_id = v_org and m.status = 'active';
  if receiver.id is null or receiver.id = me.id then
    raise exception 'RECEIVER_NOT_ACTIVE_MEMBER' using errcode = 'P0001',
      detail = 'The receiver must be another active member of this organization.';
  end if;

  select s.member_id into holder from public.asset_assignments s where s.asset_id = v_asset and s.ended_at is null;

  case v_type
    when 'issue' then
      if not private.is_manager(me.role) then
        raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
          detail = 'Only owners, admins and managers can issue assets.';
      end if;
      if holder is not null or asset.status <> 'available' then
        raise exception 'ASSET_NOT_AVAILABLE' using errcode = 'P0001',
          detail = 'This asset is already assigned. Use a transfer or a return.';
      end if;
    when 'transfer' then
      if holder is distinct from me.id then
        raise exception 'SENDER_NOT_HOLDER' using errcode = 'P0001', detail = 'Only the current holder can transfer this asset.';
      end if;
      if not (private.is_manager(me.role) or org.allow_peer_transfers) then
        raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
          detail = 'This organization does not allow members to transfer assets to each other.';
      end if;
    when 'return' then
      if holder is distinct from me.id then
        raise exception 'SENDER_NOT_HOLDER' using errcode = 'P0001', detail = 'Only the current holder can return this asset.';
      end if;
      if not private.is_manager(receiver.role) then
        raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
          detail = 'Returns go to an owner, admin or manager.';
      end if;
  end case;

  if org.require_signature and v_sig is null then
    raise exception 'SIGNATURE_REQUIRED' using errcode = 'P0001', detail = 'This organization requires a signature.';
  end if;

  -- ── Record ──
  perform set_config('handover.internal', 'on', true);

  insert into public.handovers (organization_id, client_id, type, status, asset_id, sender_member_id,
    receiver_member_id, location_id, notes, initiated_by, expires_at)
  values (v_org, v_client, v_type, 'pending', v_asset, me.id, receiver.id, v_location, v_notes, me.id,
    now() + make_interval(hours => org.pending_expiry_hours))
  returning * into ho;

  insert into public.handover_acknowledgements (organization_id, handover_id, client_id, party, member_id, user_id,
    decision, condition, notes, signature_path, device_info, acknowledged_at)
  values (v_org, ho.id, v_ack_client, 'sender', me.id, caller, 'confirmed', v_cond, v_ack_notes, v_sig, v_device, now());

  insert into public.handover_accessories (organization_id, handover_id, name, quantity, present_at_send, position)
  select v_org, ho.id, trim(x.value ->> 'name'), coalesce((x.value ->> 'quantity')::int, 1),
         (x.value ->> 'present_at_send')::boolean, x.ord::int - 1
  from jsonb_array_elements(v_acc) with ordinality as x(value, ord);

  insert into public.handover_photos (organization_id, handover_id, party, storage_path, uploaded_by)
  select v_org, ho.id, 'sender', x, me.id from jsonb_array_elements_text(v_photos) x;

  perform set_config('handover.internal', 'off', true);

  perform private.record_history(ho, 'handover_requested', me.id, null);
  perform private.notify(v_org, receiver.id,
    case v_type when 'return' then 'return_request' else 'handover_request' end,
    case v_type when 'return' then 'Return to confirm' else 'Handover to confirm' end,
    format('%s is handing you %s (%s). Inspect it and confirm.',
           coalesce(private.member_name(me.id), 'A colleague'), asset.name, asset.asset_tag),
    jsonb_build_object('handover_id', ho.id, 'asset_id', v_asset));
  perform private.audit_action(v_org, 'rpc:submit_handover', 'handovers', ho.id,
    jsonb_build_object('client_id', v_client, 'type', v_type, 'asset_id', v_asset, 'receiver_member_id', receiver.id));

  return private.handover_json(ho.id);
end;
$$;

-- ── respond_to_handover ───────────────────────────────────────────────────────
create function public.respond_to_handover(p jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller       uuid := auth.uid();
  v_handover   uuid;
  v_client     uuid;
  v_decision   public.ack_decision;
  v_cond       public.asset_condition;
  v_notes      text;
  v_sig        text;
  v_device     jsonb;
  v_acc        jsonb;
  v_disc       jsonb;
  v_photos     jsonb;
  item         jsonb;
  existing_ack public.handover_acknowledgements;
  h            public.handovers;
  me           public.organization_members;
  org          public.organizations;
  asset        public.assets;
  holder       uuid;
  ack_id       uuid;
  receipt      text;
  seq          bigint;
  accepted     boolean;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to respond to handovers.';
  end if;
  if p is null or jsonb_typeof(p) <> 'object' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'The payload must be a JSON object.';
  end if;
  v_handover := private.try_uuid(p ->> 'handover_id');
  v_client   := private.try_uuid(p ->> 'client_id');
  if v_handover is null or v_client is null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'handover_id and client_id must be UUIDs.';
  end if;
  if coalesce(p ->> 'decision', '') <> all (enum_range(null::public.ack_decision)::text[]) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'decision must be confirmed, accepted_with_discrepancies or rejected.';
  end if;
  v_decision := (p ->> 'decision')::public.ack_decision;

  -- ── Replay (fast path) ──
  select k.* into existing_ack from public.handover_acknowledgements k where k.client_id = v_client;
  if existing_ack.id is not null then
    if existing_ack.handover_id = v_handover and existing_ack.party = 'receiver'
       and existing_ack.user_id = caller and existing_ack.decision = v_decision then
      return private.handover_json(v_handover);
    end if;
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'client_id is already used by a different response.';
  end if;

  select x.* into h from public.handovers x where x.id = v_handover;
  if h.id is not null then
    me := private.current_member(h.organization_id);
  end if;
  if me.id is null or h.receiver_member_id is distinct from me.id then
    raise exception 'NOT_HANDOVER_PARTY' using errcode = 'P0001', detail = 'Only the receiver can respond to this handover.';
  end if;

  -- ── Payload ──
  if coalesce(p ->> 'condition', '') <> all (enum_range(null::public.asset_condition)::text[]) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'condition is required.';
  end if;
  v_cond   := (p ->> 'condition')::public.asset_condition;
  v_notes  := nullif(trim(p ->> 'notes'), '');
  v_sig    := nullif(p ->> 'signature_path', '');
  v_device := nullif(p -> 'device_info', 'null'::jsonb);
  v_acc    := coalesce(nullif(p -> 'accessories', 'null'::jsonb), '[]'::jsonb);
  v_disc   := coalesce(nullif(p -> 'discrepancies', 'null'::jsonb), '[]'::jsonb);
  v_photos := coalesce(nullif(p -> 'photo_paths', 'null'::jsonb), '[]'::jsonb);
  accepted := v_decision <> 'rejected';

  if length(v_notes) > 2000 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Notes must be at most 2000 characters.';
  end if;
  if v_device is not null and (jsonb_typeof(v_device) <> 'object' or length(v_device::text) > 2000) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'device_info must be a small JSON object.';
  end if;

  if jsonb_typeof(v_acc) <> 'array' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'accessories must be an array.';
  end if;
  for item in select value from jsonb_array_elements(v_acc) loop
    if jsonb_typeof(item) <> 'object'
       or jsonb_typeof(item -> 'present_at_receipt') is distinct from 'boolean'
       or not exists (select 1 from public.handover_accessories a
                      where a.id = private.try_uuid(item ->> 'id') and a.handover_id = h.id) then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
        detail = 'Each accessory needs the id of an accessory of this handover and present_at_receipt (true/false).';
    end if;
  end loop;
  if (select count(distinct x ->> 'id') <> count(*) from jsonb_array_elements(v_acc) x) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'An accessory is listed twice.';
  end if;

  if jsonb_typeof(v_photos) <> 'array' or jsonb_array_length(v_photos) > 20
     or exists (select 1 from jsonb_array_elements(v_photos) x where jsonb_typeof(x) <> 'string')
     or (select count(distinct x) <> count(*) from jsonb_array_elements_text(v_photos) x) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'photo_paths must be an array of at most 20 distinct paths.';
  end if;

  if jsonb_typeof(v_disc) <> 'array' or jsonb_array_length(v_disc) > 50 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'discrepancies must be an array of at most 50 items.';
  end if;
  for item in select value from jsonb_array_elements(v_disc) loop
    if jsonb_typeof(item) <> 'object'
       or coalesce(item ->> 'type', '') <> all (enum_range(null::public.discrepancy_type)::text[])
       or length(trim(coalesce(item ->> 'description', ''))) not between 1 and 1000
       or (nullif(item ->> 'accessory_id', '') is not null and not exists (
             select 1 from public.handover_accessories a
             where a.id = private.try_uuid(item ->> 'accessory_id') and a.handover_id = h.id))
       or (nullif(item ->> 'photo_path', '') is not null
           and not private.handover_file_ok(item ->> 'photo_path', h.organization_id, h.client_id)) then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
        detail = 'Each discrepancy needs a known type, a description (1-1000 characters) and, optionally, an accessory of this handover and a photo path.';
    end if;
  end loop;

  if exists (select 1 from jsonb_array_elements_text(v_photos) x
             where not private.handover_file_ok(x, h.organization_id, h.client_id))
     or (v_sig is not null and not private.handover_file_ok(v_sig, h.organization_id, h.client_id)) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'Photo and signature paths must be {organization_id}/{handover client_id}/{file}.jpg|.jpeg|.png|.webp';
  end if;

  if v_decision = 'confirmed' and (jsonb_array_length(v_disc) > 0
       or exists (select 1 from jsonb_array_elements(v_acc) x where x -> 'present_at_receipt' = 'false'::jsonb)) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'A confirmation cannot report problems. Accept with discrepancies instead.';
  end if;
  if v_decision = 'accepted_with_discrepancies' and jsonb_array_length(v_disc) = 0 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Describe at least one discrepancy.';
  end if;
  if v_decision = 'rejected' and v_notes is null and jsonb_array_length(v_disc) = 0 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Say why you are rejecting this handover.';
  end if;

  -- ── Locks: asset, then handover ──
  select a.* into asset from public.assets a where a.id = h.asset_id for update;
  select x.* into h from public.handovers x where x.id = v_handover for update;

  -- A concurrent replay may have committed while we waited.
  select k.* into existing_ack from public.handover_acknowledgements k where k.client_id = v_client;
  if existing_ack.id is not null then
    if existing_ack.handover_id = v_handover and existing_ack.party = 'receiver'
       and existing_ack.user_id = caller and existing_ack.decision = v_decision then
      return private.handover_json(v_handover);
    end if;
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'client_id is already used by a different response.';
  end if;

  if h.status <> 'pending' then
    raise exception 'HANDOVER_NOT_PENDING' using errcode = 'P0001',
      detail = format('This handover is already %s.', h.status);
  end if;
  if h.expires_at <= now() then
    -- The raise would roll back a status change; the expiry job records it.
    raise exception 'HANDOVER_EXPIRED' using errcode = 'P0001', detail = 'This handover has expired. Ask the sender to start again.';
  end if;

  select o.* into org from public.organizations o where o.id = h.organization_id;
  if accepted and org.require_signature and v_sig is null then
    raise exception 'SIGNATURE_REQUIRED' using errcode = 'P0001', detail = 'This organization requires a signature.';
  end if;

  -- Re-check custody under the lock: nothing may have changed since the handover was submitted.
  if accepted then
    if asset.archived_at is not null or asset.status in ('retired', 'lost', 'maintenance') then
      raise exception 'ASSET_NOT_AVAILABLE' using errcode = 'P0001',
        detail = format('This asset is %s.', case when asset.archived_at is not null then 'archived' else asset.status::text end);
    end if;
    select s.member_id into holder from public.asset_assignments s where s.asset_id = h.asset_id and s.ended_at is null;
    if h.type = 'issue' and (holder is not null or asset.status <> 'available') then
      raise exception 'ASSET_NOT_AVAILABLE' using errcode = 'P0001', detail = 'This asset has already been assigned.';
    end if;
    if h.type in ('transfer', 'return') and holder is distinct from h.sender_member_id then
      raise exception 'SENDER_NOT_HOLDER' using errcode = 'P0001', detail = 'The sender no longer holds this asset.';
    end if;
    if h.type = 'return' and not private.is_manager(me.role) then
      raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Returns are accepted by owners, admins and managers.';
    end if;
  end if;

  -- ── Record the receiver's acknowledgement and evidence ──
  perform set_config('handover.internal', 'on', true);
  perform set_config('handover.handover_id', h.id::text, true);

  insert into public.handover_acknowledgements (organization_id, handover_id, client_id, party, member_id, user_id,
    decision, condition, notes, signature_path, device_info, acknowledged_at)
  values (h.organization_id, h.id, v_client, 'receiver', me.id, caller, v_decision, v_cond, v_notes, v_sig, v_device, now())
  returning id into ack_id;

  update public.handover_accessories a
  set present_at_receipt = (x.value ->> 'present_at_receipt')::boolean
  from jsonb_array_elements(v_acc) x
  where a.handover_id = h.id and a.id = private.try_uuid(x.value ->> 'id');

  insert into public.handover_photos (organization_id, handover_id, party, storage_path, uploaded_by)
  select h.organization_id, h.id, 'receiver', path, me.id
  from (
    select x as path from jsonb_array_elements_text(v_photos) x
    union
    select d ->> 'photo_path' from jsonb_array_elements(v_disc) d where nullif(d ->> 'photo_path', '') is not null
  ) paths
  on conflict (storage_path) do nothing;

  insert into public.handover_discrepancies (organization_id, handover_id, acknowledgement_id, type, description,
    accessory_id, photo_id, reported_by)
  select h.organization_id, h.id, ack_id, (d ->> 'type')::public.discrepancy_type, trim(d ->> 'description'),
         private.try_uuid(d ->> 'accessory_id'),
         (select ph.id from public.handover_photos ph where ph.handover_id = h.id and ph.storage_path = d ->> 'photo_path'),
         me.id
  from jsonb_array_elements(v_disc) d;

  if accepted then
    -- Custody moves: end the current assignment, open the receiver's (not for returns).
    update public.asset_assignments s
    set ended_at = now(), end_handover_id = h.id
    where s.asset_id = h.asset_id and s.ended_at is null;

    if h.type <> 'return' then
      insert into public.asset_assignments (organization_id, asset_id, member_id, start_handover_id, started_at)
      values (h.organization_id, h.asset_id, me.id, h.id, now());
    end if;

    update public.assets a
    set status = case when h.type = 'return' then 'available'::public.asset_status else 'assigned'::public.asset_status end,
        condition = v_cond,
        location_id = coalesce(h.location_id, a.location_id)
    where a.id = h.asset_id;

    -- Receipt number from the organization's counter (the UPDATE locks the organization row).
    update public.organizations o set next_receipt_seq = o.next_receipt_seq + 1
    where o.id = h.organization_id
    returning o.next_receipt_seq - 1 into seq;
    receipt := org.receipt_prefix || '-' || to_char(now() at time zone org.timezone, 'YYYY') || '-'
               || lpad(seq::text, greatest(6, length(seq::text)), '0');

    update public.handovers
    set status = 'completed', completed_at = now(), receipt_number = receipt
    where id = h.id
    returning * into h;
  else
    update public.handovers set status = 'rejected' where id = h.id returning * into h;
  end if;

  perform set_config('handover.handover_id', '', true);
  perform set_config('handover.internal', 'off', true);

  -- ── History, notification, audit ──
  if accepted then
    perform private.record_history(h, case when h.type = 'return' then 'returned' else 'handover_completed' end, me.id,
      jsonb_build_object('receipt_number', receipt, 'decision', v_decision, 'condition', v_cond));
    perform private.notify(h.organization_id, h.sender_member_id, 'handover_completed',
      case when h.type = 'return' then 'Return completed' else 'Handover completed' end,
      format('%s confirmed receiving %s (%s). Receipt %s.',
             coalesce(private.member_name(me.id), 'The receiver'), asset.name, asset.asset_tag, receipt),
      jsonb_build_object('handover_id', h.id, 'asset_id', h.asset_id, 'receipt_number', receipt));
  else
    perform private.record_history(h, 'handover_rejected', me.id, jsonb_build_object('decision', v_decision));
    perform private.notify(h.organization_id, h.sender_member_id, 'handover_rejected', 'Handover rejected',
      format('%s rejected %s (%s). It stays with you.',
             coalesce(private.member_name(me.id), 'The receiver'), asset.name, asset.asset_tag),
      jsonb_build_object('handover_id', h.id, 'asset_id', h.asset_id));
  end if;
  perform private.audit_action(h.organization_id, 'rpc:respond_to_handover', 'handovers', h.id,
    jsonb_build_object('decision', v_decision, 'receipt_number', receipt,
                       'discrepancies', jsonb_array_length(v_disc)));

  return private.handover_json(h.id);
end;
$$;

-- ── cancel_handover ───────────────────────────────────────────────────────────
create function public.cancel_handover(p_handover_id uuid, p_reason text default null)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  h        public.handovers;
  me       public.organization_members;
  v_reason text := nullif(trim(p_reason), '');
  asset_name text;
begin
  if auth.uid() is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to cancel handovers.';
  end if;

  -- Only the handover row is locked: cancelling never touches the asset.
  select x.* into h from public.handovers x where x.id = p_handover_id for update;
  if h.id is not null then
    me := private.current_member(h.organization_id);
  end if;
  if me.id is null or not (me.id = h.initiated_by or private.is_manager(me.role)) then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only the person who started the handover, or a manager, can cancel it.';
  end if;
  if h.status <> 'pending' then
    raise exception 'HANDOVER_NOT_PENDING' using errcode = 'P0001', detail = format('This handover is already %s.', h.status);
  end if;
  if length(v_reason) > 500 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'The reason must be at most 500 characters.';
  end if;

  perform set_config('handover.internal', 'on', true);
  update public.handovers set status = 'cancelled', cancelled_at = now(), cancel_reason = v_reason
  where id = h.id
  returning * into h;
  perform set_config('handover.internal', 'off', true);

  perform private.record_history(h, 'handover_cancelled', me.id, jsonb_build_object('reason', v_reason));
  select a.name into asset_name from public.assets a where a.id = h.asset_id;
  perform private.notify(h.organization_id, h.receiver_member_id, 'handover_cancelled', 'Handover cancelled',
    format('The handover of %s was cancelled.', asset_name),
    jsonb_build_object('handover_id', h.id, 'asset_id', h.asset_id));
  if me.id <> h.sender_member_id then
    perform private.notify(h.organization_id, h.sender_member_id, 'handover_cancelled', 'Handover cancelled',
      format('%s cancelled your handover of %s.', coalesce(private.member_name(me.id), 'A manager'), asset_name),
      jsonb_build_object('handover_id', h.id, 'asset_id', h.asset_id));
  end if;
  perform private.audit_action(h.organization_id, 'rpc:cancel_handover', 'handovers', h.id,
    jsonb_build_object('reason', v_reason));

  return private.handover_json(h.id);
end;
$$;

-- ── resolve_discrepancy ───────────────────────────────────────────────────────
create function public.resolve_discrepancy(p_discrepancy_id uuid, p_note text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  d      public.handover_discrepancies;
  me     public.organization_members;
  v_note text := nullif(trim(p_note), '');
begin
  if auth.uid() is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to resolve discrepancies.';
  end if;

  select x.* into d from public.handover_discrepancies x where x.id = p_discrepancy_id for update;
  if d.id is not null then
    me := private.current_member(d.organization_id);
  end if;
  if me.id is null or not private.is_manager(me.role) then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners, admins and managers can resolve discrepancies.';
  end if;
  if d.resolved_at is not null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'This discrepancy is already resolved.';
  end if;
  if v_note is null or length(v_note) > 1000 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Add a resolution note of 1-1000 characters.';
  end if;

  update public.handover_discrepancies
  set resolved_at = now(), resolved_by = me.id, resolution_note = v_note
  where id = d.id
  returning * into d;

  perform private.audit_action(d.organization_id, 'rpc:resolve_discrepancy', 'handover_discrepancies', d.id,
    jsonb_build_object('handover_id', d.handover_id, 'note', v_note));

  return to_jsonb(d);
end;
$$;

-- ── mark_notifications_read ───────────────────────────────────────────────────
-- The only way to mark notifications read (no table UPDATE grant). Ids that are not the caller's,
-- or are already read, are ignored.
create function public.mark_notifications_read(p_ids uuid[])
returns int
language plpgsql
security definer
set search_path = ''
as $$
declare
  marked bigint;
begin
  if auth.uid() is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to manage notifications.';
  end if;
  update public.notifications n
  set read_at = now()
  where n.id = any (coalesce(p_ids, '{}'))
    and n.read_at is null
    and n.recipient_member_id in (select private.my_member_ids());
  get diagnostics marked = row_count;
  return marked::int;
end;
$$;

-- ── dashboard_summary ─────────────────────────────────────────────────────────
-- Asset counts and the pending total are organization-wide (members can read every asset anyway).
-- recent applies the asset_history SELECT policy, so a member never sees another person's handover events.
create function public.dashboard_summary(p_organization_id uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  me      public.organization_members := private.current_member(p_organization_id);
  manager boolean;
  result  jsonb;
begin
  if auth.uid() is null or me.id is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'You are not a member of this organization.';
  end if;
  manager := private.is_manager(me.role);

  select jsonb_build_object(
    'total_assets', count(*),
    'available',    count(*) filter (where a.status = 'available'),
    'assigned',     count(*) filter (where a.status = 'assigned'),
    'maintenance',  count(*) filter (where a.status = 'maintenance'),
    'retired',      count(*) filter (where a.status = 'retired'),
    'lost',         count(*) filter (where a.status = 'lost'))
  into result
  from public.assets a
  where a.organization_id = p_organization_id and a.archived_at is null;

  result := result || jsonb_build_object(
    'pending_handovers', (
      select count(*) from public.handovers h
      where h.organization_id = p_organization_id and h.status = 'pending' and h.expires_at > now()),
    'my_pending_actions', (
      select count(*) from public.handovers h
      where h.receiver_member_id = me.id and h.status = 'pending' and h.expires_at > now()),
    'my_assets', (
      select count(*) from public.asset_assignments s where s.member_id = me.id and s.ended_at is null),
    'recent', coalesce((
      select jsonb_agg(r order by r.occurred_at desc, r.id)
      from (
        select e.id, e.asset_id, a.name as asset_name, a.asset_tag, e.event, e.actor_member_id, e.handover_id,
               e.details, e.occurred_at
        from public.asset_history e
        join public.assets a on a.id = e.asset_id
        where e.organization_id = p_organization_id
          and (e.handover_id is null or manager or exists (
                select 1 from public.handovers h
                where h.id = e.handover_id and me.id in (h.sender_member_id, h.receiver_member_id)))
        order by e.occurred_at desc, e.id
        limit 20
      ) r), '[]'::jsonb));

  return result;
end;
$$;

-- ── Privileges ────────────────────────────────────────────────────────────────
revoke all on function private.submit_replay(public.handovers, jsonb, uuid) from public;
revoke all on function public.submit_handover(jsonb) from public, anon;
revoke all on function public.respond_to_handover(jsonb) from public, anon;
revoke all on function public.cancel_handover(uuid, text) from public, anon;
revoke all on function public.resolve_discrepancy(uuid, text) from public, anon;
revoke all on function public.mark_notifications_read(uuid[]) from public, anon;
revoke all on function public.dashboard_summary(uuid) from public, anon;

grant execute on function public.submit_handover(jsonb) to authenticated;
grant execute on function public.respond_to_handover(jsonb) to authenticated;
grant execute on function public.cancel_handover(uuid, text) to authenticated;
grant execute on function public.resolve_discrepancy(uuid, text) to authenticated;
grant execute on function public.mark_notifications_read(uuid[]) to authenticated;
grant execute on function public.dashboard_summary(uuid) to authenticated;

-- ── Expiry schedule ───────────────────────────────────────────────────────────
-- Every 15 minutes where pg_cron is available (hosted Supabase). Local test databases have no
-- pg_cron; there the function is called directly.
-- If pg_cron cannot be set up, the migration still succeeds: schedule the job from the dashboard.
do $$
begin
  if exists (select 1 from pg_catalog.pg_available_extensions where name = 'pg_cron') then
    begin
      if not exists (select 1 from pg_catalog.pg_extension where extname = 'pg_cron') then
        create extension pg_cron with schema pg_catalog;
      end if;
      execute $cron$select cron.schedule('expire-pending-handovers', '*/15 * * * *',
                                         'select private.expire_pending_handovers()')$cron$;
    exception when others then
      raise warning 'pg_cron job expire-pending-handovers was not scheduled: %', sqlerrm;
    end;
  end if;
end;
$$;
