-- Handover — two guards against states the application functions trusted.
--
--   * organizations.timezone is a column owners and admins may update directly, and respond_to_handover
--     uses it for the receipt number: an unknown name made every acceptance fail. It is now checked in
--     the database, as create_organization always did.
--   * respond_to_handover read the receiver's membership before it took any lock. Someone removed at
--     that moment ended up holding the asset. The membership is now read again under the organization
--     lock that every membership change takes.
--
-- Lock order of the custody functions: asset, handover, organization, member, invitation.

-- ══ organizations.timezone ════════════════════════════════════════════════════

-- A trigger, because a check constraint cannot look at pg_timezone_names. It looks only at a name that
-- changes, so an organization with an unusual but working zone can still save its other settings.
create function private.organizations_check_timezone()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if tg_op = 'UPDATE' and new.timezone is not distinct from old.timezone then
    return new;
  end if;
  if new.timezone is null
     or not exists (select 1 from pg_catalog.pg_timezone_names tz where tz.name = new.timezone) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown time zone.';
  end if;
  return new;
end;
$$;
revoke all on function private.organizations_check_timezone() from public, anon, authenticated, service_role;

create trigger organizations_check_timezone before insert or update of timezone on public.organizations
  for each row execute function private.organizations_check_timezone();

-- Repair organizations that are stuck today: only zones Postgres cannot use at all become UTC (the
-- audit trail keeps the old value).
do $$
declare
  o record;
begin
  for o in select id, timezone from public.organizations loop
    begin
      perform now() at time zone o.timezone;
    exception when others then
      update public.organizations set timezone = 'UTC' where id = o.id;
    end;
  end loop;
end;
$$;

-- ══ respond_to_handover ═══════════════════════════════════════════════════════
-- As in 20261214000001_handovers.sql, except for the locks and the second look at the membership.
create or replace function public.respond_to_handover(p jsonb)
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

  -- ── Locks: asset, handover, then organization (below) ──
  -- "No key update" still excludes submit_handover and another response, but lets cancel_handover,
  -- which holds the handover, write its history row about this asset.
  select a.* into asset from public.assets a where a.id = h.asset_id for no key update;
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

  -- Membership changes hold the organization row. With it locked, either the receiver is still a member
  -- and keeps being one until this commits (then set_member_status sees the new holder and refuses), or
  -- they have just been removed and may not take the asset.
  select o.* into org from public.organizations o where o.id = h.organization_id for no key update;
  me := private.current_member(h.organization_id);
  if me.id is null or h.receiver_member_id is distinct from me.id then
    raise exception 'NOT_HANDOVER_PARTY' using errcode = 'P0001', detail = 'Only the receiver can respond to this handover.';
  end if;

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
