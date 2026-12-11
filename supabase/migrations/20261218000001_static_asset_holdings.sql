-- The team-management helpers were written before public.asset_assignments existed (M3) and used
-- dynamic SQL guarded by to_regclass. Now that M3 is part of the schema they are plain SQL, which the
-- linter can check and the planner can optimise.

create or replace function private.member_holds_assets(p_member_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1 from public.asset_assignments a
    where a.member_id = p_member_id and a.ended_at is null
  );
$$;

create or replace function private.assets_held_by_members(p_member_ids uuid[])
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
  select coalesce(jsonb_object_agg(h.member_id, h.n), '{}'::jsonb)
  from (
    select a.member_id, count(*) as n
    from public.asset_assignments a
    where a.member_id = any (p_member_ids) and a.ended_at is null
    group by a.member_id
  ) h;
$$;
