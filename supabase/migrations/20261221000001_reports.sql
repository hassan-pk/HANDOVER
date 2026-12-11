-- Handover — Phase 2 reports and Phase 3 analytics (read-only).
--
--   report_assets(p_organization_id, p_filters)       → table (CSV-ready)   manager+
--   report_members(p_organization_id, p_filters)      → table (CSV-ready)   manager+
--   report_departments(p_organization_id, p_filters)  → table (CSV-ready)   manager+
--   report_handovers(p_organization_id, p_filters)    → table (CSV-ready)   manager+
--   open_discrepancies(p_organization_id)             → table (CSV-ready)   manager+
--   analytics_overview(p_organization_id, p_from, p_to, p_bucket) → jsonb   manager+
--   my_activity(p_organization_id, p_limit)           → table               any active member (SECURITY INVOKER)
--
-- Error codes: NOT_AUTHORIZED, VALIDATION_FAILED. Nothing here writes, so nothing is audited.
--
-- Visibility. Owners, admins and managers can read every row of their organization's ledger under
-- RLS (handovers, acknowledgements, discrepancies, assignments, history), so the manager reports run
-- as SECURITY DEFINER and are filtered to the one organization the caller manages: they return
-- exactly what RLS would. my_activity is for every member and therefore runs as SECURITY INVOKER: the
-- table policies themselves apply (a member sees only handovers they are party to, and only
-- handover-linked history of those handovers), on top of its own "mine only" filter.
--
-- Dates. Filter dates are calendar dates in the organization's time zone; a range is inclusive of
-- both days and becomes the half-open instant range [from 00:00, to + 1 day 00:00) in that zone.
--
-- When a handover "happened" (its finalisation time), used by the date ranges and time series:
--   completed → completed_at   rejected → the receiver's acknowledgement time
--   cancelled → cancelled_at   expired  → expires_at      pending → not finalised
--
-- resolve_discrepancy (M3) is unchanged: it records the resolution once, manager+, and audits it,
-- which is all the discrepancy workflow needs. open_discrepancies adds the manager work queue.
-- Known, documented gaps (not changed here): resolving writes no asset_history event and sends no
-- notification to the reporter; the audit log is the record of who resolved what and when.

-- ══ Indexes ═══════════════════════════════════════════════════════════════════
-- Every report is scoped to one organization; these let the planner read only that organization's
-- rows (and only the date window) instead of scanning whole tables.

-- report_handovers, report_departments and report_members (handovers sent) filter by
-- organization and initiation time; analytics_overview bounds its scan by created_at < range end.
create index if not exists handovers_org_created_idx on public.handovers (organization_id, created_at);

-- Completed handovers per organization by completion time: report_assets (last handover, moves in
-- range), report_members (received), analytics (series, confirm times, idle assets).
create index if not exists handovers_org_completed_idx on public.handovers (organization_id, completed_at)
  where status = 'completed';

-- Current holders per organization. M3 only indexes assignments by asset and by member, so "every
-- open assignment of this organization" (report_assets, report_members, report_departments,
-- utilisation) had no index at all.
create index if not exists asset_assignments_org_active_idx on public.asset_assignments (organization_id, member_id)
  where ended_at is null;

-- Discrepancies per organization by report time: report_members (discrepancies reported in range)
-- and open_discrepancies (oldest first).
create index if not exists handover_discrepancies_org_created_idx
  on public.handover_discrepancies (organization_id, created_at);

-- History by actor: my_activity (events I caused) and report_members (last activity).
create index if not exists asset_history_actor_idx on public.asset_history (actor_member_id, occurred_at desc)
  where actor_member_id is not null;

-- ══ Helpers ═══════════════════════════════════════════════════════════════════

-- Normalised report filters. from_ts / to_ts are never null: an open end is -infinity / infinity, so
-- range predicates stay plain, index-friendly comparisons.
create type private.report_filter as (
  from_ts          timestamptz,   -- inclusive
  to_ts            timestamptz,   -- exclusive
  department_id    uuid,
  location_id      uuid,
  category         text,
  status           text,
  handover_type    text,
  include_archived boolean,
  tz               text
);

-- The caller's active membership, which must be owner, admin or manager; else NOT_AUTHORIZED.
create function private.require_report_access(p_organization_id uuid)
returns public.organization_members
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  me public.organization_members := private.current_member(p_organization_id);
begin
  if auth.uid() is null or me.id is null or not private.is_manager(me.role) then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners, admins and managers can view reports.';
  end if;
  return me;
end;
$$;

-- A 'YYYY-MM-DD' JSON string → date; JSON null or absent → null; anything else → VALIDATION_FAILED.
create function private.report_date(p_value jsonb, p_key text)
returns date
language plpgsql
immutable
set search_path = ''
as $$
begin
  if p_value is null or jsonb_typeof(p_value) = 'null' then
    return null;
  end if;
  if jsonb_typeof(p_value) <> 'string' or (p_value #>> '{}') !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = format('Filter "%s" must be a date written YYYY-MM-DD.', p_key);
  end if;
  begin
    return (p_value #>> '{}')::date;
  exception when datetime_field_overflow or invalid_datetime_format then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = format('Filter "%s" is not a valid date.', p_key);
  end;
end;
$$;

-- Validates p_filters for one report. p_allowed lists the keys the report supports; p_status_values
-- the values its "status" key accepts. Unknown keys are rejected, never ignored, so a mistyped
-- filter cannot silently widen a report.
create function private.report_filter(
  p_organization_id uuid,
  p_filters jsonb,
  p_allowed text[],
  p_status_values text[]
)
returns private.report_filter
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  filters  jsonb := coalesce(nullif(p_filters, 'null'::jsonb), '{}'::jsonb);
  f        private.report_filter;
  bad_key  text;
  v_from   date;
  v_to     date;
  v_text   text;
begin
  if jsonb_typeof(filters) <> 'object' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'p_filters must be a JSON object.';
  end if;

  select k into bad_key from jsonb_object_keys(filters) k where k <> all (p_allowed) order by k limit 1;
  if bad_key is not null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = format('Filter "%s" is not supported by this report. Supported: %s.', bad_key,
                      array_to_string(p_allowed, ', '));
  end if;

  select o.timezone into f.tz from public.organizations o where o.id = p_organization_id;

  v_from := private.report_date(filters -> 'from', 'from');
  v_to   := private.report_date(filters -> 'to', 'to');
  if v_from is not null and v_to is not null and v_from > v_to then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = '"from" must not be after "to".';
  end if;
  f.from_ts := coalesce(v_from::timestamp at time zone f.tz, '-infinity'::timestamptz);
  f.to_ts   := coalesce((v_to + 1)::timestamp at time zone f.tz, 'infinity'::timestamptz);

  if jsonb_typeof(filters -> 'department_id') is distinct from 'null' and filters ? 'department_id' then
    f.department_id := private.try_uuid(case when jsonb_typeof(filters -> 'department_id') = 'string'
                                             then filters ->> 'department_id' end);
    if f.department_id is null or not exists (
      select 1 from public.departments d where d.id = f.department_id and d.organization_id = p_organization_id) then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown department.';
    end if;
  end if;

  if jsonb_typeof(filters -> 'location_id') is distinct from 'null' and filters ? 'location_id' then
    f.location_id := private.try_uuid(case when jsonb_typeof(filters -> 'location_id') = 'string'
                                           then filters ->> 'location_id' end);
    if f.location_id is null or not exists (
      select 1 from public.locations l where l.id = f.location_id and l.organization_id = p_organization_id) then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown location.';
    end if;
  end if;

  if jsonb_typeof(filters -> 'category') is distinct from 'null' and filters ? 'category' then
    v_text := case when jsonb_typeof(filters -> 'category') = 'string' then nullif(trim(filters ->> 'category'), '') end;
    if v_text is null or length(v_text) > 60 then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'category must be text of 1-60 characters.';
    end if;
    f.category := lower(v_text);
  end if;

  if jsonb_typeof(filters -> 'status') is distinct from 'null' and filters ? 'status' then
    v_text := case when jsonb_typeof(filters -> 'status') = 'string' then filters ->> 'status' end;
    if v_text is null or v_text <> all (p_status_values) then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
        detail = format('status must be one of: %s.', array_to_string(p_status_values, ', '));
    end if;
    f.status := v_text;
  end if;

  if jsonb_typeof(filters -> 'type') is distinct from 'null' and filters ? 'type' then
    v_text := case when jsonb_typeof(filters -> 'type') = 'string' then filters ->> 'type' end;
    if v_text is null or v_text <> all (enum_range(null::public.handover_type)::text[]) then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'type must be issue, transfer or return.';
    end if;
    f.handover_type := v_text;
  end if;

  f.include_archived := false;
  if jsonb_typeof(filters -> 'include_archived') is distinct from 'null' and filters ? 'include_archived' then
    if jsonb_typeof(filters -> 'include_archived') <> 'boolean' then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'include_archived must be true or false.';
    end if;
    f.include_archived := (filters -> 'include_archived')::boolean;
  end if;

  return f;
end;
$$;

-- First day of the day/week/month bucket that contains p_ts, in time zone p_tz. Weeks start on
-- Monday (ISO). Pure: tested directly.
create function private.analytics_bucket_start(p_ts timestamptz, p_tz text, p_bucket text)
returns date
language sql
immutable
set search_path = ''
as $$
  select date_trunc(p_bucket, p_ts at time zone p_tz)::date;
$$;

-- Every bucket start from the bucket containing p_from to the bucket containing p_to. Pure.
create function private.analytics_buckets(p_from date, p_to date, p_bucket text)
returns setof date
language sql
immutable
set search_path = ''
as $$
  select g::date
  from generate_series(date_trunc(p_bucket, p_from::timestamp), date_trunc(p_bucket, p_to::timestamp),
                       ('1 ' || p_bucket)::interval) g;
$$;

-- {median, p90} of durations in minutes (linear interpolation, like percentile_cont), rounded to
-- 2 decimals; nulls when there are none. Pure.
create function private.duration_percentiles(p_minutes double precision[])
returns numeric[]
language sql
immutable
set search_path = ''
as $$
  select array[round(q[1]::numeric, 2), round(q[2]::numeric, 2)]
  from (
    select percentile_cont(array[0.5, 0.9]) within group (order by m) as q
    from unnest(p_minutes) m
    where m is not null
  ) x;
$$;

-- Assets (not archived, not retired or lost) whose custody last changed — or that were created, if
-- they never moved — more than p_days before p_as_of.
create function private.idle_asset_count(p_organization_id uuid, p_as_of timestamptz, p_days int)
returns int
language sql
stable
security definer
set search_path = ''
as $$
  select count(*)::int
  from public.assets a
  left join (
    select h.asset_id, max(h.completed_at) as last_moved_at
    from public.handovers h
    where h.organization_id = p_organization_id and h.status = 'completed'
    group by h.asset_id
  ) mv on mv.asset_id = a.id
  where a.organization_id = p_organization_id
    and a.archived_at is null
    and a.status not in ('retired', 'lost')
    and coalesce(mv.last_moved_at, a.created_at) < p_as_of - make_interval(days => p_days);
$$;

revoke all on function private.require_report_access(uuid), private.report_date(jsonb, text),
  private.report_filter(uuid, jsonb, text[], text[]), private.analytics_bucket_start(timestamptz, text, text),
  private.analytics_buckets(date, date, text), private.duration_percentiles(double precision[]),
  private.idle_asset_count(uuid, timestamptz, int) from public, anon, authenticated;
grant execute on function private.require_report_access(uuid), private.report_date(jsonb, text),
  private.report_filter(uuid, jsonb, text[], text[]), private.analytics_bucket_start(timestamptz, text, text),
  private.analytics_buckets(date, date, text), private.duration_percentiles(double precision[]),
  private.idle_asset_count(uuid, timestamptz, int) to service_role;

-- ══ report_assets ═════════════════════════════════════════════════════════════
-- One row per asset with its current holder and movement. Filters: department_id (the asset's own
-- department), location_id, category, status (asset status), include_archived; from/to scope
-- handovers_in_range only (they never hide an asset).
create function public.report_assets(p_organization_id uuid, p_filters jsonb default '{}')
returns table (
  asset_id                  uuid,
  asset_tag                 text,
  name                      text,
  category                  text,
  brand                     text,
  model                     text,
  serial_number             text,
  condition                 public.asset_condition,
  status                    public.asset_status,
  location_id               uuid,
  location                  text,
  department_id             uuid,
  department                text,
  holder_member_id          uuid,
  holder_name               text,
  holder_department         text,
  held_since                timestamptz,
  days_with_current_holder  int,
  last_handover_at          timestamptz,
  handovers_in_range        int,
  open_discrepancies        int,
  created_at                timestamptz,
  archived_at               timestamptz
)
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  f private.report_filter;
begin
  perform private.require_report_access(p_organization_id);
  f := private.report_filter(p_organization_id, p_filters,
         array['from', 'to', 'department_id', 'location_id', 'category', 'status', 'include_archived'],
         enum_range(null::public.asset_status)::text[]);

  return query
    with moves as (
      select h.asset_id as id,
             max(h.completed_at) as last_at,
             count(*) filter (where h.completed_at >= f.from_ts and h.completed_at < f.to_ts) as in_range
      from public.handovers h
      where h.organization_id = p_organization_id and h.status = 'completed'
      group by h.asset_id
    ), disc as (
      select h.asset_id as id, count(*) as n
      from public.handover_discrepancies d
      join public.handovers h on h.id = d.handover_id
      where d.organization_id = p_organization_id and d.resolved_at is null
      group by h.asset_id
    )
    select a.id, a.asset_tag, a.name, a.category, a.brand, a.model, a.serial_number, a.condition, a.status,
           a.location_id, l.name, a.department_id, d.name,
           s.member_id, p.full_name, hd.name, s.started_at,
           floor(extract(epoch from now() - s.started_at) / 86400)::int,
           mv.last_at, coalesce(mv.in_range, 0)::int, coalesce(ds.n, 0)::int,
           a.created_at, a.archived_at
    from public.assets a
    left join public.locations l on l.id = a.location_id
    left join public.departments d on d.id = a.department_id
    left join public.asset_assignments s on s.asset_id = a.id and s.ended_at is null
    left join public.organization_members hm on hm.id = s.member_id
    left join public.profiles p on p.id = hm.user_id
    left join public.departments hd on hd.id = hm.department_id
    left join moves mv on mv.id = a.id
    left join disc ds on ds.id = a.id
    where a.organization_id = p_organization_id
      and (f.include_archived or a.archived_at is null)
      and (f.department_id is null or a.department_id = f.department_id)
      and (f.location_id is null or a.location_id = f.location_id)
      and (f.category is null or lower(a.category) = f.category)
      and (f.status is null or a.status::text = f.status)
    order by lower(a.asset_tag), a.id;
end;
$$;

-- ══ report_members ════════════════════════════════════════════════════════════
-- One row per member (every status unless filtered). from/to scope handovers_sent (initiated),
-- handovers_received (completed), rejected_count (rejected by them) and discrepancies_reported;
-- assets_held, pending_actions and last_activity_at are as of now.
create function public.report_members(p_organization_id uuid, p_filters jsonb default '{}')
returns table (
  member_id               uuid,
  full_name               text,
  email                   text,
  role                    public.member_role,
  status                  public.member_status,
  department_id           uuid,
  department              text,
  job_title               text,
  employee_code           text,
  assets_held             int,
  handovers_sent          int,
  handovers_received      int,
  pending_actions         int,
  rejected_count          int,
  discrepancies_reported  int,
  last_activity_at        timestamptz
)
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  f private.report_filter;
begin
  perform private.require_report_access(p_organization_id);
  f := private.report_filter(p_organization_id, p_filters, array['from', 'to', 'department_id', 'status'],
         enum_range(null::public.member_status)::text[]);

  return query
    with sent as (
      select h.sender_member_id as id, count(*) as n
      from public.handovers h
      where h.organization_id = p_organization_id and h.created_at >= f.from_ts and h.created_at < f.to_ts
      group by h.sender_member_id
    ), received as (
      select h.receiver_member_id as id,
             count(*) filter (where h.status = 'completed'
                                and h.completed_at >= f.from_ts and h.completed_at < f.to_ts) as completed,
             count(*) filter (where h.status = 'pending' and h.expires_at > now()) as pending,
             count(*) filter (where h.status = 'rejected'
                                and k.acknowledged_at >= f.from_ts and k.acknowledged_at < f.to_ts) as rejected
      from public.handovers h
      left join public.handover_acknowledgements k on k.handover_id = h.id and k.party = 'receiver'
      where h.organization_id = p_organization_id and h.receiver_member_id is not null
      group by h.receiver_member_id
    ), held as (
      select s.member_id as id, count(*) as n
      from public.asset_assignments s
      where s.organization_id = p_organization_id and s.ended_at is null
      group by s.member_id
    ), reported as (
      select d.reported_by as id, count(*) as n
      from public.handover_discrepancies d
      where d.organization_id = p_organization_id and d.created_at >= f.from_ts and d.created_at < f.to_ts
      group by d.reported_by
    ), activity as (
      select e.actor_member_id as id, max(e.occurred_at) as last_at
      from public.asset_history e
      where e.organization_id = p_organization_id and e.actor_member_id is not null
      group by e.actor_member_id
    )
    select m.id, p.full_name, p.email, m.role, m.status, m.department_id, d.name, m.job_title, m.employee_code,
           coalesce(hd.n, 0)::int, coalesce(st.n, 0)::int, coalesce(rc.completed, 0)::int,
           coalesce(rc.pending, 0)::int, coalesce(rc.rejected, 0)::int, coalesce(rp.n, 0)::int, ac.last_at
    from public.organization_members m
    join public.profiles p on p.id = m.user_id
    left join public.departments d on d.id = m.department_id
    left join held hd on hd.id = m.id
    left join sent st on st.id = m.id
    left join received rc on rc.id = m.id
    left join reported rp on rp.id = m.id
    left join activity ac on ac.id = m.id
    where m.organization_id = p_organization_id
      and (f.department_id is null or m.department_id = f.department_id)
      and (f.status is null or m.status::text = f.status)
    order by m.status, lower(p.full_name), m.id;
end;
$$;

-- ══ report_departments ════════════════════════════════════════════════════════
-- One row per non-archived department (or the one named by department_id, archived or not), plus a
-- row with department_id null for members without a department (omitted when filtering). A handover
-- or discrepancy belongs to every department its sender or receiver is in now (once per department).
create function public.report_departments(p_organization_id uuid, p_filters jsonb default '{}')
returns table (
  department_id       uuid,
  department          text,
  archived_at         timestamptz,
  members             int,
  assets_held         int,
  handovers_in_range  int,
  open_discrepancies  int
)
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  f    private.report_filter;
  v_none constant uuid := '00000000-0000-0000-0000-000000000000'::uuid;
begin
  perform private.require_report_access(p_organization_id);
  f := private.report_filter(p_organization_id, p_filters, array['from', 'to', 'department_id'], '{}'::text[]);

  return query
    with depts as (
      select d.id, d.name, d.archived_at
      from public.departments d
      where d.organization_id = p_organization_id
        and (case when f.department_id is null then d.archived_at is null else d.id = f.department_id end)
      union all
      select null::uuid, null::text, null::timestamptz where f.department_id is null
    ), mem as (
      select m.id, coalesce(m.department_id, v_none) as dept, m.status
      from public.organization_members m
      where m.organization_id = p_organization_id
    ), member_counts as (
      select mem.dept, count(*) filter (where mem.status = 'active') as n
      from mem group by mem.dept
    ), held as (
      select mem.dept, count(*) as n
      from public.asset_assignments s
      join mem on mem.id = s.member_id
      where s.organization_id = p_organization_id and s.ended_at is null
      group by mem.dept
    ), ho_dept as (   -- (handover, department) pairs; union removes a pair seen from both parties
      select h.id, h.created_at, mem.dept
      from public.handovers h join mem on mem.id = h.sender_member_id
      where h.organization_id = p_organization_id
      union
      select h.id, h.created_at, mem.dept
      from public.handovers h join mem on mem.id = h.receiver_member_id
      where h.organization_id = p_organization_id
    ), ho_counts as (
      select x.dept, count(*) as n
      from ho_dept x
      where x.created_at >= f.from_ts and x.created_at < f.to_ts
      group by x.dept
    ), disc_counts as (
      select x.dept, count(*) as n
      from public.handover_discrepancies dd
      join ho_dept x on x.id = dd.handover_id
      where dd.organization_id = p_organization_id and dd.resolved_at is null
      group by x.dept
    )
    select dp.id, dp.name, dp.archived_at,
           coalesce(mc.n, 0)::int, coalesce(hc.n, 0)::int, coalesce(oc.n, 0)::int, coalesce(dc.n, 0)::int
    from depts dp
    left join member_counts mc on mc.dept = coalesce(dp.id, v_none)
    left join held hc on hc.dept = coalesce(dp.id, v_none)
    left join ho_counts oc on oc.dept = coalesce(dp.id, v_none)
    left join disc_counts dc on dc.dept = coalesce(dp.id, v_none)
    order by dp.id is null, lower(dp.name), dp.id;
end;
$$;

-- ══ report_handovers ══════════════════════════════════════════════════════════
-- Handovers initiated (created_at) in the range, newest first. Filters: department_id (sender's or
-- receiver's current department), location_id (the handover's location), category (the asset's),
-- status (handover status), type.
create function public.report_handovers(p_organization_id uuid, p_filters jsonb default '{}')
returns table (
  handover_id                  uuid,
  receipt_number               text,
  type                         public.handover_type,
  status                       public.handover_status,
  asset_id                     uuid,
  asset_tag                    text,
  asset_name                   text,
  asset_category               text,
  sender_member_id             uuid,
  sender_name                  text,
  receiver_member_id           uuid,
  receiver_name                text,
  location_id                  uuid,
  location                     text,
  initiated_at                 timestamptz,
  completed_at                 timestamptz,
  finalized_at                 timestamptz,
  duration_to_confirm_minutes  numeric,
  receiver_decision            public.ack_decision,
  discrepancy_count            int,
  open_discrepancy_count       int
)
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  f private.report_filter;
begin
  perform private.require_report_access(p_organization_id);
  f := private.report_filter(p_organization_id, p_filters,
         array['from', 'to', 'department_id', 'location_id', 'category', 'status', 'type'],
         enum_range(null::public.handover_status)::text[]);

  return query
    with disc as (
      select d.handover_id as id, count(*) as n, count(*) filter (where d.resolved_at is null) as open_n
      from public.handover_discrepancies d
      where d.organization_id = p_organization_id
      group by d.handover_id
    )
    select h.id, h.receipt_number, h.type, h.status, h.asset_id, a.asset_tag, a.name, a.category,
           h.sender_member_id, sp.full_name, h.receiver_member_id,
           coalesce(rp.full_name, h.external_recipient ->> 'name'),
           h.location_id, l.name, h.created_at, h.completed_at,
           case h.status
             when 'completed' then h.completed_at
             when 'cancelled' then h.cancelled_at
             when 'expired' then h.expires_at
             when 'rejected' then k.acknowledged_at
           end,
           case when h.status = 'completed'
                then round(extract(epoch from h.completed_at - h.created_at) / 60, 2) end,
           k.decision, coalesce(ds.n, 0)::int, coalesce(ds.open_n, 0)::int
    from public.handovers h
    join public.assets a on a.id = h.asset_id
    join public.organization_members sm on sm.id = h.sender_member_id
    join public.profiles sp on sp.id = sm.user_id
    left join public.organization_members rm on rm.id = h.receiver_member_id
    left join public.profiles rp on rp.id = rm.user_id
    left join public.locations l on l.id = h.location_id
    left join public.handover_acknowledgements k on k.handover_id = h.id and k.party = 'receiver'
    left join disc ds on ds.id = h.id
    where h.organization_id = p_organization_id
      and h.created_at >= f.from_ts and h.created_at < f.to_ts
      and (f.department_id is null or sm.department_id = f.department_id or rm.department_id = f.department_id)
      and (f.location_id is null or h.location_id = f.location_id)
      and (f.category is null or lower(a.category) = f.category)
      and (f.status is null or h.status::text = f.status)
      and (f.handover_type is null or h.type::text = f.handover_type)
    order by h.created_at desc, h.id;
end;
$$;

-- ══ open_discrepancies ════════════════════════════════════════════════════════
-- The manager work queue: every unresolved discrepancy of the organization, oldest first, with the
-- handover, asset and people involved. Resolve with resolve_discrepancy (M3).
create function public.open_discrepancies(p_organization_id uuid)
returns table (
  discrepancy_id         uuid,
  type                   public.discrepancy_type,
  description            text,
  reported_at            timestamptz,
  age_days               int,
  reported_by_member_id  uuid,
  reported_by_name       text,
  accessory_name         text,
  photo_path             text,
  handover_id            uuid,
  handover_type          public.handover_type,
  handover_status        public.handover_status,
  receipt_number         text,
  asset_id               uuid,
  asset_tag              text,
  asset_name             text,
  sender_member_id       uuid,
  sender_name            text,
  receiver_member_id     uuid,
  receiver_name          text
)
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
  perform private.require_report_access(p_organization_id);

  return query
    select d.id, d.type, d.description, d.created_at,
           floor(extract(epoch from now() - d.created_at) / 86400)::int,
           d.reported_by, rbp.full_name, acc.name, ph.storage_path,
           h.id, h.type, h.status, h.receipt_number, a.id, a.asset_tag, a.name,
           h.sender_member_id, sp.full_name, h.receiver_member_id,
           coalesce(rp.full_name, h.external_recipient ->> 'name')
    from public.handover_discrepancies d
    join public.handovers h on h.id = d.handover_id
    join public.assets a on a.id = h.asset_id
    join public.organization_members rbm on rbm.id = d.reported_by
    join public.profiles rbp on rbp.id = rbm.user_id
    join public.organization_members sm on sm.id = h.sender_member_id
    join public.profiles sp on sp.id = sm.user_id
    left join public.organization_members rm on rm.id = h.receiver_member_id
    left join public.profiles rp on rp.id = rm.user_id
    left join public.handover_accessories acc on acc.id = d.accessory_id
    left join public.handover_photos ph on ph.id = d.photo_id
    where d.organization_id = p_organization_id and d.resolved_at is null
    order by d.created_at, d.id;
end;
$$;

-- ══ analytics_overview ════════════════════════════════════════════════════════
-- Handover outcomes per day/week/month bucket (organization time zone) between p_from and p_to
-- (inclusive, at most 366 days), plus rates and point-in-time asset figures. Each handover counts once,
-- in the bucket of its finalisation time. The first and last buckets may start before p_from or end
-- after p_to; only events inside [p_from, p_to] are counted.
create function public.analytics_overview(
  p_organization_id uuid,
  p_from date,
  p_to date,
  p_bucket text default 'week'
)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_bucket   text := lower(trim(coalesce(p_bucket, '')));
  v_tz       text;
  v_from_ts  timestamptz;
  v_to_ts    timestamptz;
  v_series   jsonb;
  v_stats    jsonb;
  v_top      jsonb;
  v_pct      numeric[];
  v_util     numeric;
begin
  perform private.require_report_access(p_organization_id);

  if p_from is null or p_to is null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'p_from and p_to are required.';
  end if;
  if p_from > p_to then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'p_from must not be after p_to.';
  end if;
  if p_to - p_from > 365 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'The range can be at most 366 days.';
  end if;
  if v_bucket not in ('day', 'week', 'month') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'p_bucket must be day, week or month.';
  end if;

  select o.timezone into v_tz from public.organizations o where o.id = p_organization_id;
  v_from_ts := p_from::timestamp at time zone v_tz;
  v_to_ts   := (p_to + 1)::timestamp at time zone v_tz;

  -- One pass over the organization's finalised handovers of the window (a handover is finalised
  -- after it is created, so created_at < range end bounds the scan through handovers_org_created_idx).
  -- The facts CTE is referenced several times and therefore materialised once.
  with facts as (
    select x.type, x.status, x.category, x.finalized_at, x.minutes, x.has_disc
    from (
      select h.type, h.status, a.category,
             case h.status
               when 'completed' then h.completed_at
               when 'cancelled' then h.cancelled_at
               when 'expired' then h.expires_at
               when 'rejected' then k.acknowledged_at
             end as finalized_at,
             case when h.status = 'completed'
                  then extract(epoch from h.completed_at - h.created_at)::double precision / 60 end as minutes,
             dd.handover_id is not null as has_disc
      from public.handovers h
      join public.assets a on a.id = h.asset_id
      left join public.handover_acknowledgements k on k.handover_id = h.id and k.party = 'receiver'
      left join (select distinct d.handover_id from public.handover_discrepancies d
                 where d.organization_id = p_organization_id) dd on dd.handover_id = h.id
      where h.organization_id = p_organization_id
        and h.status <> 'pending'
        and h.created_at < v_to_ts
    ) x
    where x.finalized_at >= v_from_ts and x.finalized_at < v_to_ts
  ), per_bucket as (
    select private.analytics_bucket_start(t.finalized_at, v_tz, v_bucket) as bucket_start,
           count(*) filter (where t.status = 'completed' and t.type = 'issue') as issued,
           count(*) filter (where t.status = 'completed' and t.type = 'transfer') as transferred,
           count(*) filter (where t.status = 'completed' and t.type = 'return') as returned,
           count(*) filter (where t.status = 'rejected') as rejected,
           count(*) filter (where t.status = 'cancelled') as cancelled,
           count(*) filter (where t.status = 'expired') as expired
    from facts t
    group by 1
  ), top_categories as (
    select t.category, count(*) as n
    from facts t
    where t.status = 'completed'
    group by t.category
    order by count(*) desc, t.category
    limit 5
  )
  select
    (select coalesce(jsonb_agg(jsonb_build_object(
              'bucket_start', b.bucket_start,
              'issued',      coalesce(c.issued, 0),
              'transferred', coalesce(c.transferred, 0),
              'returned',    coalesce(c.returned, 0),
              'rejected',    coalesce(c.rejected, 0),
              'cancelled',   coalesce(c.cancelled, 0),
              'expired',     coalesce(c.expired, 0)) order by b.bucket_start), '[]'::jsonb)
     from private.analytics_buckets(p_from, p_to, v_bucket) as b(bucket_start)
     left join per_bucket c on c.bucket_start = b.bucket_start),
    (select private.duration_percentiles(array_agg(t.minutes)) from facts t where t.status = 'completed'),
    (select jsonb_build_object(
              'completed', count(*) filter (where t.status = 'completed'),
              'rejected',  count(*) filter (where t.status = 'rejected'),
              'cancelled', count(*) filter (where t.status = 'cancelled'),
              'expired',   count(*) filter (where t.status = 'expired'),
              'completed_with_discrepancies', count(*) filter (where t.status = 'completed' and t.has_disc),
              'rejection_rate', round(count(*) filter (where t.status = 'rejected')::numeric
                                      / nullif(count(*) filter (where t.status in ('completed', 'rejected')), 0), 4),
              'discrepancy_rate', round(count(*) filter (where t.status = 'completed' and t.has_disc)::numeric
                                        / nullif(count(*) filter (where t.status = 'completed'), 0), 4))
     from facts t),
    (select coalesce(jsonb_agg(jsonb_build_object('category', c.category, 'handovers', c.n)
                               order by c.n desc, c.category), '[]'::jsonb)
     from top_categories c)
  into v_series, v_pct, v_stats, v_top;

  select round(count(*) filter (where a.status = 'assigned')::numeric / nullif(count(*), 0), 4)
  into v_util
  from public.assets a
  where a.organization_id = p_organization_id and a.archived_at is null and a.status <> 'retired';

  return jsonb_build_object(
    'organization_id', p_organization_id,
    'from', p_from,
    'to', p_to,
    'bucket', v_bucket,
    'timezone', v_tz,
    'series', v_series,
    'totals', v_stats - array['rejection_rate', 'discrepancy_rate'],
    'median_time_to_confirm_minutes', v_pct[1],
    'p90_time_to_confirm_minutes', v_pct[2],
    'rejection_rate', v_stats -> 'rejection_rate',
    'discrepancy_rate', v_stats -> 'discrepancy_rate',
    'top_categories_by_movement', v_top,
    'assets_idle_over_90_days', private.idle_asset_count(p_organization_id, now(), 90),
    'utilisation_rate', v_util);
end;
$$;

-- ══ my_activity ═══════════════════════════════════════════════════════════════
-- The caller's Activity tab, newest first: the lifecycle events of handovers they are party to
-- (requested, completed, returned, rejected, cancelled, expired), the lifecycle events they caused on
-- other handovers (a manager cancelling someone else's handover) and the non-handover events they
-- caused (asset created, edited, archived, ...). The asset side effects of a handover (status_changed,
-- updated with the same handover_id) are left out: the lifecycle event already says it.
-- SECURITY INVOKER: the asset_history, handovers, assets and profiles policies all apply.
create function public.my_activity(p_organization_id uuid, p_limit int default 50)
returns table (
  event_id                uuid,
  occurred_at             timestamptz,
  event                   text,
  asset_id                uuid,
  asset_tag               text,
  asset_name              text,
  actor_member_id         uuid,
  actor_name              text,
  handover_id             uuid,
  handover_type           public.handover_type,
  handover_status         public.handover_status,
  receipt_number          text,
  my_role                 text,
  counterparty_member_id  uuid,
  counterparty_name       text,
  details                 jsonb
)
language plpgsql
stable
set search_path = ''
as $$
declare
  me public.organization_members := private.current_member(p_organization_id);
begin
  if auth.uid() is null or me.id is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'You are not a member of this organization.';
  end if;
  if p_limit is null or p_limit not between 1 and 200 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'p_limit must be between 1 and 200.';
  end if;

  return query
    with mine as (
      select h.id from public.handovers h
      where h.organization_id = p_organization_id and h.sender_member_id = me.id
      union
      select h.id from public.handovers h
      where h.organization_id = p_organization_id and h.receiver_member_id = me.id
    ), ev_ids as (
      select e.id from public.asset_history e
      where e.organization_id = p_organization_id and e.actor_member_id = me.id
        and (e.handover_id is null
             or e.event in ('handover_requested', 'handover_completed', 'returned', 'handover_rejected',
                            'handover_cancelled', 'handover_expired'))
      union
      select e.id from public.asset_history e
      where e.organization_id = p_organization_id
        and e.handover_id in (select mine.id from mine)
        and e.event in ('handover_requested', 'handover_completed', 'returned', 'handover_rejected',
                        'handover_cancelled', 'handover_expired')
    )
    select ev.id, ev.occurred_at, ev.event, ev.asset_id, a.asset_tag, a.name, ev.actor_member_id, ap.full_name,
           ev.handover_id, h.type, h.status, h.receipt_number,
           case when h.sender_member_id = me.id then 'sender'
                when h.receiver_member_id = me.id then 'receiver' end,
           case when h.sender_member_id = me.id then h.receiver_member_id
                when h.receiver_member_id = me.id then h.sender_member_id end,
           case when h.sender_member_id = me.id then coalesce(rp.full_name, h.external_recipient ->> 'name')
                when h.receiver_member_id = me.id then sp.full_name end,
           ev.details
    from ev_ids
    join public.asset_history ev on ev.id = ev_ids.id
    join public.assets a on a.id = ev.asset_id
    left join public.organization_members am on am.id = ev.actor_member_id
    left join public.profiles ap on ap.id = am.user_id
    left join public.handovers h on h.id = ev.handover_id
    left join public.organization_members sm on sm.id = h.sender_member_id
    left join public.profiles sp on sp.id = sm.user_id
    left join public.organization_members rm on rm.id = h.receiver_member_id
    left join public.profiles rp on rp.id = rm.user_id
    order by ev.occurred_at desc, ev.id
    limit p_limit;
end;
$$;

-- ══ Privileges ════════════════════════════════════════════════════════════════
revoke all on function public.report_assets(uuid, jsonb) from public, anon;
revoke all on function public.report_members(uuid, jsonb) from public, anon;
revoke all on function public.report_departments(uuid, jsonb) from public, anon;
revoke all on function public.report_handovers(uuid, jsonb) from public, anon;
revoke all on function public.open_discrepancies(uuid) from public, anon;
revoke all on function public.analytics_overview(uuid, date, date, text) from public, anon;
revoke all on function public.my_activity(uuid, int) from public, anon;

grant execute on function public.report_assets(uuid, jsonb) to authenticated;
grant execute on function public.report_members(uuid, jsonb) to authenticated;
grant execute on function public.report_departments(uuid, jsonb) to authenticated;
grant execute on function public.report_handovers(uuid, jsonb) to authenticated;
grant execute on function public.open_discrepancies(uuid) to authenticated;
grant execute on function public.analytics_overview(uuid, date, date, text) to authenticated;
grant execute on function public.my_activity(uuid, int) to authenticated;
