-- Fix: a lapsed subscription (canceled, expired, on hold, paused) or a missing subscription row
-- previously made private.plan_limit return null, which callers treat as "unlimited".
-- An organization without an active or grace-period subscription now gets the free-tier limits.

create or replace function private.plan_limit(org_id uuid, resource text)
returns int
language sql
stable
security definer
set search_path = ''
as $$
  with effective as (
    select coalesce(
      (select s.tier
       from public.subscriptions s
       where s.organization_id = org_id
         and s.status in ('active', 'grace_period')),
      'free'::public.plan_tier
    ) as tier
  )
  select case e.tier
    when 'free'       then case resource when 'assets' then 25   when 'members' then 3   end
    when 'pro'        then case resource when 'assets' then 250  when 'members' then 10  end
    when 'business'   then case resource when 'assets' then 5000 when 'members' then 250 end
    when 'enterprise' then null
  end
  from effective e;
$$;
