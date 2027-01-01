-- Handover Desk — people and companies, requests, bookings and loans (docs/desk.md, docs/api/desk.md).
--
--   save_company(p) / save_contact(p) / add_contact_entry(p) → id                       manager+
--   erase_contact(p_contact_id)                                                         manager+
--   ask_for_loan(p) → id                    any member for themselves; manager+ for anyone, and to book
--   move_loan(p_loan_id, p_to, p) / extend_loan(p_loan_id, p_due_on)                    manager+
--     (a member may cancel their own request while it is asked)
--   create_loan_link(p_loan_id, p_kind) → {token, expires_at}                           manager+
--   trigger handovers_follow_loans: a completed handover moves the matching staff loan
--   trigger organization_members_cancel_loans: a removed member's open requests and bookings end
--
-- Error codes: NOT_AUTHORIZED, VALIDATION_FAILED, ASSET_NOT_AVAILABLE, LOAN_CONFLICT, LOAN_STATE,
-- LOAN_NEEDS_HANDOVER, CONTACT_HOLDS_ITEMS, RATE_LIMITED.

-- ══ People and companies ══════════════════════════════════════════════════════
-- Saving changes only the keys that are present; a present null (or blank) clears the field.
create function public.save_company(p jsonb)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  me    public.organization_members;
  v_id  uuid;
  v_name text;
  c     public.companies;
begin
  perform private.desk_payload(p);
  me := private.desk_manager(private.try_uuid(p ->> 'organization_id'));
  v_id := private.desk_uuid(p, 'id', 'id');

  if v_id is not null then
    select x.* into c from public.companies x where x.id = v_id and x.organization_id = me.organization_id for update;
    if c.id is null then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown company.';
    end if;
  end if;

  v_name := private.desk_text(p, 'name', 'Name', 160, v_id is null or p ? 'name');
  if v_id is null or p ? 'kind' then
    if coalesce(p ->> 'kind', '') not in ('contractor', 'client', 'supplier') then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'kind must be contractor, client or supplier.';
    end if;
    c.kind := p ->> 'kind';
  end if;
  if p ? 'about' then c.about := private.desk_text(p, 'about', 'About', 2000); end if;
  if p ? 'since' then c.since := private.desk_date(p, 'since', 'since'); end if;
  if p ? 'archived_at' then
    -- Server clock; archiving twice keeps the first time.
    c.archived_at := case when nullif(p ->> 'archived_at', '') is not null then coalesce(c.archived_at, now()) end;
  end if;

  if v_id is null then
    insert into public.companies (organization_id, name, kind, about, since, archived_at, created_by_member_id)
    values (me.organization_id, v_name, c.kind, c.about, c.since, c.archived_at, me.id)
    returning id into v_id;
  else
    update public.companies
    set name = coalesce(v_name, c.name), kind = c.kind, about = c.about, since = c.since, archived_at = c.archived_at
    where id = v_id;
  end if;
  return v_id;
end;
$$;

create function public.save_contact(p jsonb)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  me     public.organization_members;
  v_id   uuid;
  v_name text;
  c      public.contacts;
begin
  perform private.desk_payload(p);
  me := private.desk_manager(private.try_uuid(p ->> 'organization_id'));
  v_id := private.desk_uuid(p, 'id', 'id');

  if v_id is not null then
    select x.* into c from public.contacts x where x.id = v_id and x.organization_id = me.organization_id for update;
    if c.id is null then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown person.';
    end if;
    if c.archived_at is not null then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'This person was erased. Add them as a new contact.';
    end if;
  end if;

  v_name := private.desk_text(p, 'name', 'Name', 120, v_id is null or p ? 'name');
  if p ? 'company_id' then
    c.company_id := private.desk_uuid(p, 'company_id', 'company_id');
    if c.company_id is not null and not exists (
      select 1 from public.companies x where x.id = c.company_id and x.organization_id = me.organization_id) then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown company.';
    end if;
  end if;
  if p ? 'title' then c.title := private.desk_text(p, 'title', 'Title', 120); end if;
  if p ? 'phone' then c.phone := private.desk_text(p, 'phone', 'Phone number', 40); end if;
  if p ? 'email' then
    c.email := private.desk_text(p, 'email', 'Email address', 254);
    if c.email !~ '^[^@\s]+@[^@\s]+\.[^@\s]+$' then
      raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Enter a valid email address.';
    end if;
  end if;

  if v_id is null then
    insert into public.contacts (organization_id, company_id, name, title, email, phone, created_by_member_id)
    values (me.organization_id, c.company_id, v_name, c.title, c.email, c.phone, me.id)
    returning id into v_id;
  else
    update public.contacts
    set name = coalesce(v_name, c.name), company_id = c.company_id, title = c.title, email = c.email, phone = c.phone
    where id = v_id;
  end if;
  return v_id;
end;
$$;

-- Someone outside the organization asks to be forgotten. What identifies them goes: name, title, email,
-- phone, their entries, and on signatures the name, the image and what they wrote. Loans, dates and
-- conditions stay, under 'Former contact'. Their open requests, bookings and signing links end.
-- Erasing twice changes nothing. The audit log never held the values (audit_personal_row_change).
create function public.erase_contact(p_contact_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  c         public.contacts;
  cancelled bigint;
begin
  select x.* into c from public.contacts x where x.id = p_contact_id;
  perform private.desk_manager(c.organization_id);
  -- The contact first: nobody can add a loan or an entry for them meanwhile. Then their loans, which
  -- a signature would hold.
  select x.* into c from public.contacts x where x.id = p_contact_id for update;
  if c.archived_at is not null then
    return;
  end if;
  perform 1 from public.loans l where l.contact_id = c.id order by l.id for update;
  if exists (select 1 from public.loans l where l.contact_id = c.id and l.status = 'out') then
    raise exception 'CONTACT_HOLDS_ITEMS' using errcode = 'P0001',
      detail = format('%s still has something of yours. Check it in first.', c.name);
  end if;

  update public.loans l set status = 'cancelled' where l.contact_id = c.id and l.status in ('asked', 'approved', 'ready');
  get diagnostics cancelled = row_count;
  update public.loan_links k set revoked_at = now()
  where k.loan_id in (select l.id from public.loans l where l.contact_id = c.id) and k.used_at is null and k.revoked_at is null;

  perform set_config('handover.erasure', 'on', true);
  update public.loan_signatures s set signed_name = 'Former contact', signature = null, note = null
  where s.loan_id in (select l.id from public.loans l where l.contact_id = c.id);
  perform set_config('handover.erasure', 'off', true);
  delete from public.contact_entries e where e.contact_id = c.id;
  update public.contacts x
  set name = 'Former contact', title = null, email = null, phone = null, archived_at = now()
  where x.id = c.id;

  perform private.audit_action(c.organization_id, 'rpc:erase_contact', 'contacts', c.id,
    jsonb_build_object('loans_cancelled', cancelled));
end;
$$;

create function public.add_contact_entry(p jsonb)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  me        public.organization_members;
  v_company uuid;
  v_contact uuid;
  v_member  uuid;
  v_id      uuid;
begin
  perform private.desk_payload(p);
  me := private.desk_manager(private.try_uuid(p ->> 'organization_id'));
  v_company := private.desk_uuid(p, 'company_id', 'company_id');
  v_contact := private.desk_uuid(p, 'contact_id', 'contact_id');
  v_member  := private.desk_uuid(p, 'member_id', 'member_id');
  if num_nonnulls(v_company, v_contact, v_member) <> 1 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001',
      detail = 'An entry belongs to one company, one contact or one member.';
  end if;
  -- Locked, so that an erasure running at the same moment cannot miss the new text.
  perform 1 from public.contacts c where c.id = v_contact for key share;
  if not exists (
    select 1 from public.companies c where c.id = v_company and c.organization_id = me.organization_id
    union all
    select 1 from public.contacts c where c.id = v_contact and c.organization_id = me.organization_id and c.archived_at is null
    union all
    select 1 from public.organization_members m where m.id = v_member and m.organization_id = me.organization_id
  ) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown person or company.';
  end if;
  if coalesce(p ->> 'kind', '') not in ('note', 'message', 'call', 'agreement') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'kind must be note, message, call or agreement.';
  end if;

  insert into public.contact_entries (organization_id, company_id, contact_id, member_id, kind, title, body, valid_until,
    created_by_member_id)
  values (me.organization_id, v_company, v_contact, v_member, p ->> 'kind',
    private.desk_text(p, 'title', 'Title', 200, true), private.desk_text(p, 'body', 'Text', 5000),
    private.desk_date(p, 'valid_until', 'valid_until'), me.id)
  returning id into v_id;
  return v_id;
end;
$$;

-- ══ Loans ═════════════════════════════════════════════════════════════════════
create function private.borrower_name(l public.loans)
returns text
language sql
stable
security definer
set search_path = ''
as $$
  select coalesce(private.member_name(l.member_id), (select c.name from public.contacts c where c.id = l.contact_id));
$$;

-- Raises when the item cannot be promised for these days. The caller holds the asset's row lock, so
-- two bookings of one item are checked one after the other. Only managers get here, so it says who.
create function private.check_loan_conflict(
  p_asset public.assets, p_starts date, p_due date, p_self uuid)
returns void
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  today date := private.org_today(p_asset.organization_id);
  other public.loans;
  who   text;
begin
  select l.* into other
  from public.loans l
  where l.asset_id = p_asset.id
    and l.id is distinct from p_self
    and l.status in ('approved', 'ready', 'out')
    and l.starts_on <= p_due
    -- Nobody knows when a late item comes back, so it has no end.
    and (l.due_on >= p_starts or (l.status = 'out' and l.due_on < today))
  order by l.starts_on
  limit 1;
  if other.id is null then
    return;
  end if;
  who := ' (' || private.borrower_name(other) || ')';
  raise exception 'LOAN_CONFLICT' using errcode = 'P0001', detail = case
    when other.status = 'out' and other.due_on < today then
      format('%s was due back on %s%s and is still out.', p_asset.name, to_char(other.due_on, 'FMDD FMMonth YYYY'), who)
    else format('%s is already promised from %s to %s%s.', p_asset.name, to_char(other.starts_on, 'FMDD FMMonth YYYY'),
                to_char(other.due_on, 'FMDD FMMonth YYYY'), who)
  end;
end;
$$;

create function private.check_lendable(p_asset public.assets)
returns void
language plpgsql
stable
set search_path = ''
as $$
begin
  if p_asset.archived_at is not null or p_asset.status in ('retired', 'lost') then
    raise exception 'ASSET_NOT_AVAILABLE' using errcode = 'P0001',
      detail = format('This item is %s.', case when p_asset.archived_at is not null then 'archived' else p_asset.status::text end);
  end if;
end;
$$;

create function public.ask_for_loan(p jsonb)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  me        public.organization_members;
  manager   boolean;
  asset     public.assets;
  v_asset   uuid;
  v_member  uuid;
  v_contact uuid;
  v_starts  date;
  v_due     date;
  v_purpose text;
  v_book    boolean;
  v_id      uuid;
begin
  perform private.desk_payload(p);
  me := private.current_member(private.try_uuid(p ->> 'organization_id'));
  if auth.uid() is null or me.id is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'You are not a member of this organization.';
  end if;
  manager := private.is_manager(me.role);

  v_asset   := private.desk_uuid(p, 'asset_id', 'asset_id', true);
  v_member  := private.desk_uuid(p, 'member_id', 'member_id');
  v_contact := private.desk_uuid(p, 'contact_id', 'contact_id');
  v_starts  := private.desk_date(p, 'starts_on', 'The first day', true);
  v_due     := private.desk_date(p, 'due_on', 'The last day', true);
  v_purpose := private.desk_text(p, 'purpose', 'Purpose', 500);
  if coalesce(jsonb_typeof(p -> 'book'), 'null') not in ('null', 'boolean') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'book must be true or false.';
  end if;
  v_book := coalesce((p ->> 'book')::boolean, false);

  if num_nonnulls(v_member, v_contact) <> 1 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Choose one person who borrows the item.';
  end if;
  if not manager and (v_member is distinct from me.id or v_book) then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'You can ask for an item for yourself. A manager can book it or lend it to someone else.';
  end if;
  if v_due < v_starts then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'The last day must not be before the first day.';
  end if;
  if v_due < private.org_today(me.organization_id) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'These days are already over.';
  end if;

  select a.* into asset from public.assets a where a.id = v_asset and a.organization_id = me.organization_id for no key update;
  if asset.id is null then
    raise exception 'ASSET_NOT_FOUND' using errcode = 'P0001', detail = 'Asset not found.';
  end if;
  perform private.check_lendable(asset);
  -- Under the organization lock that membership changes take: nobody who just left gets a booking.
  perform 1 from public.organizations o where o.id = me.organization_id for key share;
  if v_member is not null and not exists (
    select 1 from public.organization_members m
    where m.id = v_member and m.organization_id = me.organization_id and m.status = 'active') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'The borrower must be an active member.';
  end if;
  perform 1 from public.contacts c where c.id = v_contact for key share;
  if v_contact is not null and not exists (
    select 1 from public.contacts c
    where c.id = v_contact and c.organization_id = me.organization_id and c.archived_at is null) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown person.';
  end if;
  if not manager and (
    select count(*) from public.loans l where l.member_id = me.id and l.status = 'asked') >= 20 then
    raise exception 'RATE_LIMITED' using errcode = 'P0001', detail = 'You already have 20 open requests. Wait for an answer first.';
  end if;
  -- A request may ask for days that are taken: the office answers it, or offers another item.
  if v_book then
    perform private.check_loan_conflict(asset, v_starts, v_due, null);
  end if;

  insert into public.loans (organization_id, asset_id, member_id, contact_id, status, starts_on, due_on, purpose,
    created_by_member_id)
  values (me.organization_id, asset.id, v_member, v_contact, case when v_book then 'approved' else 'asked' end,
    v_starts, v_due, v_purpose, me.id)
  returning id into v_id;
  return v_id;
end;
$$;

-- Hands an item to, or takes it back from, someone outside the organization. Shared by the guest's
-- signature and the manager's check-in. The caller holds the locks (asset, organization, loan) and
-- has checked the state.
create function private.move_guest_loan(
  l public.loans, p_out boolean, p_condition public.asset_condition, p_actor uuid, p_signed boolean)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  asset public.assets;
  cond  public.asset_condition;
begin
  select a.* into asset from public.assets a where a.id = l.asset_id;
  cond := coalesce(p_condition, asset.condition);

  if p_out then
    update public.loans set status = 'out', out_at = now(), condition_out = cond where id = l.id;
  else
    update public.loans set status = 'back', back_at = now(), condition_back = cond where id = l.id;
    update public.loan_links k set revoked_at = now() where k.loan_id = l.id and k.used_at is null and k.revoked_at is null;
  end if;

  -- The asset trigger writes status_changed, which every client shows. The line after it says why,
  -- without naming the borrower: every member reads history that belongs to no handover.
  perform set_config('handover.internal', 'on', true);
  update public.assets
  set status = case when p_out then 'assigned'::public.asset_status else private.stock_status(cond) end, condition = cond
  where id = l.asset_id;
  perform set_config('handover.internal', 'off', true);

  perform private.desk_history(l.organization_id, l.asset_id, case when p_out then 'lent_out' else 'brought_back' end,
    p_actor, null, jsonb_build_object('loan_id', l.id, 'signed', p_signed, 'condition', cond));
end;
$$;

-- p: {note?, asset_id?, condition?}. asset_id offers another item and is allowed until the item is out.
create function public.move_loan(p_loan_id uuid, p_to text, p jsonb default '{}'::jsonb)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  l        public.loans;
  before   public.loans;
  me       public.organization_members;
  asset    public.assets;
  v_asset  uuid;
  v_note   text;
  v_cond   public.asset_condition;
  swap     boolean;
  withdraw boolean;
begin
  select x.* into before from public.loans x where x.id = p_loan_id;
  me := private.current_member(before.organization_id);
  p := coalesce(nullif(p, 'null'::jsonb), '{}'::jsonb);
  -- The one step a member may take: withdraw their own request while nobody has answered it.
  withdraw := coalesce(not private.is_manager(me.role) and before.member_id = me.id and before.status = 'asked'
                       and p_to = 'cancelled' and jsonb_strip_nulls(p) = '{}'::jsonb, false);
  if not withdraw then
    me := private.desk_manager(before.organization_id);
  end if;
  perform private.desk_payload(p);
  if p_to is null or p_to not in ('asked', 'approved', 'ready', 'out', 'back', 'declined', 'cancelled') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown step.';
  end if;
  v_note  := private.desk_text(p, 'note', 'Note', 1000);
  v_cond  := private.desk_condition(p, 'condition');
  v_asset := coalesce(private.desk_uuid(p, 'asset_id', 'asset_id'), before.asset_id);

  perform 1 from public.assets a
  where a.id in (v_asset, before.asset_id) and a.organization_id = me.organization_id
  order by a.id for no key update;
  select a.* into asset from public.assets a where a.id = v_asset and a.organization_id = me.organization_id;
  if asset.id is null then
    raise exception 'ASSET_NOT_FOUND' using errcode = 'P0001', detail = 'Asset not found.';
  end if;
  perform 1 from public.organizations o where o.id = me.organization_id for key share;
  select x.* into l from public.loans x where x.id = p_loan_id for update;
  if l.asset_id <> before.asset_id then
    raise exception 'LOAN_STATE' using errcode = 'P0001', detail = 'Someone changed this loan just now. Look again first.';
  end if;
  if withdraw and l.status <> 'asked' then
    raise exception 'LOAN_STATE' using errcode = 'P0001', detail = 'Someone answered this request just now. Look again first.';
  end if;
  swap := v_asset <> l.asset_id;

  if p_to in ('out', 'back') and l.member_id is not null then
    raise exception 'LOAN_NEEDS_HANDOVER' using errcode = 'P0001',
      detail = case p_to when 'out' then 'Hand the item over in the Handover app. Both of you confirm it there.'
                         else 'Record the return in the Handover app. Both of you confirm it there.' end;
  end if;
  if p_to = 'out' and l.status in ('approved', 'ready') then
    raise exception 'LOAN_STATE' using errcode = 'P0001',
      detail = 'The borrower signs first. Create a signing link for them.';
  end if;
  if not (
    case l.status
      when 'asked'    then p_to in ('approved', 'declined', 'cancelled')
      when 'approved' then p_to in ('ready', 'asked', 'cancelled')
      when 'ready'    then p_to in ('approved', 'cancelled')
      when 'out'      then p_to = 'back'
      else false
    end
    -- Another item, or another note, without moving on.
    or (p_to = l.status and p_to in ('asked', 'approved', 'ready') and (swap or v_note is not null))
  ) then
    raise exception 'LOAN_STATE' using errcode = 'P0001',
      detail = format('This loan is %s and cannot become %s.', l.status, p_to);
  end if;
  if swap and p_to not in ('asked', 'approved', 'ready') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'The item can only be changed while it is not out.';
  end if;

  if p_to = 'back' then
    perform private.move_guest_loan(l, false, v_cond, me.id, false);
    if v_note is not null then
      update public.loans set note = v_note where id = l.id;
    end if;
    return;
  end if;

  if swap or (p_to = 'approved' and l.status = 'asked') then
    perform private.check_lendable(asset);
  end if;
  if p_to in ('approved', 'ready') and (swap or l.status = 'asked') then
    if l.due_on < private.org_today(l.organization_id) then
      raise exception 'LOAN_STATE' using errcode = 'P0001', detail = 'These days are already over. Ask for new ones.';
    end if;
    perform private.check_loan_conflict(asset, l.starts_on, l.due_on, l.id);
  end if;
  if p_to = 'ready' and asset.status <> 'available' then
    raise exception 'ASSET_NOT_AVAILABLE' using errcode = 'P0001',
      detail = format('%s is not in stock, so it cannot be set aside yet.', asset.name);
  end if;

  update public.loans
  set status = p_to, asset_id = v_asset, note = coalesce(v_note, note)
  where id = l.id;
  -- A link shows one item and only counts while the item is promised.
  if swap or p_to not in ('approved', 'ready') then
    update public.loan_links k set revoked_at = now() where k.loan_id = l.id and k.used_at is null and k.revoked_at is null;
  end if;
end;
$$;

create function public.extend_loan(p_loan_id uuid, p_due_on date)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  l     public.loans;
  me    public.organization_members;
  asset public.assets;
begin
  select x.* into l from public.loans x where x.id = p_loan_id;
  me := private.desk_manager(l.organization_id);
  select a.* into asset from public.assets a where a.id = l.asset_id for no key update;
  select x.* into l from public.loans x where x.id = p_loan_id for update;
  if l.status not in ('asked', 'approved', 'ready', 'out') then
    raise exception 'LOAN_STATE' using errcode = 'P0001', detail = format('This loan is %s.', l.status);
  end if;
  if l.asset_id <> asset.id then
    raise exception 'LOAN_STATE' using errcode = 'P0001', detail = 'Someone changed this loan just now. Look again first.';
  end if;
  if p_due_on is null or p_due_on < l.starts_on or p_due_on < private.org_today(me.organization_id)
     or p_due_on > date '2199-12-31' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Choose a day from today on, not before the first day.';
  end if;
  perform private.check_loan_conflict(asset, l.starts_on, p_due_on, l.id);
  update public.loans set due_on = p_due_on where id = l.id;
end;
$$;

-- ══ Signing links ═════════════════════════════════════════════════════════════
create function public.create_loan_link(p_loan_id uuid, p_kind text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  l         public.loans;
  me        public.organization_members;
  raw_token text := private.random_token(24);
  v_expires timestamptz := now() + interval '14 days';
begin
  select x.* into l from public.loans x where x.id = p_loan_id;
  me := private.desk_manager(l.organization_id);
  if p_kind is null or p_kind not in ('out', 'back') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'kind must be out or back.';
  end if;
  select x.* into l from public.loans x where x.id = p_loan_id for update;
  if l.contact_id is null then
    raise exception 'LOAN_NEEDS_HANDOVER' using errcode = 'P0001', detail = 'Members sign in the Handover app, not through a link.';
  end if;
  if (p_kind = 'out' and l.status not in ('approved', 'ready')) or (p_kind = 'back' and l.status <> 'out') then
    raise exception 'LOAN_STATE' using errcode = 'P0001',
      detail = case p_kind when 'out' then 'Approve the loan first. A link works until the item is out.'
                           else 'The item is not out, so there is no return to sign.' end;
  end if;

  update public.loan_links k set revoked_at = now() where k.loan_id = l.id and k.used_at is null and k.revoked_at is null;
  insert into public.loan_links (organization_id, loan_id, kind, token_hash, created_by_member_id, expires_at)
  values (l.organization_id, l.id, p_kind, private.sha256_hex(raw_token), me.id, v_expires);
  return jsonb_build_object('token', raw_token, 'expires_at', v_expires);
end;
$$;

-- ══ The ledger moves staff loans ══════════════════════════════════════════════
-- After a completed handover: a staff loan that was out ends, because the borrower gave the item away
-- (to the office, or to someone else). If the receiver has a booking for this item it starts: one
-- that is set aside, or else an approved one whose days include today (or start within two days).
-- The ledger is the authority: a problem here is logged and never stops a handover.
create function private.handovers_follow_loans()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  cond  public.asset_condition;
  today date;
  v_loan uuid;
begin
  begin
    select k.condition into cond from public.handover_acknowledgements k
    where k.handover_id = new.id and k.party = 'receiver';

    update public.loans
    set status = 'back', back_at = new.completed_at, condition_back = cond, return_handover_id = new.id
    where asset_id = new.asset_id and status = 'out' and member_id is not null;

    if new.type <> 'return' then
      today := private.org_today(new.organization_id);
      select l.id into v_loan from public.loans l
      where l.asset_id = new.asset_id and l.member_id = new.receiver_member_id
        and (l.status = 'ready' or (l.status = 'approved' and l.starts_on <= today + 2 and l.due_on >= today))
      order by l.status = 'ready' desc, l.starts_on, l.id
      limit 1
      for update;
      update public.loans
      set status = 'out', out_at = new.completed_at, condition_out = cond, handover_id = new.id
      where id = v_loan;
    end if;
  exception when others then
    raise warning 'handover %: the matching loan was not updated: %', new.id, sqlerrm;
  end;
  return null;
end;
$$;

create trigger handovers_follow_loans after update of status on public.handovers
  for each row when (old.status is distinct from new.status and new.status = 'completed')
  execute function private.handovers_follow_loans();

-- Someone who left (removed, or account deleted) no longer blocks items. A loan that is out cannot
-- exist here: the member would still hold the item and could not be removed.
create function private.organization_members_cancel_loans()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  update public.loans set status = 'cancelled'
  where member_id = new.id and status in ('asked', 'approved', 'ready');
  return null;
end;
$$;

create trigger organization_members_cancel_loans after update of status on public.organization_members
  for each row when (old.status is distinct from new.status and new.status = 'removed')
  execute function private.organization_members_cancel_loans();

-- ══ Privileges ════════════════════════════════════════════════════════════════
revoke all on function private.borrower_name(public.loans), private.check_loan_conflict(public.assets, date, date, uuid),
  private.check_lendable(public.assets), private.move_guest_loan(public.loans, boolean, public.asset_condition, uuid, boolean),
  private.handovers_follow_loans(), private.organization_members_cancel_loans() from public, anon, authenticated;

revoke all on function public.save_company(jsonb), public.save_contact(jsonb), public.erase_contact(uuid), public.add_contact_entry(jsonb),
  public.ask_for_loan(jsonb), public.move_loan(uuid, text, jsonb), public.extend_loan(uuid, date),
  public.create_loan_link(uuid, text) from public, anon, authenticated, service_role;
grant execute on function public.save_company(jsonb), public.save_contact(jsonb), public.erase_contact(uuid), public.add_contact_entry(jsonb),
  public.ask_for_loan(jsonb), public.move_loan(uuid, text, jsonb), public.extend_loan(uuid, date),
  public.create_loan_link(uuid, text) to authenticated;
