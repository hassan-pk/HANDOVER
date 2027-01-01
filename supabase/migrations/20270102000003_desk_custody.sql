-- Handover Desk — ending custody without the holder, joiners and leavers, repairs and problems.
--
--   take_back_asset(p_asset_id, p) → id of the record          manager+
--   save_journey(p) → id / save_journey_item(p) → id / remove_journey_item(p_id) / finish_journey(p_id)   manager+
--   open_case(p) → id / decide_case(p_case_id, p) / close_case(p_case_id, p_condition)                    manager+
--
-- Error codes: NOT_AUTHORIZED, VALIDATION_FAILED, ASSET_NOT_FOUND, ASSET_NOT_AVAILABLE, LOAN_STATE,
-- MEMBER_HOLDS_ASSETS.

-- ══ take_back_asset ═══════════════════════════════════════════════════════════
-- p: {reason, note, condition?}, a note is required. In one transaction: cancels a pending handover of the asset, writes
-- the append-only record, ends the assignment, ends a staff loan, and puts the asset in stock —
-- 'lost' when the reason is lost, 'maintenance' when its condition is damaged or unusable.
--
-- History: status_changed (every member, as always) and 'taken_back'. The second names the former
-- holder, so it carries the handover that gave them the asset and is therefore visible to managers
-- and to that handover's parties only, by the existing asset_history policy. Older app versions
-- show an unknown event by its name ("Taken back"). The note stays out of it: managers read it in
-- custody_overrides.
create function public.take_back_asset(p_asset_id uuid, p jsonb)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  me         public.organization_members;
  asset      public.assets;
  s          public.asset_assignments;
  h          public.handovers;
  v_reason   text;
  v_note     text;
  v_cond     public.asset_condition;
  v_cancel   text;
  v_status   public.asset_status;
  v_id       uuid;
  recipient  uuid;
  actor_name text;
begin
  select a.* into asset from public.assets a where a.id = p_asset_id;
  me := private.desk_manager(asset.organization_id);
  perform private.desk_payload(p);
  v_reason := p ->> 'reason';
  if v_reason is null or v_reason not in ('left', 'unreachable', 'refused', 'lost', 'other') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Choose why you take the item back without the holder.';
  end if;
  v_note := private.desk_text(p, 'note', 'A note about what happened', 1000, true);
  v_cond := private.desk_condition(p, 'condition');

  select a.* into asset from public.assets a where a.id = p_asset_id for no key update;
  select x.* into s from public.asset_assignments x where x.asset_id = asset.id and x.ended_at is null;
  if s.id is null then
    if exists (select 1 from public.loans l where l.asset_id = asset.id and l.status = 'out') then
      raise exception 'LOAN_STATE' using errcode = 'P0001',
        detail = 'This item is lent outside your organization. Check in the loan instead.';
    end if;
    raise exception 'ASSET_NOT_AVAILABLE' using errcode = 'P0001', detail = 'Nobody has this item, so there is nothing to take back.';
  end if;
  -- A manager does not clear their own name while someone else could witness the return.
  if s.member_id = me.id and exists (
    select 1 from public.organization_members m
    where m.organization_id = me.organization_id and m.id <> me.id and m.status = 'active' and private.is_manager(m.role)) then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'You have this item yourself. Return it in the app, or ask another manager to take it back.';
  end if;

  perform private.expire_handovers(asset.id);
  select x.* into h from public.handovers x where x.asset_id = asset.id and x.status = 'pending' for update;
  perform 1 from public.organizations o where o.id = me.organization_id for key share;
  actor_name := coalesce(private.member_name(me.id), 'A manager');

  -- ── A handover that waits for an answer can no longer happen ──
  if h.id is not null then
    v_cancel := format('%s recorded that %s no longer has this item, so it cannot be handed over.',
                       actor_name, coalesce(private.member_name(s.member_id), 'the holder'));
    perform set_config('handover.internal', 'on', true);
    update public.handovers set status = 'cancelled', cancelled_at = now(), cancel_reason = left(v_cancel, 500)
    where id = h.id returning * into h;
    perform set_config('handover.internal', 'off', true);
    perform private.record_history(h, 'handover_cancelled', me.id, jsonb_build_object('reason', h.cancel_reason));
    -- The holder gets one message for everything, below.
    for recipient in
      select m.id from public.organization_members m
      where m.id in (h.sender_member_id, h.receiver_member_id) and m.id not in (s.member_id, me.id) and m.status = 'active'
    loop
      perform private.notify(h.organization_id, recipient, 'handover_cancelled', 'Handover cancelled',
        format('The handover of %s was cancelled. %s', asset.name, v_cancel),
        jsonb_build_object('handover_id', h.id, 'asset_id', h.asset_id));
    end loop;
    perform private.audit_action(h.organization_id, 'rpc:cancel_handover', 'handovers', h.id,
      jsonb_build_object('reason', h.cancel_reason));
  end if;

  -- ── Record, then end custody ──
  insert into public.custody_overrides (organization_id, asset_id, member_id, assignment_id, reason, note, condition,
    created_by_member_id)
  values (asset.organization_id, asset.id, s.member_id, s.id, v_reason, v_note, v_cond, me.id)
  returning id into v_id;

  v_status := case when v_reason = 'lost' then 'lost'::public.asset_status else private.stock_status(v_cond) end;
  perform set_config('handover.internal', 'on', true);
  update public.asset_assignments set ended_at = greatest(now(), s.started_at), end_override_id = v_id where id = s.id;
  update public.assets set status = v_status, condition = coalesce(v_cond, condition) where id = asset.id;
  perform set_config('handover.internal', 'off', true);

  update public.loans
  set status = 'back', back_at = now(), condition_back = v_cond, custody_override_id = v_id
  where asset_id = asset.id and status = 'out';

  perform private.desk_history(asset.organization_id, asset.id, 'taken_back', me.id, s.start_handover_id,
    jsonb_build_object('custody_override_id', v_id, 'member_id', s.member_id, 'reason', v_reason,
                       'holder_signed', false, 'condition', v_cond));
  if s.member_id <> me.id and exists (
    select 1 from public.organization_members m where m.id = s.member_id and m.status = 'active') then
    perform private.notify(asset.organization_id, s.member_id, 'custody_ended',
      case when v_reason = 'lost' then 'Recorded as lost' else 'Taken back' end,
      format(case when v_reason = 'lost' then '%s recorded %s (%s) as lost. The record says that you did not sign.'
                  else '%s recorded that %s (%s) is no longer with you. The record says that you did not sign.' end,
             actor_name, asset.name, asset.asset_tag),
      jsonb_build_object('asset_id', asset.id));
  end if;
  perform private.audit_action(asset.organization_id, 'rpc:take_back_asset', 'custody_overrides', v_id,
    jsonb_build_object('asset_id', asset.id, 'member_id', s.member_id, 'reason', v_reason,
                       'asset_status', v_status, 'cancelled_handover_id', h.id));
  return v_id;
end;
$$;

comment on column public.notifications.type is
  'handover_request | return_request | handover_completed | handover_rejected | handover_cancelled | '
  'handover_expired | receipt_ready | custody_ended';

-- ══ Joiners and leavers ═══════════════════════════════════════════════════════
create function public.save_journey(p jsonb)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  me     public.organization_members;
  j      public.journeys;
  v_id   uuid;
  v_kind text;
begin
  perform private.desk_payload(p);
  me := private.desk_manager(private.try_uuid(p ->> 'organization_id'));
  v_id := private.desk_uuid(p, 'id', 'id');
  v_kind := p ->> 'kind';

  if v_id is not null then
    select x.* into j from public.journeys x where x.id = v_id and x.organization_id = me.organization_id for update;
    if j.id is null then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown joiner or leaver.';
    end if;
    if p ? 'kind' and v_kind is distinct from j.kind then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'A joiner cannot become a leaver, or the other way round.';
    end if;
  elsif v_kind is null or v_kind not in ('joiner', 'leaver') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'kind must be joiner or leaver.';
  else
    j.kind := v_kind;
  end if;

  if v_id is null or p ? 'person_name' then j.person_name := private.desk_text(p, 'person_name', 'Name', 120, true); end if;
  if v_id is null or p ? 'on_date' then j.on_date := private.desk_date(p, 'on_date', 'The day', true); end if;
  if p ? 'place' then j.place := private.desk_text(p, 'place', 'Place', 160); end if;
  if p ? 'meeting_at' then j.meeting_at := private.desk_time(p, 'meeting_at', 'meeting_at'); end if;
  if p ? 'member_id' then
    j.member_id := private.desk_uuid(p, 'member_id', 'member_id');
    if j.member_id is not null and not exists (
      select 1 from public.organization_members m where m.id = j.member_id and m.organization_id = me.organization_id) then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown member.';
    end if;
  end if;

  if v_id is null then
    insert into public.journeys (organization_id, kind, member_id, person_name, on_date, place, meeting_at, created_by_member_id)
    values (me.organization_id, j.kind, j.member_id, j.person_name, j.on_date, j.place, j.meeting_at, me.id)
    returning id into v_id;
  else
    update public.journeys
    set member_id = j.member_id, person_name = j.person_name, on_date = j.on_date, place = j.place, meeting_at = j.meeting_at
    where id = v_id;
  end if;
  return v_id;
end;
$$;

-- The journey of a kit, locked, for managers of its organization and while it is open.
create function private.open_journey(p_journey_id uuid)
returns public.journeys
language plpgsql
security definer
set search_path = ''
as $$
declare
  j public.journeys;
begin
  select x.* into j from public.journeys x where x.id = p_journey_id;
  perform private.desk_manager(j.organization_id);
  select x.* into j from public.journeys x where x.id = p_journey_id for update;
  if j.done_at is not null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'This is already finished.';
  end if;
  return j;
end;
$$;

-- p: {id?, journey_id, label, asset_id}. With an id, journey_id may be left out.
create function public.save_journey_item(p jsonb)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  j       public.journeys;
  v_id    uuid;
  v_item  public.journey_items;
  v_label text;
  v_asset uuid;
begin
  perform private.desk_payload(p);
  v_id := private.desk_uuid(p, 'id', 'id');
  if v_id is not null then
    select x.* into v_item from public.journey_items x where x.id = v_id;
    j := private.open_journey(v_item.journey_id);
    if p ? 'journey_id' and private.try_uuid(p ->> 'journey_id') is distinct from j.id then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'This belongs to another kit.';
    end if;
  else
    j := private.open_journey(private.try_uuid(p ->> 'journey_id'));
  end if;
  if j.kind <> 'joiner' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Only joiners have a kit. A leaver returns what they hold.';
  end if;
  v_label := private.desk_text(p, 'label', 'Name', 120, v_id is null or p ? 'label');
  v_asset := case when v_id is null or p ? 'asset_id' then private.desk_uuid(p, 'asset_id', 'asset_id') else v_item.asset_id end;
  if v_asset is not null and v_asset is distinct from v_item.asset_id then
    if not exists (select 1 from public.assets a where a.id = v_asset and a.organization_id = j.organization_id
                   and a.archived_at is null and a.status not in ('retired', 'lost')) then
      raise exception 'ASSET_NOT_AVAILABLE' using errcode = 'P0001', detail = 'This item cannot be handed out.';
    end if;
    if exists (select 1 from public.journey_items x where x.journey_id = j.id and x.asset_id = v_asset and x.id is distinct from v_id) then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'This item is already in the kit.';
    end if;
  end if;

  if v_id is null then
    if (select count(*) from public.journey_items x where x.journey_id = j.id) >= 50 then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'A kit can have at most 50 items.';
    end if;
    insert into public.journey_items (organization_id, journey_id, label, asset_id)
    values (j.organization_id, j.id, v_label, v_asset)
    returning id into v_id;
  else
    update public.journey_items set label = coalesce(v_label, label), asset_id = v_asset where id = v_id;
  end if;
  return v_id;
end;
$$;

create function public.remove_journey_item(p_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
  perform private.open_journey((select x.journey_id from public.journey_items x where x.id = p_id));
  delete from public.journey_items where id = p_id;
end;
$$;

create function public.finish_journey(p_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  j public.journeys;
begin
  select x.* into j from public.journeys x where x.id = p_id;
  perform private.desk_manager(j.organization_id);
  select x.* into j from public.journeys x where x.id = p_id for update;
  if j.done_at is not null then
    return;
  end if;
  if j.kind = 'leaver' and j.member_id is not null and private.member_holds_assets(j.member_id) then
    raise exception 'MEMBER_HOLDS_ASSETS' using errcode = 'P0001',
      detail = format('%s still has items. Record their return, or take them back, first.', j.person_name);
  end if;
  update public.journeys set done_at = now() where id = j.id;
end;
$$;

-- ══ Repairs and problems ══════════════════════════════════════════════════════
-- p: {organization_id, asset_id, title, story?, discrepancy_id?, condition_after?}
create function public.open_case(p jsonb)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  me       public.organization_members;
  asset    public.assets;
  d        public.handover_discrepancies;
  v_disc   uuid;
  v_before public.asset_condition;
  v_after  public.asset_condition;
  v_given  public.asset_condition;
  v_title  text;
  v_story  text;
  v_id     uuid;
begin
  perform private.desk_payload(p);
  me := private.desk_manager(private.try_uuid(p ->> 'organization_id'));
  v_title := private.desk_text(p, 'title', 'Title', 160, true);
  v_story := private.desk_text(p, 'story', 'Description', 4000);
  v_given := private.desk_condition(p, 'condition_after');
  v_disc  := private.desk_uuid(p, 'discrepancy_id', 'discrepancy_id');

  select a.* into asset from public.assets a
  where a.id = private.desk_uuid(p, 'asset_id', 'asset_id', true) and a.organization_id = me.organization_id for no key update;
  if asset.id is null then
    raise exception 'ASSET_NOT_FOUND' using errcode = 'P0001', detail = 'Asset not found.';
  end if;

  v_before := asset.condition;
  v_after  := v_given;
  if v_disc is not null then
    select x.* into d from public.handover_discrepancies x
    join public.handovers h on h.id = x.handover_id
    where x.id = v_disc and h.asset_id = asset.id;
    if d.id is null then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'This problem was not reported for this item.';
    end if;
    if exists (select 1 from public.asset_cases c where c.discrepancy_id = d.id) then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Someone already opened a case for this problem.';
    end if;
    -- What each side wrote down when it changed hands.
    select coalesce(max(k.condition) filter (where k.party = 'sender'), v_before),
           coalesce(v_given, max(k.condition) filter (where k.party = 'receiver'))
    into v_before, v_after
    from public.handover_acknowledgements k where k.handover_id = d.handover_id;
  end if;

  insert into public.asset_cases (organization_id, asset_id, title, story, discrepancy_id, condition_before, condition_after,
    opened_by_member_id)
  values (me.organization_id, asset.id, v_title, v_story, v_disc, v_before, v_after, me.id)
  returning id into v_id;

  -- Only a condition stated now changes the item; an old report does not overrule what came after it.
  if v_given is not null then
    update public.assets
    set condition = v_given,
        status = case when status = 'available' then private.stock_status(v_given) else status end
    where id = asset.id;
  end if;
  return v_id;
end;
$$;

-- The case and its asset, locked in that order of the asset first, for managers, while it is not closed.
create function private.open_case_for_change(p_case_id uuid)
returns public.asset_cases
language plpgsql
security definer
set search_path = ''
as $$
declare
  c public.asset_cases;
begin
  select x.* into c from public.asset_cases x where x.id = p_case_id;
  perform private.desk_manager(c.organization_id);
  perform 1 from public.assets a where a.id = c.asset_id for no key update;
  select x.* into c from public.asset_cases x where x.id = p_case_id for update;
  if c.status = 'closed' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'This case is closed.';
  end if;
  return c;
end;
$$;

-- p: {decision, note?, cost_cents?, currency?, supplier_id?, due_on?}. Deciding again changes the
-- decision; keys left out keep their value. 'repair' takes an item in stock out of circulation.
create function public.decide_case(p_case_id uuid, p jsonb)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  c      public.asset_cases;
  v_cost text;
begin
  c := private.open_case_for_change(p_case_id);
  perform private.desk_payload(p);
  c.decision := p ->> 'decision';
  if c.decision is null or c.decision not in ('repair', 'claim', 'keep', 'replace', 'settled') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Choose what happens now.';
  end if;
  if p ? 'note' then c.decision_note := private.desk_text(p, 'note', 'Note', 1000); end if;
  if p ? 'due_on' then c.due_on := private.desk_date(p, 'due_on', 'due_on'); end if;
  if p ? 'cost_cents' then
    v_cost := p ->> 'cost_cents';
    if v_cost !~ '^[0-9]{1,11}$' then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'The cost must be a whole number of cents, 0 or more.';
    end if;
    c.cost_cents := v_cost::bigint;
  end if;
  if nullif(p -> 'currency', 'null'::jsonb) is not null then
    if jsonb_typeof(p -> 'currency') <> 'string' or p ->> 'currency' !~ '^[A-Z]{3}$' then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'The currency must be a code of three capital letters, such as EUR.';
    end if;
    c.currency := p ->> 'currency';
  end if;
  if p ? 'supplier_id' then
    c.supplier_id := private.desk_uuid(p, 'supplier_id', 'supplier_id');
    if c.supplier_id is not null and not exists (
      select 1 from public.companies x where x.id = c.supplier_id and x.organization_id = c.organization_id) then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown company.';
    end if;
  end if;

  update public.asset_cases
  set status = 'decided', decision = c.decision, decision_note = c.decision_note, cost_cents = c.cost_cents,
      currency = c.currency, supplier_id = c.supplier_id, due_on = c.due_on
  where id = c.id;
  if c.decision = 'repair' then
    update public.assets set status = 'maintenance' where id = c.asset_id and status = 'available';
  end if;
end;
$$;

-- Records the item's condition at the end. An item in maintenance goes back to stock, unless it is
-- still unusable or another case is open. A reported problem behind the case is resolved with it.
create function public.close_case(p_case_id uuid, p_condition public.asset_condition)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  c  public.asset_cases;
  me public.organization_members;
begin
  c := private.open_case_for_change(p_case_id);
  me := private.current_member(c.organization_id);
  if p_condition is null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Say in which condition the item is now.';
  end if;
  update public.asset_cases set status = 'closed', closed_at = now(), condition_after = p_condition where id = c.id;
  update public.assets a
  set condition = p_condition,
      status = case when a.status = 'maintenance' and p_condition <> 'unusable' and not exists (
                 select 1 from public.asset_cases o where o.asset_id = a.id and o.status <> 'closed')
               then 'available'::public.asset_status else a.status end
  where a.id = c.asset_id;

  if c.discrepancy_id is not null then
    update public.handover_discrepancies d
    set resolved_at = now(), resolved_by = me.id,
        resolution_note = left(concat_ws(': ', 'Case closed', coalesce(c.decision_note, c.title)), 1000)
    where d.id = c.discrepancy_id and d.resolved_at is null;
  end if;
end;
$$;

-- ══ Privileges ════════════════════════════════════════════════════════════════
revoke all on function private.open_journey(uuid), private.open_case_for_change(uuid) from public, anon, authenticated;
revoke all on function public.take_back_asset(uuid, jsonb), public.save_journey(jsonb), public.save_journey_item(jsonb),
  public.remove_journey_item(uuid), public.finish_journey(uuid), public.open_case(jsonb), public.decide_case(uuid, jsonb),
  public.close_case(uuid, public.asset_condition) from public, anon, authenticated, service_role;
grant execute on function public.take_back_asset(uuid, jsonb), public.save_journey(jsonb), public.save_journey_item(jsonb),
  public.remove_journey_item(uuid), public.finish_journey(uuid), public.open_case(jsonb), public.decide_case(uuid, jsonb),
  public.close_case(uuid, public.asset_condition) to authenticated;
