-- Handover — identity and tenancy: profiles, organizations, membership, departments, locations,
-- invitations and subscriptions, with the row-level security that isolates organizations.

-- ── Profiles ──────────────────────────────────────────────────────────────────
create table public.profiles (
  id           uuid primary key references auth.users (id) on delete cascade,
  full_name    text not null check (length(full_name) between 1 and 120),
  email        text not null,
  phone        text check (phone is null or length(phone) <= 32),
  avatar_path  text,
  created_at   timestamptz not null default now(),
  updated_at   timestamptz not null default now()
);

create trigger profiles_set_updated_at before update on public.profiles
  for each row execute function private.set_updated_at();

-- Creates the profile when a user signs up (email or Google) and keeps the email in step.
create function private.handle_auth_user_change()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  display_name text := coalesce(
    nullif(trim(new.raw_user_meta_data ->> 'full_name'), ''),
    nullif(trim(new.raw_user_meta_data ->> 'name'), ''),
    split_part(new.email, '@', 1)
  );
begin
  if tg_op = 'INSERT' then
    insert into public.profiles (id, full_name, email)
    values (new.id, left(display_name, 120), new.email);
  elsif new.email is distinct from old.email then
    update public.profiles set email = new.email where id = new.id;
  end if;
  return new;
end;
$$;

create trigger on_auth_user_created after insert on auth.users
  for each row execute function private.handle_auth_user_change();
create trigger on_auth_user_email_changed after update of email on auth.users
  for each row execute function private.handle_auth_user_change();

-- ── Organizations ─────────────────────────────────────────────────────────────
create table public.organizations (
  id                    uuid primary key default gen_random_uuid(),
  name                  text not null check (length(trim(name)) between 1 and 120),
  logo_path             text,
  timezone              text not null default 'UTC',
  receipt_prefix        text not null default 'HO' check (receipt_prefix ~ '^[A-Z0-9]{1,6}$'),
  next_receipt_seq      bigint not null default 1 check (next_receipt_seq > 0),
  allow_peer_transfers  boolean not null default false,
  require_signature     boolean not null default false,
  pending_expiry_hours  int not null default 72 check (pending_expiry_hours between 1 and 720),
  created_by            uuid not null references public.profiles (id),
  created_at            timestamptz not null default now(),
  updated_at            timestamptz not null default now(),
  archived_at           timestamptz
);

create trigger organizations_set_updated_at before update on public.organizations
  for each row execute function private.set_updated_at();

-- ── Departments ───────────────────────────────────────────────────────────────
create table public.departments (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references public.organizations (id) on delete cascade,
  name             text not null check (length(trim(name)) between 1 and 80),
  created_at       timestamptz not null default now(),
  updated_at       timestamptz not null default now(),
  archived_at      timestamptz
);
create unique index departments_org_name_uq on public.departments (organization_id, lower(name)) where archived_at is null;
create index departments_org_updated_idx on public.departments (organization_id, updated_at);

create trigger departments_set_updated_at before update on public.departments
  for each row execute function private.set_updated_at();

-- ── Members ───────────────────────────────────────────────────────────────────
create table public.organization_members (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references public.organizations (id) on delete cascade,
  user_id          uuid not null references public.profiles (id),
  role             public.member_role not null default 'member',
  status           public.member_status not null default 'active',
  department_id    uuid references public.departments (id) on delete set null,
  job_title        text check (job_title is null or length(job_title) <= 80),
  employee_code    text check (employee_code is null or length(employee_code) <= 40),
  joined_at        timestamptz not null default now(),
  created_at       timestamptz not null default now(),
  updated_at       timestamptz not null default now(),
  unique (organization_id, user_id)
);
create index organization_members_user_active_idx on public.organization_members (user_id) where status = 'active';
create index organization_members_org_updated_idx on public.organization_members (organization_id, updated_at);
create unique index organization_members_one_owner_uq on public.organization_members (organization_id)
  where role = 'owner' and status = 'active';

create trigger organization_members_set_updated_at before update on public.organization_members
  for each row execute function private.set_updated_at();

-- ── Invitations ───────────────────────────────────────────────────────────────
create table public.organization_invitations (
  id                  uuid primary key default gen_random_uuid(),
  organization_id     uuid not null references public.organizations (id) on delete cascade,
  email               text not null check (email ~ '^[^@\s]+@[^@\s]+\.[^@\s]+$'),
  role                public.member_role not null default 'member' check (role <> 'owner'),
  department_id       uuid references public.departments (id) on delete set null,
  token_hash          text not null unique,   -- sha256 of the emailed token; the token itself is never stored
  status              public.invitation_status not null default 'pending',
  invited_by          uuid not null references public.organization_members (id),
  expires_at          timestamptz not null default now() + interval '7 days',
  accepted_member_id  uuid references public.organization_members (id),
  created_at          timestamptz not null default now(),
  updated_at          timestamptz not null default now()
);
create unique index organization_invitations_pending_uq on public.organization_invitations (organization_id, lower(email))
  where status = 'pending';

create trigger organization_invitations_set_updated_at before update on public.organization_invitations
  for each row execute function private.set_updated_at();

-- ── Locations ─────────────────────────────────────────────────────────────────
create table public.locations (
  id               uuid primary key default gen_random_uuid(),
  organization_id  uuid not null references public.organizations (id) on delete cascade,
  name             text not null check (length(trim(name)) between 1 and 80),
  address          text check (address is null or length(address) <= 240),
  created_at       timestamptz not null default now(),
  updated_at       timestamptz not null default now(),
  archived_at      timestamptz
);
create unique index locations_org_name_uq on public.locations (organization_id, lower(name)) where archived_at is null;
create index locations_org_updated_idx on public.locations (organization_id, updated_at);

create trigger locations_set_updated_at before update on public.locations
  for each row execute function private.set_updated_at();

-- ── Subscriptions ─────────────────────────────────────────────────────────────
create table public.subscriptions (
  id                  uuid primary key default gen_random_uuid(),
  organization_id     uuid not null unique references public.organizations (id) on delete cascade,
  tier                public.plan_tier not null default 'free',
  status              public.subscription_status not null default 'active',
  provider            text not null default 'none' check (provider in ('none', 'google_play', 'manual')),
  product_id          text,
  purchase_token      text,   -- never readable by app users (column privileges below)
  purchased_by        uuid references public.profiles (id),
  current_period_end  timestamptz,
  created_at          timestamptz not null default now(),
  updated_at          timestamptz not null default now()
);

create trigger subscriptions_set_updated_at before update on public.subscriptions
  for each row execute function private.set_updated_at();

-- ══ Authorization helpers ═════════════════════════════════════════════════════
-- SECURITY DEFINER so that policies can consult membership without recursing into the
-- organization_members policies. Set-returning so that policies written as
-- `organization_id in (select private.member_org_ids())` evaluate them once per statement.

create function private.member_org_ids()
returns setof uuid
language sql
stable
security definer
set search_path = ''
as $$
  select m.organization_id
  from public.organization_members m
  where m.user_id = (select auth.uid()) and m.status = 'active';
$$;

create function private.org_ids_with_role(roles public.member_role[])
returns setof uuid
language sql
stable
security definer
set search_path = ''
as $$
  select m.organization_id
  from public.organization_members m
  where m.user_id = (select auth.uid()) and m.status = 'active' and m.role = any (roles);
$$;

-- The caller's active membership in an organization, or null.
create function private.current_member(org_id uuid)
returns public.organization_members
language sql
stable
security definer
set search_path = ''
as $$
  select m.*
  from public.organization_members m
  where m.organization_id = org_id and m.user_id = (select auth.uid()) and m.status = 'active';
$$;

-- Users who share at least one organization with the caller (for profile visibility).
create function private.colleague_user_ids()
returns setof uuid
language sql
stable
security definer
set search_path = ''
as $$
  select distinct other.user_id
  from public.organization_members me
  join public.organization_members other on other.organization_id = me.organization_id
  where me.user_id = (select auth.uid()) and me.status = 'active';
$$;

-- Plan limits. null = unlimited. Free-tier numbers are placeholders until pricing is final.
create function private.plan_limit(org_id uuid, resource text)
returns int
language sql
stable
security definer
set search_path = ''
as $$
  select case s.tier
    when 'free'       then case resource when 'assets' then 25   when 'members' then 3   end
    when 'pro'        then case resource when 'assets' then 250  when 'members' then 10  end
    when 'business'   then case resource when 'assets' then 5000 when 'members' then 250 end
    when 'enterprise' then null
  end
  from public.subscriptions s
  where s.organization_id = org_id
    and s.status in ('active', 'grace_period');
$$;

revoke all on all functions in schema private from public;
grant execute on function private.member_org_ids(), private.org_ids_with_role(public.member_role[]),
  private.current_member(uuid), private.colleague_user_ids(), private.plan_limit(uuid, text)
  to authenticated, service_role;

-- ══ Row-level security ════════════════════════════════════════════════════════
-- Default stance: no access. Each table opens exactly what the app needs. State changes that
-- carry business rules (creating organizations, membership changes, invitations) go through
-- SECURITY DEFINER RPC functions added in later migrations, not through table grants.

alter table public.profiles                 enable row level security;
alter table public.organizations            enable row level security;
alter table public.departments              enable row level security;
alter table public.organization_members     enable row level security;
alter table public.organization_invitations enable row level security;
alter table public.locations                enable row level security;
alter table public.subscriptions            enable row level security;

revoke all on public.profiles, public.organizations, public.departments, public.organization_members,
  public.organization_invitations, public.locations, public.subscriptions from anon, authenticated;

-- profiles: read yourself and colleagues; edit only your own contact fields.
grant select on public.profiles to authenticated;
grant update (full_name, phone, avatar_path) on public.profiles to authenticated;

create policy profiles_select on public.profiles for select to authenticated
  using (id = (select auth.uid()) or id in (select private.colleague_user_ids()));
create policy profiles_update_own on public.profiles for update to authenticated
  using (id = (select auth.uid())) with check (id = (select auth.uid()));

-- organizations: members read; owners and admins edit settings. Creation is an RPC.
grant select on public.organizations to authenticated;
grant update (name, logo_path, timezone, receipt_prefix, allow_peer_transfers, require_signature, pending_expiry_hours)
  on public.organizations to authenticated;

create policy organizations_select on public.organizations for select to authenticated
  using (id in (select private.member_org_ids()));
create policy organizations_update on public.organizations for update to authenticated
  using (id in (select private.org_ids_with_role('{owner,admin}')))
  with check (id in (select private.org_ids_with_role('{owner,admin}')));

-- departments: members read; owners and admins manage. Archive instead of delete.
grant select on public.departments to authenticated;
grant insert (organization_id, name) on public.departments to authenticated;
grant update (name, archived_at) on public.departments to authenticated;

create policy departments_select on public.departments for select to authenticated
  using (organization_id in (select private.member_org_ids()));
create policy departments_insert on public.departments for insert to authenticated
  with check (organization_id in (select private.org_ids_with_role('{owner,admin}')));
create policy departments_update on public.departments for update to authenticated
  using (organization_id in (select private.org_ids_with_role('{owner,admin}')))
  with check (organization_id in (select private.org_ids_with_role('{owner,admin}')));

-- locations: members read; managers and above manage. Archive instead of delete.
grant select on public.locations to authenticated;
grant insert (organization_id, name, address) on public.locations to authenticated;
grant update (name, address, archived_at) on public.locations to authenticated;

create policy locations_select on public.locations for select to authenticated
  using (organization_id in (select private.member_org_ids()));
create policy locations_insert on public.locations for insert to authenticated
  with check (organization_id in (select private.org_ids_with_role('{owner,admin,manager}')));
create policy locations_update on public.locations for update to authenticated
  using (organization_id in (select private.org_ids_with_role('{owner,admin,manager}')))
  with check (organization_id in (select private.org_ids_with_role('{owner,admin,manager}')));

-- organization_members: members see their colleagues; all changes go through RPCs.
grant select on public.organization_members to authenticated;

create policy organization_members_select on public.organization_members for select to authenticated
  using (organization_id in (select private.member_org_ids()));

-- organization_invitations: owners and admins see them; created and accepted through RPC / Edge Function.
grant select (id, organization_id, email, role, department_id, status, invited_by, expires_at,
  accepted_member_id, created_at, updated_at) on public.organization_invitations to authenticated;

create policy organization_invitations_select on public.organization_invitations for select to authenticated
  using (organization_id in (select private.org_ids_with_role('{owner,admin}')));

-- subscriptions: members see the plan; only the billing Edge Function (service role) writes.
grant select (id, organization_id, tier, status, provider, product_id, current_period_end, created_at, updated_at)
  on public.subscriptions to authenticated;

create policy subscriptions_select on public.subscriptions for select to authenticated
  using (organization_id in (select private.member_org_ids()));

grant all on public.profiles, public.organizations, public.departments, public.organization_members,
  public.organization_invitations, public.locations, public.subscriptions to service_role;
