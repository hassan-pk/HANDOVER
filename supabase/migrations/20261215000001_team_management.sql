-- Handover — Phase 2: team management.
--
--   update_member(p_member_id, p_role, p_department_id, p_job_title, p_employee_code, p_clear_department) → member row
--   set_member_status(p_member_id, p_status) → member row
--   transfer_ownership(p_organization_id, p_new_owner_member_id) → {organization_id, previous_owner_member_id, new_owner_member_id}
--   leave_organization(p_organization_id) → {organization_id, member_id, organization_archived}
--   archive_department(p_department_id) / restore_department(p_department_id) → department row
--   archive_location(p_location_id) / restore_location(p_location_id) → location row
--   team_overview(p_organization_id) → {members[], counts_by_role, plan}
--
-- Error codes: NOT_AUTHORIZED, VALIDATION_FAILED, PLAN_LIMIT_REACHED, MEMBER_HOLDS_ASSETS, OWNER_MUST_TRANSFER.
-- Members of another organization (or unknown ids) are reported as NOT_AUTHORIZED, so ids never leak
-- across tenants. Membership changes lock the organization row, as the M1 invitation RPCs do, so
-- plan limits and per-organization uniqueness hold under concurrency.

-- ══ Asset holdings ════════════════════════════════════════════════════════════
-- public.asset_assignments arrives with M3 (handovers). Until then nobody holds anything. These
-- helpers look the table up at run time (dynamic SQL, no identifiers interpolated) so this migration
-- does not depend on M3; once M3 is applied they become live without any change here.

-- True when the member currently holds at least one asset (an open assignment).
create function private.member_holds_assets(p_member_id uuid)
returns boolean
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  holds boolean;
begin
  if to_regclass('public.asset_assignments') is null then
    return false;   -- M3 not applied yet.
  end if;
  execute 'select exists (select 1 from public.asset_assignments a where a.member_id = $1 and a.ended_at is null)'
    into holds
    using p_member_id;
  return coalesce(holds, false);
end;
$$;

-- {member_id: open assignment count} for the given members; members holding nothing are absent.
create function private.assets_held_by_members(p_member_ids uuid[])
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  held jsonb;
begin
  if to_regclass('public.asset_assignments') is null then
    return '{}'::jsonb;   -- M3 not applied yet.
  end if;
  execute 'select coalesce(jsonb_object_agg(h.member_id, h.n), ''{}''::jsonb)
           from (select a.member_id, count(*) as n
                 from public.asset_assignments a
                 where a.member_id = any ($1) and a.ended_at is null
                 group by a.member_id) h'
    into held
    using p_member_ids;
  return coalesce(held, '{}'::jsonb);
end;
$$;

-- Shared by transfer_ownership and (later) account deletion: demotes the current owner to admin and
-- promotes the target, in that order, so organization_members_one_owner_uq is never violated.
-- The caller must hold the organization row lock and have validated both members.
create function private.swap_owner(p_organization_id uuid, p_from_member_id uuid, p_to_member_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
  update public.organization_members m set role = 'admin'
  where m.id = p_from_member_id and m.organization_id = p_organization_id and m.role = 'owner';
  if not found then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'The current owner was not found.';
  end if;

  update public.organization_members m set role = 'owner'
  where m.id = p_to_member_id and m.organization_id = p_organization_id and m.status = 'active';
  if not found then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'The new owner must be an active member.';
  end if;
end;
$$;

revoke all on function private.member_holds_assets(uuid), private.assets_held_by_members(uuid[]),
  private.swap_owner(uuid, uuid, uuid) from public, anon, authenticated;
grant execute on function private.member_holds_assets(uuid), private.assets_held_by_members(uuid[]),
  private.swap_owner(uuid, uuid, uuid) to service_role;

-- ── update_member ─────────────────────────────────────────────────────────────
-- Null arguments leave a field unchanged. A blank job title or employee code clears it;
-- p_clear_department clears the department.
create function public.update_member(
  p_member_id uuid,
  p_role public.member_role default null,
  p_department_id uuid default null,
  p_job_title text default null,
  p_employee_code text default null,
  p_clear_department boolean default false
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller     uuid := auth.uid();
  target     public.organization_members;
  me         public.organization_members;
  updated    public.organization_members;
  org_id     uuid;
  new_role   public.member_role;
  new_dept   uuid;
  new_title  text;
  new_code   text;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to manage members.';
  end if;

  select m.organization_id into org_id from public.organization_members m where m.id = p_member_id;
  me := private.current_member(org_id);
  if org_id is null or me.id is null or me.role not in ('owner', 'admin') then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Only owners and admins can edit members.';
  end if;

  -- Serialize membership changes per organization (employee-code uniqueness).
  perform 1 from public.organizations o where o.id = org_id for update;
  select m.* into target from public.organization_members m where m.id = p_member_id for update;

  if target.status = 'removed' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Removed members cannot be edited.';
  end if;

  -- Role.
  new_role := coalesce(p_role, target.role);
  if new_role <> target.role then
    if new_role = 'owner' then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
        detail = 'Use transfer_ownership to make someone the owner.';
    end if;
    if target.id = me.id then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'You cannot change your own role.';
    end if;
    if target.role = 'owner' then
      raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'The owner''s role cannot be changed.';
    end if;
    if me.role = 'admin' and (target.role = 'admin' or new_role = 'admin') then
      raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Only the owner can grant or revoke admin.';
    end if;
  end if;

  -- Department.
  if p_clear_department and p_department_id is not null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'Choose a department or clear it, not both.';
  end if;
  new_dept := case when p_clear_department then null else coalesce(p_department_id, target.department_id) end;
  if p_department_id is not null and not exists (
    select 1 from public.departments d
    where d.id = p_department_id and d.organization_id = org_id and d.archived_at is null
  ) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown department.';
  end if;

  -- Job title and employee code.
  new_title := case when p_job_title is null then target.job_title else nullif(trim(p_job_title), '') end;
  if length(new_title) > 80 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Job title must be at most 80 characters.';
  end if;

  new_code := case when p_employee_code is null then target.employee_code else nullif(trim(p_employee_code), '') end;
  if length(new_code) > 40 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'Employee code must be at most 40 characters.';
  end if;
  if new_code is not null and exists (
    select 1 from public.organization_members m
    where m.organization_id = org_id and m.id <> target.id and m.status = 'active'
      and lower(m.employee_code) = lower(new_code)
  ) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'Another active member already has this employee code.';
  end if;

  update public.organization_members m
  set role = new_role, department_id = new_dept, job_title = new_title, employee_code = new_code
  where m.id = target.id
  returning m.* into updated;

  perform private.audit_action(org_id, 'rpc:update_member', 'organization_members', target.id,
    jsonb_build_object(
      'role', jsonb_build_array(target.role, new_role),
      'department_id', jsonb_build_array(target.department_id, new_dept),
      'job_title', jsonb_build_array(target.job_title, new_title),
      'employee_code', jsonb_build_array(target.employee_code, new_code)));

  return to_jsonb(updated);
end;
$$;

-- ── set_member_status ─────────────────────────────────────────────────────────
-- Setting the status a member already has is a no-op that returns the row.
create function public.set_member_status(p_member_id uuid, p_status public.member_status)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller       uuid := auth.uid();
  target       public.organization_members;
  me           public.organization_members;
  updated      public.organization_members;
  org_id       uuid;
  member_limit int;
  active_count bigint;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to manage members.';
  end if;

  select m.organization_id into org_id from public.organization_members m where m.id = p_member_id;
  me := private.current_member(org_id);
  if org_id is null or me.id is null or me.role not in ('owner', 'admin') then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners and admins can change a member''s status.';
  end if;

  if p_status is null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Choose a status.';
  end if;

  perform 1 from public.organizations o where o.id = org_id for update;
  select m.* into target from public.organization_members m where m.id = p_member_id for update;

  if target.id = me.id then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'You cannot change your own status. Use leave_organization to leave.';
  end if;
  if target.role = 'owner' then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'The owner cannot be suspended or removed.';
  end if;
  if me.role = 'admin' and target.role = 'admin' then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only the owner can change an admin''s status.';
  end if;

  if target.status = p_status then
    return to_jsonb(target);
  end if;

  if p_status in ('suspended', 'removed') then
    if private.member_holds_assets(target.id) then
      raise exception 'MEMBER_HOLDS_ASSETS' using errcode = 'P0001',
        detail = 'This member still holds assets. Record their return or transfer first.';
    end if;
    update public.organization_members m set status = p_status
    where m.id = target.id
    returning m.* into updated;
  else
    -- Reactivation takes a seat.
    member_limit := private.plan_limit(org_id, 'members');
    if member_limit is not null then
      select count(*) into active_count
      from public.organization_members m
      where m.organization_id = org_id and m.status = 'active';
      if active_count >= member_limit then
        raise exception 'PLAN_LIMIT_REACHED' using errcode = 'P0001',
          detail = format('Your plan allows %s active members.', member_limit);
      end if;
    end if;
    if target.employee_code is not null and exists (
      select 1 from public.organization_members m
      where m.organization_id = org_id and m.id <> target.id and m.status = 'active'
        and lower(m.employee_code) = lower(target.employee_code)
    ) then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
        detail = 'Another active member now has this member''s employee code. Change it first.';
    end if;

    update public.organization_members m
    set status = 'active',
        -- A department archived while they were away is dropped.
        department_id = case when exists (
          select 1 from public.departments d where d.id = m.department_id and d.archived_at is null
        ) then m.department_id end,
        joined_at = case when target.status = 'removed' then now() else m.joined_at end
    where m.id = target.id
    returning m.* into updated;
  end if;

  perform private.audit_action(org_id, 'rpc:set_member_status', 'organization_members', target.id,
    jsonb_build_object('from', target.status, 'to', p_status));

  return to_jsonb(updated);
end;
$$;

-- ── transfer_ownership ────────────────────────────────────────────────────────
create function public.transfer_ownership(p_organization_id uuid, p_new_owner_member_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller uuid := auth.uid();
  me     public.organization_members;
  target public.organization_members;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to transfer ownership.';
  end if;

  perform 1 from public.organizations o where o.id = p_organization_id for update;

  me := private.current_member(p_organization_id);
  if me.id is null or me.role <> 'owner' then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Only the owner can transfer ownership.';
  end if;

  select m.* into target
  from public.organization_members m
  where m.id = p_new_owner_member_id and m.organization_id = p_organization_id
  for update;

  if target.id is null or target.status <> 'active' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'The new owner must be an active member.';
  end if;
  if target.id = me.id then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'You are already the owner.';
  end if;

  perform private.swap_owner(p_organization_id, me.id, target.id);

  perform private.audit_action(p_organization_id, 'rpc:transfer_ownership', 'organizations', p_organization_id,
    jsonb_build_object('previous_owner_member_id', me.id, 'new_owner_member_id', target.id,
                       'new_owner_previous_role', target.role));

  return jsonb_build_object('organization_id', p_organization_id,
    'previous_owner_member_id', me.id, 'new_owner_member_id', target.id);
end;
$$;

-- ── leave_organization ────────────────────────────────────────────────────────
-- The owner must transfer ownership first, unless nobody else is active: then the organization is
-- archived, its pending invitations revoked, and the owner removed.
create function public.leave_organization(p_organization_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller        uuid := auth.uid();
  me            public.organization_members;
  others_active bigint;
  archive_org   boolean := false;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to leave an organization.';
  end if;

  perform 1 from public.organizations o where o.id = p_organization_id for update;

  me := private.current_member(p_organization_id);
  if me.id is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'You are not a member of this organization.';
  end if;

  if me.role = 'owner' then
    select count(*) into others_active
    from public.organization_members m
    where m.organization_id = p_organization_id and m.status = 'active' and m.id <> me.id;
    if others_active > 0 then
      raise exception 'OWNER_MUST_TRANSFER' using errcode = 'P0001',
        detail = 'Transfer ownership to another member before leaving.';
    end if;
    archive_org := true;
  end if;

  if private.member_holds_assets(me.id) then
    raise exception 'MEMBER_HOLDS_ASSETS' using errcode = 'P0001',
      detail = 'You still hold assets. Return or transfer them before leaving.';
  end if;

  update public.organization_members m set status = 'removed' where m.id = me.id;

  if archive_org then
    update public.organization_invitations i set status = 'revoked'
    where i.organization_id = p_organization_id and i.status = 'pending';
    update public.organizations o set archived_at = now()
    where o.id = p_organization_id and o.archived_at is null;
  end if;

  perform private.audit_action(p_organization_id, 'rpc:leave_organization', 'organization_members', me.id,
    jsonb_build_object('role', me.role, 'organization_archived', archive_org));

  return jsonb_build_object('organization_id', p_organization_id, 'member_id', me.id,
    'organization_archived', archive_org);
end;
$$;

-- ── archive_department / restore_department ───────────────────────────────────
-- Archiving clears the department from active and suspended members and from pending invitations.
-- Both are idempotent: archiving an archived department (or restoring an active one) returns the row.
create function public.archive_department(p_department_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller              uuid := auth.uid();
  dept                public.departments;
  me                  public.organization_members;
  members_cleared     bigint;
  invitations_cleared bigint;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to manage departments.';
  end if;

  select d.* into dept from public.departments d where d.id = p_department_id;
  me := private.current_member(dept.organization_id);
  if dept.id is null or me.id is null or me.role not in ('owner', 'admin') then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners and admins can manage departments.';
  end if;

  perform 1 from public.organizations o where o.id = dept.organization_id for update;
  select d.* into dept from public.departments d where d.id = p_department_id for update;

  if dept.archived_at is not null then
    return to_jsonb(dept);
  end if;

  update public.organization_members m set department_id = null
  where m.department_id = dept.id and m.status in ('active', 'suspended');
  get diagnostics members_cleared = row_count;

  update public.organization_invitations i set department_id = null
  where i.department_id = dept.id and i.status = 'pending';
  get diagnostics invitations_cleared = row_count;

  update public.departments d set archived_at = now() where d.id = dept.id
  returning d.* into dept;

  perform private.audit_action(dept.organization_id, 'rpc:archive_department', 'departments', dept.id,
    jsonb_build_object('name', dept.name, 'members_cleared', members_cleared,
                       'invitations_cleared', invitations_cleared));

  return to_jsonb(dept);
end;
$$;

create function public.restore_department(p_department_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller uuid := auth.uid();
  dept   public.departments;
  me     public.organization_members;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to manage departments.';
  end if;

  select d.* into dept from public.departments d where d.id = p_department_id;
  me := private.current_member(dept.organization_id);
  if dept.id is null or me.id is null or me.role not in ('owner', 'admin') then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners and admins can manage departments.';
  end if;

  perform 1 from public.organizations o where o.id = dept.organization_id for update;
  select d.* into dept from public.departments d where d.id = p_department_id for update;

  if dept.archived_at is null then
    return to_jsonb(dept);
  end if;

  if exists (
    select 1 from public.departments d
    where d.organization_id = dept.organization_id and d.archived_at is null and lower(d.name) = lower(dept.name)
  ) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'An active department already has this name. Rename one of them first.';
  end if;

  update public.departments d set archived_at = null where d.id = dept.id
  returning d.* into dept;

  perform private.audit_action(dept.organization_id, 'rpc:restore_department', 'departments', dept.id,
    jsonb_build_object('name', dept.name));

  return to_jsonb(dept);
end;
$$;

-- ── archive_location / restore_location ───────────────────────────────────────
create function public.archive_location(p_location_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller uuid := auth.uid();
  loc    public.locations;
  me     public.organization_members;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to manage locations.';
  end if;

  select l.* into loc from public.locations l where l.id = p_location_id for update;
  me := private.current_member(loc.organization_id);
  if loc.id is null or me.id is null or me.role not in ('owner', 'admin', 'manager') then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners, admins and managers can manage locations.';
  end if;

  if loc.archived_at is not null then
    return to_jsonb(loc);
  end if;

  update public.locations l set archived_at = now() where l.id = loc.id
  returning l.* into loc;

  perform private.audit_action(loc.organization_id, 'rpc:archive_location', 'locations', loc.id,
    jsonb_build_object('name', loc.name));

  return to_jsonb(loc);
end;
$$;

create function public.restore_location(p_location_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller uuid := auth.uid();
  loc    public.locations;
  me     public.organization_members;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to manage locations.';
  end if;

  select l.* into loc from public.locations l where l.id = p_location_id;
  me := private.current_member(loc.organization_id);
  if loc.id is null or me.id is null or me.role not in ('owner', 'admin', 'manager') then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners, admins and managers can manage locations.';
  end if;

  -- Serialize with other restores so the name check holds.
  perform 1 from public.organizations o where o.id = loc.organization_id for update;
  select l.* into loc from public.locations l where l.id = p_location_id for update;

  if loc.archived_at is null then
    return to_jsonb(loc);
  end if;

  if exists (
    select 1 from public.locations l
    where l.organization_id = loc.organization_id and l.archived_at is null and lower(l.name) = lower(loc.name)
  ) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'An active location already has this name. Rename one of them first.';
  end if;

  update public.locations l set archived_at = null where l.id = loc.id
  returning l.* into loc;

  perform private.audit_action(loc.organization_id, 'rpc:restore_location', 'locations', loc.id,
    jsonb_build_object('name', loc.name));

  return to_jsonb(loc);
end;
$$;

-- ── team_overview ─────────────────────────────────────────────────────────────
-- Read-only (not audited). Any active member may call it. Privacy: email addresses of other people
-- are returned only to owners, admins and managers; a plain member sees their own email and null
-- for everyone else.
create function public.team_overview(p_organization_id uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  caller      uuid := auth.uid();
  me          public.organization_members;
  show_emails boolean;
  held        jsonb;
  members     jsonb;
  by_role     jsonb;
  plan        jsonb;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to view the team.';
  end if;

  me := private.current_member(p_organization_id);
  if me.id is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'You are not a member of this organization.';
  end if;
  show_emails := me.role in ('owner', 'admin', 'manager');

  held := private.assets_held_by_members(array(
    select m.id from public.organization_members m where m.organization_id = p_organization_id));

  select coalesce(jsonb_agg(jsonb_build_object(
      'member_id', m.id,
      'user_id', m.user_id,
      'full_name', p.full_name,
      'email', case when show_emails or m.id = me.id then p.email end,
      'avatar_path', p.avatar_path,
      'role', m.role,
      'status', m.status,
      'department_id', m.department_id,
      'department_name', d.name,
      'job_title', m.job_title,
      'employee_code', m.employee_code,
      'joined_at', m.joined_at,
      'assets_held', coalesce((held ->> m.id::text)::int, 0))
    order by m.status, lower(p.full_name), m.id), '[]'::jsonb)
  into members
  from public.organization_members m
  join public.profiles p on p.id = m.user_id
  left join public.departments d on d.id = m.department_id
  where m.organization_id = p_organization_id;

  select jsonb_build_object(
      'owner',   count(*) filter (where m.role = 'owner'),
      'admin',   count(*) filter (where m.role = 'admin'),
      'manager', count(*) filter (where m.role = 'manager'),
      'member',  count(*) filter (where m.role = 'member'))
  into by_role
  from public.organization_members m
  where m.organization_id = p_organization_id and m.status = 'active';

  select jsonb_build_object(
      'members_active', (select count(*) from public.organization_members m
                         where m.organization_id = p_organization_id and m.status = 'active'),
      'members_limit', private.plan_limit(p_organization_id, 'members'),
      'invitations_pending', (select count(*) from public.organization_invitations i
                              where i.organization_id = p_organization_id and i.status = 'pending'
                                and i.expires_at > now()))
  into plan;

  return jsonb_build_object('organization_id', p_organization_id, 'members', members,
    'counts_by_role', by_role, 'plan', plan);
end;
$$;

-- ── Privileges ────────────────────────────────────────────────────────────────
revoke all on function public.update_member(uuid, public.member_role, uuid, text, text, boolean) from public, anon;
revoke all on function public.set_member_status(uuid, public.member_status) from public, anon;
revoke all on function public.transfer_ownership(uuid, uuid) from public, anon;
revoke all on function public.leave_organization(uuid) from public, anon;
revoke all on function public.archive_department(uuid) from public, anon;
revoke all on function public.restore_department(uuid) from public, anon;
revoke all on function public.archive_location(uuid) from public, anon;
revoke all on function public.restore_location(uuid) from public, anon;
revoke all on function public.team_overview(uuid) from public, anon;

grant execute on function public.update_member(uuid, public.member_role, uuid, text, text, boolean) to authenticated;
grant execute on function public.set_member_status(uuid, public.member_status) to authenticated;
grant execute on function public.transfer_ownership(uuid, uuid) to authenticated;
grant execute on function public.leave_organization(uuid) to authenticated;
grant execute on function public.archive_department(uuid) to authenticated;
grant execute on function public.restore_department(uuid) to authenticated;
grant execute on function public.archive_location(uuid) to authenticated;
grant execute on function public.restore_location(uuid) to authenticated;
grant execute on function public.team_overview(uuid) to authenticated;
