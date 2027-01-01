-- Handover Desk — desk_data(p_organization_id) → DeskData (web/src/desk/types.ts) with snake_case keys.
--
-- One answer with everything the Desk shows, read once and again after a change. What grows for ever
-- is cut off; everything that is open is always complete:
--   loans       every asked, approved, ready and out loan; the 1,000 latest others
--   entries     the 1,000 latest, and every agreement that is still valid
--   journeys    every open one; the 200 latest finished ones
--   cases       every open and decided one; the 300 latest closed ones
--   take_backs  the 500 latest
--   signatures  those of the loans above; the drawn image of the 30 latest only ('signature' is null
--               in the others: read public.loan_signatures by loan_id for one image)
--   items       every asset that is not archived. An archived one appears only if something above
--               refers to it, with status 'retired', so that it has a name but cannot be lent.
--   former_staff  members who are no longer active, so that records can name them
--
-- A plain member gets the same shape with only what is theirs: themselves, their own loans and the
-- items, without who has them (except what the member holds) and without qr_token.

create index asset_cases_org_closed_idx on public.asset_cases (organization_id, closed_at desc) where status = 'closed';

create function private.staff_json(m public.organization_members)
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
  select jsonb_build_object('member_id', m.id, 'name', p.full_name, 'email', p.email, 'role', m.role,
    'title', m.job_title, 'department', (select d.name from public.departments d where d.id = m.department_id))
  from public.profiles p where p.id = m.user_id;
$$;

create function public.desk_data(p_organization_id uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  me       public.organization_members := private.current_member(p_organization_id);
  manager  boolean := private.is_manager(me.role);
  org      public.organizations;
  today    date := private.org_today(p_organization_id);
  result   jsonb;
  part     jsonb;
  loan_ids uuid[];
  used     uuid[];   -- assets named by the records below
  more     uuid[];
begin
  if (select auth.uid()) is null or me.id is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'You are not a member of this organization.';
  end if;
  select o.* into org from public.organizations o where o.id = p_organization_id;
  result := jsonb_build_object(
    'today', today, 'me', private.staff_json(me), 'organization_name', org.name, 'time_zone', org.timezone);

  -- ── Loans ──
  with picked as (
    (select l.* from public.loans l
     where l.organization_id = p_organization_id and l.status in ('asked', 'approved', 'ready', 'out')
       and (manager or l.member_id = me.id))
    union all
    (select l.* from public.loans l
     where l.organization_id = p_organization_id and l.status in ('back', 'declined', 'cancelled')
       and (manager or l.member_id = me.id)
     order by l.updated_at desc limit 1000)
  )
  select coalesce(jsonb_agg(jsonb_build_object(
      'id', l.id, 'asset_id', l.asset_id, 'member_id', l.member_id, 'contact_id', l.contact_id, 'status', l.status,
      'starts_on', l.starts_on, 'due_on', l.due_on, 'purpose', l.purpose, 'created_by_member_id', l.created_by_member_id,
      'note', l.note, 'out_at', l.out_at, 'back_at', l.back_at, 'condition_out', l.condition_out,
      'condition_back', l.condition_back, 'handover_id', l.handover_id, 'created_at', l.created_at)
      order by l.starts_on, l.created_at, l.id), '[]'::jsonb),
    coalesce(array_agg(l.id), '{}'), coalesce(array_agg(distinct l.asset_id), '{}')
  into part, loan_ids, used
  from picked l;
  result := result || jsonb_build_object('loans', part);

  if manager then
    select jsonb_build_object(
      'staff', coalesce(jsonb_agg(private.staff_json(m) order by lower(p.full_name), m.id) filter (where m.status = 'active'), '[]'::jsonb),
      'former_staff', coalesce(jsonb_agg(private.staff_json(m) order by lower(p.full_name), m.id) filter (where m.status <> 'active'), '[]'::jsonb))
    into part
    from public.organization_members m join public.profiles p on p.id = m.user_id
    where m.organization_id = p_organization_id;
    result := result || part;

    result := result || jsonb_build_object(
      'companies', coalesce((
        select jsonb_agg(jsonb_build_object('id', c.id, 'name', c.name, 'kind', c.kind, 'about', c.about, 'since', c.since,
                                            'archived_at', c.archived_at) order by lower(c.name), c.id)
        from public.companies c where c.organization_id = p_organization_id), '[]'::jsonb),
      'contacts', coalesce((
        select jsonb_agg(jsonb_build_object('id', c.id, 'company_id', c.company_id, 'name', c.name, 'title', c.title,
                                            'email', c.email, 'phone', c.phone) order by lower(c.name), c.id)
        from public.contacts c where c.organization_id = p_organization_id), '[]'::jsonb),
      'entries', coalesce((
        select jsonb_agg(jsonb_build_object('id', e.id, 'company_id', e.company_id, 'contact_id', e.contact_id,
                                            'member_id', e.member_id, 'kind', e.kind, 'title', e.title, 'body', e.body,
                                            'valid_until', e.valid_until, 'happened_at', e.happened_at,
                                            'created_by_member_id', e.created_by_member_id) order by e.happened_at desc, e.id)
        from (
          (select x.* from public.contact_entries x where x.organization_id = p_organization_id
           order by x.happened_at desc limit 1000)
          union
          (select x.* from public.contact_entries x where x.organization_id = p_organization_id
             and x.kind = 'agreement' and x.valid_until >= today)
        ) e), '[]'::jsonb),
      'signatures', coalesce((
        select jsonb_agg(jsonb_build_object('id', s.id, 'loan_id', s.loan_id, 'kind', s.kind, 'signed_name', s.signed_name,
                                            'signature', case when s.rank <= 30 then s.signature end,
                                            'condition', s.condition, 'note', s.note, 'signed_at', s.signed_at)
                         order by s.signed_at desc, s.id)
        from (select x.*, row_number() over (order by x.signed_at desc, x.id) as rank
              from public.loan_signatures x where x.loan_id = any (loan_ids)) s), '[]'::jsonb));

    with picked as (
      (select j.* from public.journeys j where j.organization_id = p_organization_id and j.done_at is null)
      union all
      (select j.* from public.journeys j where j.organization_id = p_organization_id and j.done_at is not null
       order by j.done_at desc limit 200)
    )
    select coalesce(jsonb_agg(jsonb_build_object(
        'id', j.id, 'kind', j.kind, 'member_id', j.member_id, 'person_name', j.person_name, 'on_date', j.on_date,
        'place', j.place, 'meeting_at', j.meeting_at, 'done_at', j.done_at, 'kit', coalesce(k.kit, '[]'::jsonb))
        order by j.on_date, j.created_at, j.id), '[]'::jsonb)
    into part
    from picked j
    left join lateral (
      select jsonb_agg(jsonb_build_object('id', i.id, 'label', i.label, 'asset_id', i.asset_id) order by i.created_at, i.id) as kit
      from public.journey_items i where i.journey_id = j.id) k on true;
    result := result || jsonb_build_object('journeys', part);
    select array_agg(distinct i.asset_id) into more from public.journey_items i
    where i.organization_id = p_organization_id and i.asset_id is not null;
    used := used || more;

    with picked as (
      (select c.* from public.asset_cases c where c.organization_id = p_organization_id and c.status <> 'closed')
      union all
      (select c.* from public.asset_cases c where c.organization_id = p_organization_id and c.status = 'closed'
       order by c.closed_at desc limit 300)
    )
    select coalesce(jsonb_agg(jsonb_build_object(
        'id', c.id, 'asset_id', c.asset_id, 'title', c.title, 'story', c.story, 'discrepancy_id', c.discrepancy_id,
        'condition_before', c.condition_before, 'condition_after', c.condition_after, 'status', c.status,
        'decision', c.decision, 'decision_note', c.decision_note, 'cost_cents', c.cost_cents, 'currency', c.currency,
        'supplier_id', c.supplier_id, 'due_on', c.due_on, 'opened_at', c.opened_at, 'closed_at', c.closed_at)
        order by c.opened_at desc, c.id), '[]'::jsonb), array_agg(distinct c.asset_id)
    into part, more
    from picked c;
    result := result || jsonb_build_object('cases', part);
    used := used || more;

    select coalesce(jsonb_agg(jsonb_build_object(
        'id', t.id, 'asset_id', t.asset_id, 'member_id', t.member_id, 'reason', t.reason, 'note', t.note,
        'condition', t.condition, 'created_by_member_id', t.created_by_member_id, 'created_at', t.created_at)
        order by t.created_at desc, t.id), '[]'::jsonb), array_agg(distinct t.asset_id)
    into part, more
    from (select x.* from public.custody_overrides x where x.organization_id = p_organization_id
          order by x.created_at desc limit 500) t;
    result := result || jsonb_build_object('take_backs', part);
    used := used || more;
  else
    result := result || jsonb_build_object('staff', jsonb_build_array(private.staff_json(me)), 'former_staff', '[]'::jsonb,
      'companies', '[]'::jsonb, 'contacts', '[]'::jsonb, 'entries', '[]'::jsonb, 'signatures', '[]'::jsonb,
      'journeys', '[]'::jsonb, 'cases', '[]'::jsonb, 'take_backs', '[]'::jsonb);
  end if;

  -- ── Items ──
  select coalesce(jsonb_agg(
      jsonb_build_object(
        'id', a.id, 'name', a.name, 'tag', a.asset_tag, 'category', a.category,
        'status', case when a.archived_at is null then a.status::text else 'retired' end,
        'condition', a.condition, 'location_name', loc.name,
        'holder_member_id', s.member_id, 'holder_contact_id', g.contact_id, 'held_since', coalesce(s.started_at, g.out_at),
        'warranty_until', a.warranty_until)
      || case when manager then jsonb_build_object('qr_token', a.qr_token) else '{}'::jsonb end
      order by lower(a.name), lower(a.asset_tag), a.id), '[]'::jsonb)
  into part
  from public.assets a
  left join public.locations loc on loc.id = a.location_id
  left join public.asset_assignments s on s.asset_id = a.id and s.ended_at is null and (manager or s.member_id = me.id)
  left join public.loans g on g.asset_id = a.id and g.status = 'out' and g.contact_id is not null and manager
  where a.organization_id = p_organization_id and (a.archived_at is null or a.id = any (used));
  return result || jsonb_build_object('items', part);
end;
$$;

revoke all on function private.staff_json(public.organization_members) from public, anon, authenticated;
revoke all on function public.desk_data(uuid) from public, anon, authenticated, service_role;
grant execute on function public.desk_data(uuid) to authenticated;
