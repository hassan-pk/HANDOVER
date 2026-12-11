-- Handover — M1: organization setup and invitations.
--
--   create_organization(p_name, p_timezone, p_department_names) → {organization_id, member_id}
--   create_invitation(p_organization_id, p_email, p_role, p_department_id) → {invitation_id, token, expires_at}
--   invitation_preview(p_token) → {organization_name, role, invited_by_name, email, expires_at}
--   accept_invitation(p_token) → {organization_id, member_id}
--   revoke_invitation(p_invitation_id) → void
--
-- Invitation tokens are returned to the inviter exactly once; only their SHA-256 is stored.
-- Error codes: NOT_AUTHORIZED, VALIDATION_FAILED, ALREADY_MEMBER, PLAN_LIMIT_REACHED,
-- INVITATION_INVALID, INVITATION_EXPIRED, INVITATION_EMAIL_MISMATCH.

-- ── create_organization ───────────────────────────────────────────────────────
create function public.create_organization(
  p_name text,
  p_timezone text default 'UTC',
  p_department_names text[] default '{}'
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller    uuid := auth.uid();
  org_name  text := trim(p_name);
  org_id    uuid;
  member_id uuid;
  dept_names text[];
begin
  if caller is null or not exists (select 1 from public.profiles p where p.id = caller) then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to create an organization.';
  end if;

  if org_name is null or length(org_name) not between 1 and 120 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'Organization name must be between 1 and 120 characters.';
  end if;

  if p_timezone is null or not exists (select 1 from pg_catalog.pg_timezone_names tz where tz.name = p_timezone) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown time zone.';
  end if;

  -- Trim, drop blanks, collapse case-insensitive duplicates (first spelling wins).
  select coalesce(array_agg(d.name order by d.ord), '{}')
  into dept_names
  from (
    select distinct on (lower(trim(u.n))) trim(u.n) as name, u.ord
    from unnest(coalesce(p_department_names, '{}'::text[])) with ordinality as u(n, ord)
    where u.n is not null and trim(u.n) <> ''
    order by lower(trim(u.n)), u.ord
  ) d;

  if exists (select 1 from unnest(dept_names) as n where length(n) > 80) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'Department names must be at most 80 characters.';
  end if;

  insert into public.organizations (name, timezone, created_by)
  values (org_name, p_timezone, caller)
  returning id into org_id;

  insert into public.organization_members (organization_id, user_id, role, status)
  values (org_id, caller, 'owner', 'active')
  returning id into member_id;

  insert into public.subscriptions (organization_id, tier, status)
  values (org_id, 'free', 'active');

  insert into public.departments (organization_id, name)
  select org_id, n from unnest(dept_names) as n;

  insert into public.locations (organization_id, name)
  values (org_id, 'Main office');

  perform private.audit_action(org_id, 'rpc:create_organization', 'organizations', org_id,
    jsonb_build_object('name', org_name, 'timezone', p_timezone, 'departments', to_jsonb(dept_names)));

  return jsonb_build_object('organization_id', org_id, 'member_id', member_id);
end;
$$;

-- ── create_invitation ─────────────────────────────────────────────────────────
create function public.create_invitation(
  p_organization_id uuid,
  p_email text,
  p_role public.member_role default 'member',
  p_department_id uuid default null
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller       uuid := auth.uid();
  inviter      public.organization_members;
  norm_email   text := lower(trim(p_email));
  raw_token    text;
  inv_id       uuid;
  inv_expires  timestamptz := now() + interval '7 days';
  member_limit int;
  used         int;
  revoked_id   uuid;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to invite members.';
  end if;

  inviter := private.current_member(p_organization_id);
  if inviter.id is null or inviter.role not in ('owner', 'admin') then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners and admins can invite members.';
  end if;

  if p_role is null or p_role = 'owner' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Invitations cannot grant the owner role.';
  end if;

  if norm_email is null or norm_email !~ '^[^@\s]+@[^@\s]+\.[^@\s]+$' or length(norm_email) > 254 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Enter a valid email address.';
  end if;

  if p_department_id is not null and not exists (
    select 1 from public.departments d
    where d.id = p_department_id and d.organization_id = p_organization_id and d.archived_at is null
  ) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown department.';
  end if;

  -- Serialize invitation and membership changes per organization so the plan limit holds.
  perform 1 from public.organizations o where o.id = p_organization_id for update;

  if exists (
    select 1
    from public.organization_members m
    join public.profiles p on p.id = m.user_id
    where m.organization_id = p_organization_id and m.status = 'active' and lower(p.email) = norm_email
  ) then
    raise exception 'ALREADY_MEMBER' using errcode = 'P0001', detail = 'This person is already a member.';
  end if;

  -- Pending invitations past their expiry no longer hold a seat.
  update public.organization_invitations i
  set status = 'expired'
  where i.organization_id = p_organization_id and i.status = 'pending' and i.expires_at <= now();

  -- Re-invite: the previous pending invitation for this address is revoked.
  update public.organization_invitations i
  set status = 'revoked'
  where i.organization_id = p_organization_id and i.status = 'pending' and lower(i.email) = norm_email
  returning i.id into revoked_id;

  member_limit := private.plan_limit(p_organization_id, 'members');
  if member_limit is not null then
    select
      (select count(*) from public.organization_members m
       where m.organization_id = p_organization_id and m.status = 'active')
      + (select count(*) from public.organization_invitations i
         where i.organization_id = p_organization_id and i.status = 'pending')
    into used;
    if used >= member_limit then
      raise exception 'PLAN_LIMIT_REACHED' using errcode = 'P0001',
        detail = format('Your plan allows %s members, including pending invitations.', member_limit);
    end if;
  end if;

  raw_token := private.random_token(24);

  insert into public.organization_invitations
    (organization_id, email, role, department_id, token_hash, status, invited_by, expires_at)
  values
    (p_organization_id, norm_email, p_role, p_department_id, private.sha256_hex(raw_token), 'pending', inviter.id, inv_expires)
  returning id into inv_id;

  perform private.audit_action(p_organization_id, 'rpc:create_invitation', 'organization_invitations', inv_id,
    jsonb_build_object('email', norm_email, 'role', p_role, 'department_id', p_department_id,
                       'revoked_invitation_id', revoked_id));

  return jsonb_build_object('invitation_id', inv_id, 'token', raw_token, 'expires_at', inv_expires);
end;
$$;

-- ── invitation_preview ────────────────────────────────────────────────────────
-- Volatile: an expired invitation is reported as INVITATION_EXPIRED. (The raise rolls back any
-- status change, so expiry is derived from expires_at rather than persisted here.)
create function public.invitation_preview(p_token text)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  caller uuid := auth.uid();
  inv    public.organization_invitations;
  result jsonb;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to view this invitation.';
  end if;

  select i.* into inv
  from public.organization_invitations i
  where p_token is not null and i.token_hash = private.sha256_hex(p_token);

  if inv.id is null or inv.status in ('revoked', 'accepted') then
    raise exception 'INVITATION_INVALID' using errcode = 'P0001', detail = 'This invitation is not valid.';
  end if;

  if inv.status = 'expired' or inv.expires_at <= now() then
    raise exception 'INVITATION_EXPIRED' using errcode = 'P0001', detail = 'This invitation has expired.';
  end if;

  select jsonb_build_object(
    'organization_name', o.name,
    'role', inv.role,
    'invited_by_name', p.full_name,
    'email', inv.email,
    'expires_at', inv.expires_at)
  into result
  from public.organizations o
  join public.organization_members m on m.id = inv.invited_by
  join public.profiles p on p.id = m.user_id
  where o.id = inv.organization_id;

  return result;
end;
$$;

-- ── accept_invitation ─────────────────────────────────────────────────────────
create function public.accept_invitation(p_token text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller       uuid := auth.uid();
  caller_email text;
  inv          public.organization_invitations;
  existing     public.organization_members;
  member_id    uuid;
  member_limit int;
  active_count int;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to accept this invitation.';
  end if;

  select i.* into inv
  from public.organization_invitations i
  where p_token is not null and i.token_hash = private.sha256_hex(p_token)
  for update;

  if inv.id is null or inv.status in ('revoked', 'accepted') then
    raise exception 'INVITATION_INVALID' using errcode = 'P0001', detail = 'This invitation is not valid.';
  end if;

  if inv.status = 'expired' or inv.expires_at <= now() then
    -- The raise rolls this update back; it documents intent and is harmless.
    update public.organization_invitations set status = 'expired' where id = inv.id and status = 'pending';
    raise exception 'INVITATION_EXPIRED' using errcode = 'P0001', detail = 'This invitation has expired.';
  end if;

  select u.email into caller_email from auth.users u where u.id = caller;
  if caller_email is null or lower(trim(caller_email)) <> lower(inv.email) then
    raise exception 'INVITATION_EMAIL_MISMATCH' using errcode = 'P0001',
      detail = 'This invitation was sent to a different email address.';
  end if;

  -- Serialize membership changes per organization so the plan limit holds.
  perform 1 from public.organizations o where o.id = inv.organization_id for update;

  select m.* into existing
  from public.organization_members m
  where m.organization_id = inv.organization_id and m.user_id = caller
  for update;

  if existing.id is not null and existing.status = 'active' then
    raise exception 'ALREADY_MEMBER' using errcode = 'P0001', detail = 'You are already a member of this organization.';
  end if;

  member_limit := private.plan_limit(inv.organization_id, 'members');
  if member_limit is not null then
    select count(*) into active_count
    from public.organization_members m
    where m.organization_id = inv.organization_id and m.status = 'active';
    if active_count >= member_limit then
      raise exception 'PLAN_LIMIT_REACHED' using errcode = 'P0001',
        detail = format('This organization''s plan allows %s members.', member_limit);
    end if;
  end if;

  if existing.id is not null then
    update public.organization_members m
    set status = 'active', role = inv.role, department_id = inv.department_id, joined_at = now()
    where m.id = existing.id
    returning m.id into member_id;
  else
    insert into public.organization_members (organization_id, user_id, role, status, department_id)
    values (inv.organization_id, caller, inv.role, 'active', inv.department_id)
    returning id into member_id;
  end if;

  update public.organization_invitations
  set status = 'accepted', accepted_member_id = member_id
  where id = inv.id;

  perform private.audit_action(inv.organization_id, 'rpc:accept_invitation', 'organization_invitations', inv.id,
    jsonb_build_object('member_id', member_id, 'role', inv.role, 'reactivated', existing.id is not null));

  return jsonb_build_object('organization_id', inv.organization_id, 'member_id', member_id);
end;
$$;

-- ── revoke_invitation ─────────────────────────────────────────────────────────
create function public.revoke_invitation(p_invitation_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller uuid := auth.uid();
  inv    public.organization_invitations;
  me     public.organization_members;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to revoke invitations.';
  end if;

  select i.* into inv from public.organization_invitations i where i.id = p_invitation_id for update;
  if inv.id is null then
    raise exception 'INVITATION_INVALID' using errcode = 'P0001', detail = 'Invitation not found.';
  end if;

  me := private.current_member(inv.organization_id);
  if me.id is null or me.role not in ('owner', 'admin') then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners and admins can revoke invitations.';
  end if;

  if inv.status <> 'pending' then
    raise exception 'INVITATION_INVALID' using errcode = 'P0001', detail = 'Only pending invitations can be revoked.';
  end if;

  update public.organization_invitations set status = 'revoked' where id = inv.id;

  perform private.audit_action(inv.organization_id, 'rpc:revoke_invitation', 'organization_invitations', inv.id,
    jsonb_build_object('email', inv.email));
end;
$$;

-- ── Privileges ────────────────────────────────────────────────────────────────
revoke all on function public.create_organization(text, text, text[]) from public, anon;
revoke all on function public.create_invitation(uuid, text, public.member_role, uuid) from public, anon;
revoke all on function public.invitation_preview(text) from public, anon;
revoke all on function public.accept_invitation(text) from public, anon;
revoke all on function public.revoke_invitation(uuid) from public, anon;

grant execute on function public.create_organization(text, text, text[]) to authenticated;
grant execute on function public.create_invitation(uuid, text, public.member_role, uuid) to authenticated;
grant execute on function public.invitation_preview(text) to authenticated;
grant execute on function public.accept_invitation(text) to authenticated;
grant execute on function public.revoke_invitation(uuid) to authenticated;
