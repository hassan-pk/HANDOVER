-- Handover Desk — tables, integrity triggers, row-level security and shared helpers (docs/desk.md).
--
--   companies, contacts, contact_entries      people and companies outside the organization, and what was said
--   loans, loan_signatures, loan_links        requests, bookings and loans; how an outside borrower signs
--   journeys, journey_items                   joiners and leavers
--   custody_overrides                         a manager ended someone's custody without them (append-only)
--   asset_cases                               repairs and problems
--   early_access_requests, platform_admins    the product owner's console; not customer data
--   assets.warranty_until
--
-- Clients read under RLS and write only through the RPCs of the following 20270102 migrations.
--
-- Locks. Desk functions extend the order of 20261214000001_handovers.sql:
--   asset (NO KEY UPDATE) → handover → organization (KEY SHARE) → loan, link, case.
-- NO KEY UPDATE excludes submit_handover, respond_to_handover and every other Desk function, but lets
-- cancel_handover, which holds the handover, write its history row about the asset.
-- The organization row is taken before the loan because writing history references it, and because
-- membership changes lock the organization first and then cancel the member's open loans.
--
-- Custody outside the organization: the asset is 'assigned' WITHOUT an asset_assignments row and the
-- loan (status 'out', contact_id set) is the record. Everything that asks "which member holds it"
-- (member_holds_assets, reports, account deletion, the app) reads open assignments and therefore
-- finds nobody, which is right: no member holds it. submit_handover refuses it (not 'available', no
-- holder), and the asset triggers refuse any other way out of 'assigned'.

create extension if not exists btree_gist with schema extensions;

-- ══ Assets ════════════════════════════════════════════════════════════════════
alter table public.assets add column warranty_until date;
grant insert (warranty_until), update (warranty_until) on public.assets to authenticated;

-- ══ Companies and contacts ════════════════════════════════════════════════════
create table public.companies (
  id                    uuid primary key default gen_random_uuid(),
  organization_id       uuid not null references public.organizations (id) on delete cascade,
  name                  text not null check (length(trim(name)) between 1 and 160),
  kind                  text not null check (kind in ('contractor', 'client', 'supplier')),
  about                 text check (about is null or length(about) <= 2000),
  since                 date,
  archived_at           timestamptz,
  created_by_member_id  uuid not null references public.organization_members (id),
  created_at            timestamptz not null default now(),
  updated_at            timestamptz not null default now()
);
create index companies_org_idx on public.companies (organization_id, lower(name));

create table public.contacts (
  id                    uuid primary key default gen_random_uuid(),
  organization_id       uuid not null references public.organizations (id) on delete cascade,
  company_id            uuid references public.companies (id),
  name                  text not null check (length(trim(name)) between 1 and 120),
  title                 text check (title is null or length(title) <= 120),
  email                 text check (email is null or (length(email) <= 254 and email ~ '^[^@\s]+@[^@\s]+\.[^@\s]+$')),
  phone                 text check (phone is null or length(phone) <= 40),
  archived_at           timestamptz,   -- set by erase_contact: a former contact, kept for the records
  created_by_member_id  uuid not null references public.organization_members (id),
  created_at            timestamptz not null default now(),
  updated_at            timestamptz not null default now()
);
create index contacts_org_idx on public.contacts (organization_id, lower(name));
create index contacts_company_idx on public.contacts (company_id) where company_id is not null;

create table public.contact_entries (
  id                    uuid primary key default gen_random_uuid(),
  organization_id       uuid not null references public.organizations (id) on delete cascade,
  company_id            uuid references public.companies (id),
  contact_id            uuid references public.contacts (id),
  member_id             uuid references public.organization_members (id),
  kind                  text not null check (kind in ('note', 'message', 'call', 'agreement')),
  title                 text not null check (length(trim(title)) between 1 and 200),
  body                  text check (body is null or length(body) <= 5000),
  valid_until           date,
  happened_at           timestamptz not null default now(),
  created_by_member_id  uuid references public.organization_members (id),
  created_at            timestamptz not null default now(),
  constraint contact_entries_one_subject_ck check (num_nonnulls(company_id, contact_id, member_id) = 1)
);
create index contact_entries_org_idx on public.contact_entries (organization_id, happened_at desc);

-- ══ Custody overrides ═════════════════════════════════════════════════════════
create table public.custody_overrides (
  id                    uuid primary key default gen_random_uuid(),
  organization_id       uuid not null references public.organizations (id) on delete restrict,
  asset_id              uuid not null references public.assets (id) on delete restrict,
  member_id             uuid not null references public.organization_members (id),   -- who had it, and did not sign
  assignment_id         uuid not null unique references public.asset_assignments (id) on delete restrict,
  reason                text not null check (reason in ('left', 'unreachable', 'refused', 'lost', 'other')),
  note                  text not null check (length(trim(note)) between 1 and 1000),
  condition             public.asset_condition,
  created_by_member_id  uuid not null references public.organization_members (id),
  created_at            timestamptz not null default now()
);
create index custody_overrides_org_idx on public.custody_overrides (organization_id, created_at desc);

comment on table public.custody_overrides is
  'A manager ended a member''s custody without them: the holder did not sign. Append-only.';

-- An assignment ends through a handover or, now, through exactly one override. end_handover_id stays
-- null for an override; clients have always had to read it as nullable.
alter table public.asset_assignments
  add column end_override_id uuid unique references public.custody_overrides (id);

do $$
declare
  old_check name;
begin
  select c.conname into old_check
  from pg_catalog.pg_constraint c
  where c.conrelid = 'public.asset_assignments'::regclass and c.contype = 'c'
    and pg_catalog.pg_get_constraintdef(c.oid) like '%end_handover_id%';
  if old_check is not null then
    execute format('alter table public.asset_assignments drop constraint %I', old_check);
  end if;
end;
$$;
alter table public.asset_assignments add constraint asset_assignments_end_ck check (
  num_nonnulls(end_handover_id, end_override_id) = case when ended_at is null then 0 else 1 end);

create or replace function private.asset_assignments_guard()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if tg_op = 'UPDATE'
     and (to_jsonb(new) - array['ended_at', 'end_handover_id', 'end_override_id'])
         = (to_jsonb(old) - array['ended_at', 'end_handover_id', 'end_override_id'])
     and old.ended_at is null and new.ended_at is not null
     and num_nonnulls(new.end_handover_id, new.end_override_id) = 1
     and private.handover_internal() then
    return new;
  end if;
  raise exception 'APPEND_ONLY' using errcode = 'P0001',
    detail = 'An assignment cannot be changed, except to end it through a handover or a recorded take-back.';
end;
$$;

-- ══ Loans ═════════════════════════════════════════════════════════════════════
create table public.loans (
  id                    uuid primary key default gen_random_uuid(),
  organization_id       uuid not null references public.organizations (id) on delete restrict,
  asset_id              uuid not null references public.assets (id) on delete restrict,
  member_id             uuid references public.organization_members (id),
  contact_id            uuid references public.contacts (id),
  status                text not null check (status in ('asked', 'approved', 'ready', 'out', 'back', 'declined', 'cancelled')),
  starts_on             date not null,
  due_on                date not null,
  purpose               text check (purpose is null or length(purpose) <= 500),
  created_by_member_id  uuid not null references public.organization_members (id),
  note                  text check (note is null or length(note) <= 1000),
  out_at                timestamptz,
  back_at               timestamptz,
  condition_out         public.asset_condition,
  condition_back        public.asset_condition,
  -- Staff loans: the handovers that moved the item, or the take-back that ended the loan.
  handover_id           uuid references public.handovers (id),
  return_handover_id    uuid references public.handovers (id),
  custody_override_id   uuid references public.custody_overrides (id),
  created_at            timestamptz not null default now(),
  updated_at            timestamptz not null default now(),
  constraint loans_one_borrower_ck check (num_nonnulls(member_id, contact_id) = 1),
  constraint loans_dates_ck check (due_on >= starts_on),
  constraint loans_out_ck check ((status in ('out', 'back')) = (out_at is not null)),
  constraint loans_back_ck check ((status = 'back') = (back_at is not null)),
  constraint loans_contact_ck check (
    contact_id is null or num_nonnulls(handover_id, return_handover_id, custody_override_id) = 0),
  -- Backs up private.check_loan_conflict, which runs under the asset lock and also knows that a late
  -- loan has no end.
  constraint loans_no_overlap_ex exclude using gist (
    asset_id with =, daterange(starts_on, due_on, '[]') with &&) where (status in ('approved', 'ready', 'out'))
);
create unique index loans_one_out_per_asset_uq on public.loans (asset_id) where status = 'out';
create index loans_org_status_idx on public.loans (organization_id, status);
create index loans_org_updated_idx on public.loans (organization_id, updated_at desc);
create index loans_member_idx on public.loans (member_id) where member_id is not null;

create table public.loan_links (
  id                    uuid primary key default gen_random_uuid(),
  organization_id       uuid not null references public.organizations (id) on delete cascade,
  loan_id               uuid not null references public.loans (id) on delete restrict,
  kind                  text not null check (kind in ('out', 'back')),
  token_hash            text not null unique,   -- sha256 of the token; the token itself is never stored
  created_by_member_id  uuid not null references public.organization_members (id),
  expires_at            timestamptz not null,
  used_at               timestamptz,
  revoked_at            timestamptz,
  created_at            timestamptz not null default now(),
  constraint loan_links_once_ck check (used_at is null or revoked_at is null)
);
-- "A new link ends the previous one."
create unique index loan_links_one_open_uq on public.loan_links (loan_id) where used_at is null and revoked_at is null;

create table public.loan_signatures (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references public.organizations (id) on delete restrict,
  loan_id          uuid not null references public.loans (id) on delete restrict,
  link_id          uuid not null unique references public.loan_links (id) on delete restrict,
  kind             text not null check (kind in ('out', 'back')),
  signed_name      text not null check (length(trim(signed_name)) between 1 and 120),
  -- A PNG data URL. 60 kB of PNG are 81,920 base64 characters and a 22 character prefix.
  signature        text check (signature is null or length(signature) <= 81942),
  condition        public.asset_condition not null,
  note             text check (note is null or length(note) <= 1000),
  signed_at        timestamptz not null default now(),
  unique (loan_id, kind)
);

-- ══ Joiners and leavers ═══════════════════════════════════════════════════════
create table public.journeys (
  id                    uuid primary key default gen_random_uuid(),
  organization_id       uuid not null references public.organizations (id) on delete cascade,
  kind                  text not null check (kind in ('joiner', 'leaver')),
  member_id             uuid references public.organization_members (id),
  person_name           text not null check (length(trim(person_name)) between 1 and 120),
  on_date               date not null,
  place                 text check (place is null or length(place) <= 160),
  meeting_at            timestamptz,
  done_at               timestamptz,
  created_by_member_id  uuid not null references public.organization_members (id),
  created_at            timestamptz not null default now(),
  updated_at            timestamptz not null default now()
);
create index journeys_org_idx on public.journeys (organization_id, on_date);

create table public.journey_items (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references public.organizations (id) on delete cascade,
  journey_id       uuid not null references public.journeys (id) on delete cascade,
  label            text not null check (length(trim(label)) between 1 and 120),
  asset_id         uuid references public.assets (id),
  created_at       timestamptz not null default now(),
  updated_at       timestamptz not null default now()
);
create index journey_items_journey_idx on public.journey_items (journey_id, created_at);
create unique index journey_items_asset_uq on public.journey_items (journey_id, asset_id) where asset_id is not null;

-- ══ Repairs and problems ══════════════════════════════════════════════════════
create table public.asset_cases (
  id                    uuid primary key default gen_random_uuid(),
  organization_id       uuid not null references public.organizations (id) on delete restrict,
  asset_id              uuid not null references public.assets (id) on delete restrict,
  title                 text not null check (length(trim(title)) between 1 and 160),
  story                 text check (story is null or length(story) <= 4000),
  discrepancy_id        uuid unique references public.handover_discrepancies (id),
  condition_before      public.asset_condition,
  condition_after       public.asset_condition,
  status                text not null default 'open' check (status in ('open', 'decided', 'closed')),
  decision              text check (decision in ('repair', 'claim', 'keep', 'replace', 'settled')),
  decision_note         text check (decision_note is null or length(decision_note) <= 1000),
  cost_cents            bigint check (cost_cents is null or cost_cents between 0 and 100000000000),
  currency              text not null default 'EUR' check (currency ~ '^[A-Z]{3}$'),
  supplier_id           uuid references public.companies (id),
  due_on                date,
  opened_by_member_id   uuid not null references public.organization_members (id),
  opened_at             timestamptz not null default now(),
  closed_at             timestamptz,
  updated_at            timestamptz not null default now(),
  constraint asset_cases_decided_ck check (status <> 'decided' or decision is not null),
  constraint asset_cases_closed_ck check ((status = 'closed') = (closed_at is not null))
);
create index asset_cases_org_idx on public.asset_cases (organization_id, status, opened_at desc);
create index asset_cases_asset_idx on public.asset_cases (asset_id);

-- ══ Owner console ═════════════════════════════════════════════════════════════
create table public.early_access_requests (
  id          uuid primary key default gen_random_uuid(),
  name        text not null check (length(trim(name)) between 1 and 120),
  email       text not null check (length(email) <= 254 and email ~ '^[^@\s]+@[^@\s]+\.[^@\s]+$'),
  company     text not null check (length(trim(company)) between 1 and 160),
  hands_over  text[] not null check (cardinality(hands_over) between 1 and 10),
  team_size   text not null check (team_size in ('1-3', '4-10', '11-250', '250+')),
  status      text not null default 'new' check (status in ('new', 'invited', 'joined', 'declined')),
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now()
);
create unique index early_access_requests_email_uq on public.early_access_requests (lower(email));
create index early_access_requests_created_idx on public.early_access_requests (created_at desc);

create table public.platform_admins (
  user_id     uuid primary key references public.profiles (id) on delete cascade,
  created_at  timestamptz not null default now()
);
comment on table public.platform_admins is
  'Who may open the owner console. Rows are added by hand in SQL; no function writes here.';

-- ══ Triggers ══════════════════════════════════════════════════════════════════
-- The audit log is never rewritten, and people outside the organization can ask to be erased
-- (erase_contact). So what identifies them never gets into it: the personal columns, named in the
-- trigger's arguments, are left out, and the entry lists which of them were set or changed.
create function private.audit_personal_row_change()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  old_data jsonb := case when tg_op in ('UPDATE', 'DELETE') then to_jsonb(old) else '{}'::jsonb end;
  new_data jsonb := case when tg_op in ('INSERT', 'UPDATE') then to_jsonb(new) else '{}'::jsonb end;
  row_data jsonb := case when tg_op = 'DELETE' then old_data else new_data end;
  changed  jsonb;
begin
  if tg_op = 'UPDATE' and (old_data - 'updated_at') = (new_data - 'updated_at') then
    return null;
  end if;
  select coalesce(jsonb_agg(k), '[]'::jsonb) into changed from unnest(tg_argv) k
  where nullif(old_data -> k, 'null'::jsonb) is distinct from nullif(new_data -> k, 'null'::jsonb);

  insert into public.audit_logs (organization_id, actor_user_id, action, entity_type, entity_id, before, after)
  values ((row_data ->> 'organization_id')::uuid, (select auth.uid()), lower(tg_op), tg_table_name, (row_data ->> 'id')::uuid,
    case when tg_op <> 'INSERT' then old_data - tg_argv end,
    case when tg_op <> 'DELETE' then (new_data - tg_argv) || jsonb_build_object('personal_fields_changed', changed) end);
  return null;
end;
$$;
revoke all on function private.audit_personal_row_change() from public, anon, authenticated, service_role;

create trigger contacts_audit after insert or update or delete on public.contacts
  for each row execute function private.audit_personal_row_change('name', 'title', 'email', 'phone');
create trigger contact_entries_audit after insert or update or delete on public.contact_entries
  for each row execute function private.audit_personal_row_change('title', 'body');
create trigger loan_signatures_audit after insert or update or delete on public.loan_signatures
  for each row execute function private.audit_personal_row_change('signed_name', 'signature', 'note');

-- Signatures are append-only, except that erase_contact removes the name, the image and the guest's words.
create function private.loan_signatures_guard()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if tg_op = 'UPDATE' and coalesce(current_setting('handover.erasure', true), '') = 'on'
     and (to_jsonb(new) - array['signed_name', 'signature', 'note']) = (to_jsonb(old) - array['signed_name', 'signature', 'note'])
     and new.signature is null and new.note is null and new.signed_name = 'Former contact' then
    return new;
  end if;
  raise exception 'APPEND_ONLY' using errcode = 'P0001', detail = 'A signature cannot be changed or deleted.';
end;
$$;
revoke all on function private.loan_signatures_guard() from public, anon, authenticated, service_role;
create trigger loan_signatures_guard before update or delete on public.loan_signatures
  for each row execute function private.loan_signatures_guard();

do $$
declare
  t text;
begin
  foreach t in array array['companies', 'contacts', 'loans', 'journeys', 'journey_items', 'asset_cases', 'early_access_requests']
  loop
    execute format('create trigger %I before update on public.%I for each row execute function private.set_updated_at()',
                   t || '_set_updated_at', t);
  end loop;
  foreach t in array array['companies', 'loans', 'loan_links', 'journeys', 'journey_items', 'custody_overrides', 'asset_cases',
                           'platform_admins']
  loop
    execute format('create trigger %I after insert or update or delete on public.%I '
                   'for each row execute function private.audit_row_change()', t || '_audit', t);
  end loop;
end;
$$;
create trigger custody_overrides_append_only before update or delete on public.custody_overrides
  for each row execute function private.forbid_mutation();

-- ══ Row-level security ════════════════════════════════════════════════════════
-- Supabase grants ALL on new public tables to the API roles by default: revoke first.
do $$
declare
  t text;
begin
  foreach t in array array['companies', 'contacts', 'contact_entries', 'loans', 'loan_links', 'loan_signatures', 'journeys',
                           'journey_items', 'custody_overrides', 'asset_cases', 'early_access_requests', 'platform_admins']
  loop
    execute format('alter table public.%I enable row level security', t);
    execute format('revoke all on public.%I from public, anon, authenticated, service_role', t);
    execute format('grant select on public.%I to service_role', t);
  end loop;
  -- Managers and above read everything the Desk shows of their own organization.
  foreach t in array array['companies', 'contacts', 'contact_entries', 'loan_links', 'loan_signatures', 'journeys',
                           'journey_items', 'custody_overrides', 'asset_cases']
  loop
    execute format('create policy %I on public.%I for select to authenticated '
                   'using (organization_id in (select private.org_ids_with_role(''{owner,admin,manager}'')))',
                   t || '_select', t);
    if t <> 'loan_links' then
      execute format('grant select on public.%I to authenticated', t);
    end if;
  end loop;
end;
$$;

grant select on public.loans to authenticated;
create policy loans_select on public.loans for select to authenticated
  using (organization_id in (select private.org_ids_with_role('{owner,admin,manager}'))
         or member_id in (select private.my_member_ids()));

-- Everything but the token's hash.
grant select (id, organization_id, loan_id, kind, created_by_member_id, expires_at, used_at, revoked_at, created_at)
  on public.loan_links to authenticated;

-- early_access_requests and platform_admins have no policy: only the owner console's functions read them.

-- ══ Helpers ═══════════════════════════════════════════════════════════════════
-- The caller's membership, which must be owner, admin or manager. An unknown organization, another
-- tenant's and a missing role all answer the same.
create function private.desk_manager(org_id uuid)
returns public.organization_members
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  me public.organization_members := private.current_member(org_id);
begin
  if (select auth.uid()) is null or me.id is null or not private.is_manager(me.role) then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners, admins and managers can use Handover Desk.';
  end if;
  return me;
end;
$$;

create function private.org_today(org_id uuid)
returns date
language sql
stable
security definer
set search_path = ''
as $$
  select (now() at time zone o.timezone)::date from public.organizations o where o.id = org_id;
$$;

create function private.desk_payload(p jsonb)
returns void
language plpgsql
stable
set search_path = ''
as $$
begin
  if p is null or jsonb_typeof(p) <> 'object' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'The payload must be a JSON object.';
  end if;
end;
$$;

-- Trimmed text of one key; blank is null.
create function private.desk_text(p jsonb, p_key text, p_label text, p_max int, p_required boolean default false)
returns text
language plpgsql
stable
set search_path = ''
as $$
declare
  v text;
begin
  if coalesce(jsonb_typeof(p -> p_key), 'null') not in ('null', 'string') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = format('%s must be text.', p_label);
  end if;
  v := nullif(btrim(p ->> p_key, E' \t\r\n'), '');
  if p_required and v is null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = format('%s is missing.', p_label);
  end if;
  if length(v) > p_max then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = format('%s must be at most %s characters.', p_label, p_max);
  end if;
  return v;
end;
$$;

create function private.desk_date(p jsonb, p_key text, p_label text, p_required boolean default false)
returns date
language plpgsql
stable
set search_path = ''
as $$
declare
  v text := nullif(p ->> p_key, '');
  d date;
begin
  if v is null then
    if p_required then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = format('%s is missing.', p_label);
    end if;
    return null;
  end if;
  if v ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' then
    begin
      d := make_date(left(v, 4)::int, substr(v, 6, 2)::int, right(v, 2)::int);
    exception when datetime_field_overflow then
      d := null;
    end;
  end if;
  if d is null or d not between date '1900-01-01' and date '2199-12-31' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = format('%s must be a date written YYYY-MM-DD.', p_label);
  end if;
  return d;
end;
$$;

create function private.desk_time(p jsonb, p_key text, p_label text)
returns timestamptz
language plpgsql
stable
set search_path = ''
as $$
declare
  v text := nullif(p ->> p_key, '');
begin
  if v is null then
    return null;
  end if;
  if v ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}(:[0-9]{2}(\.[0-9]+)?)?(Z|[+-][0-9]{2}:?[0-9]{2})$' then
    begin
      return v::timestamptz;
    exception when datetime_field_overflow or invalid_datetime_format then
      null;   -- reported below
    end;
  end if;
  raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
    detail = format('%s must be a time such as 2027-01-08T10:00:00Z.', p_label);
end;
$$;

-- A UUID, or null when absent or null. Anything else is refused rather than read as "none".
create function private.desk_uuid(p jsonb, p_key text, p_label text, p_required boolean default false)
returns uuid
language plpgsql
stable
set search_path = ''
as $$
declare
  v uuid := private.try_uuid(p ->> p_key);
begin
  if v is null and (p_required or nullif(p ->> p_key, '') is not null) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = format('%s must be a UUID.', p_label);
  end if;
  return v;
end;
$$;

create function private.desk_condition(p jsonb, p_key text, p_required boolean default false)
returns public.asset_condition
language plpgsql
stable
set search_path = ''
as $$
declare
  v text := nullif(p ->> p_key, '');
begin
  if (v is null and p_required) or v <> all (enum_range(null::public.asset_condition)::text[]) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'The condition must be new, good, fair, poor, damaged or unusable.';
  end if;
  return v::public.asset_condition;
end;
$$;

-- Where an item goes when it is back with the office and nobody else has it: something broken is not
-- offered to the next person.
create function private.stock_status(c public.asset_condition)
returns public.asset_status
language sql
immutable
set search_path = ''
as $$
  select case when c in ('damaged', 'unusable') then 'maintenance' else 'available' end::public.asset_status;
$$;

create function private.desk_history(org_id uuid, p_asset_id uuid, p_event text, actor uuid, p_handover_id uuid, details jsonb)
returns void
language sql
security definer
set search_path = ''
as $$
  insert into public.asset_history (organization_id, asset_id, event, actor_member_id, handover_id, details)
  values (org_id, p_asset_id, p_event, actor, p_handover_id, details);
$$;

revoke all on function private.desk_manager(uuid), private.org_today(uuid), private.desk_payload(jsonb),
  private.desk_text(jsonb, text, text, int, boolean), private.desk_date(jsonb, text, text, boolean),
  private.desk_time(jsonb, text, text), private.desk_uuid(jsonb, text, text, boolean),
  private.desk_condition(jsonb, text, boolean), private.stock_status(public.asset_condition),
  private.desk_history(uuid, uuid, text, uuid, uuid, jsonb) from public, anon, authenticated;
