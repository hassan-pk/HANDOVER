-- Handover Desk — guest signing, early access and the owner console (docs/desk.md, docs/api/desk.md).
--
--   loan_link_view(p_token) → GuestView                 anon
--   sign_loan_link(p_token, p) → {signed_at}            anon
--   request_early_access(p) → {ok: true}                anon
--   private.delete_old_early_access_requests() → number deleted (pg_cron, daily)
--   is_platform_admin() → boolean / hq_data() → HqData / set_early_access_status(p_id, p_status)
--
-- Error codes: LINK_INVALID, LINK_EXPIRED, LINK_USED, LOAN_STATE, SIGNATURE_REQUIRED, RATE_LIMITED,
-- VALIDATION_FAILED, NOT_AUTHORIZED.
--
-- How the anonymous functions fail. RAISE would roll back the attempt counters, so a guesser would
-- never run out. They RETURN the error instead: the body PostgREST would have sent for a raise
-- ({code, message, details, hint}) with response.status 400. supabase-js sees the same error object
-- either way; only SQL callers see a returned value. An unknown, malformed, replaced or withdrawn
-- token all give the same answer.

-- ══ Rate limits ═══════════════════════════════════════════════════════════════
-- Fixed windows. Subjects are stored as keyed hashes: never an address, an email or a token.
create table private.rate_limits (
  key         text primary key,
  hits        int not null,
  expires_at  timestamptz not null
);
create index rate_limits_expires_idx on private.rate_limits (expires_at);
create table private.rate_limit_settings (
  id      boolean primary key default true check (id),
  pepper  bytea not null default extensions.gen_random_bytes(32)
);
insert into private.rate_limit_settings default values;
revoke all on private.rate_limits, private.rate_limit_settings from public, anon, authenticated, service_role;

-- Counts one attempt; false when the limit is exceeded. A null subject is not limited.
create function private.within_rate_limit(p_bucket text, p_subject text, p_max int, p_window interval)
returns boolean
language plpgsql
security definer
set search_path = ''
as $$
declare
  k text;
  n int;
begin
  if p_subject is null then
    return true;
  end if;
  select p_bucket || ':' || encode(extensions.hmac(convert_to(p_subject, 'UTF8'), s.pepper, 'sha256'), 'hex')
  into k from private.rate_limit_settings s;
  insert into private.rate_limits as r (key, hits, expires_at) values (k, 1, now() + p_window)
  on conflict (key) do update
    set hits = case when r.expires_at <= now() then 1 else r.hits + 1 end,
        expires_at = case when r.expires_at <= now() then excluded.expires_at else r.expires_at end
  returning r.hits into n;
  -- Keeps the table small without a scheduled job.
  delete from private.rate_limits r where r.key in (
    select x.key from private.rate_limits x where x.expires_at < now() - interval '1 hour' limit 20 for update skip locked);
  return n <= p_max;
end;
$$;

-- The caller's address as the edge reports it; null outside PostgREST. x-forwarded-for can be forged,
-- so limits per address are a courtesy: the limits per link and for all requests together hold.
create function private.client_address()
returns text
language sql
stable
set search_path = ''
as $$
  select left(coalesce(nullif(h ->> 'cf-connecting-ip', ''), nullif(trim(split_part(h ->> 'x-forwarded-for', ',', 1)), '')), 100)
  from (select nullif(current_setting('request.headers', true), '')::jsonb as h) x;
$$;

create function private.returned_error(p_code text, p_detail text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
begin
  perform set_config('response.status', '400', true);
  return jsonb_build_object('code', 'P0001', 'message', p_code, 'details', p_detail, 'hint', null);
end;
$$;

-- ══ Guest signing ═════════════════════════════════════════════════════════════
-- What both functions do first: limits, then the link. Answers {link_id} or {error}.
create function private.find_loan_link(p_token text, p_bucket text, p_max int)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  link        public.loan_links;
  error       jsonb;
  well_formed boolean := coalesce(length(p_token) between 16 and 256 and p_token ~ '^[A-Za-z0-9_-]+$', false);
begin
  if not private.within_rate_limit(p_bucket || ':addr', private.client_address(), p_max * 5, interval '10 minutes') then
    return jsonb_build_object('error',
      private.returned_error('RATE_LIMITED', 'Too many attempts. Wait a few minutes and try again.'));
  end if;
  if well_formed then
    select k.* into link from public.loan_links k
    join public.loans l on l.id = k.loan_id
    join public.organizations o on o.id = k.organization_id
    where k.token_hash = private.sha256_hex(p_token) and k.revoked_at is null and o.archived_at is null
      -- A used link still shows what was signed; an unused one counts only while it can be signed.
      and (k.used_at is not null
           or (k.kind = 'out' and l.status in ('approved', 'ready')) or (k.kind = 'back' and l.status = 'out'));
  end if;
  if link.id is null then
    error := private.returned_error('LINK_INVALID', 'This link does not work any more. Ask for a new one.');
  elsif not private.within_rate_limit(p_bucket || ':link', link.id::text, p_max, interval '10 minutes') then
    error := private.returned_error('RATE_LIMITED', 'Too many attempts. Wait a few minutes and try again.');
  elsif link.expires_at <= now() then
    error := private.returned_error('LINK_EXPIRED', 'This link has expired. Ask for a new one.');
  end if;
  return case when error is null then jsonb_build_object('link_id', link.id) else jsonb_build_object('error', error) end;
end;
$$;

create function public.loan_link_view(p_token text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  found_link jsonb;
  link       public.loan_links;
  result     jsonb;
begin
  found_link := private.find_loan_link(p_token, 'link_view', 60);
  if found_link ? 'error' then
    return found_link -> 'error';
  end if;
  select k.* into link from public.loan_links k where k.id = (found_link ->> 'link_id')::uuid;
  select jsonb_build_object(
    'kind', link.kind,
    'organization_name', o.name,
    'item_name', a.name,
    'item_tag', a.asset_tag,
    'category', a.category,
    'condition', coalesce(s.condition, a.condition),
    'lender_name', private.member_name(link.created_by_member_id),
    'borrower_name', private.borrower_name(l),
    'due_on', l.due_on,
    'signed_at', s.signed_at)
  into result
  from public.loans l
  join public.organizations o on o.id = l.organization_id
  join public.assets a on a.id = l.asset_id
  left join public.loan_signatures s on s.link_id = link.id
  where l.id = link.loan_id;
  return result;
end;
$$;

-- p: {name, signature, condition, note?}
create function public.sign_loan_link(p_token text, p jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  found_link jsonb;
  link    public.loan_links;
  asset   public.assets;
  org     public.organizations;
  l       public.loans;
  v_name  text;
  v_sig   text;
  v_note  text;
  v_cond  text;
  problem text;
begin
  found_link := private.find_loan_link(p_token, 'link_sign', 20);
  if found_link ? 'error' then
    return found_link -> 'error';
  end if;
  select k.* into link from public.loan_links k where k.id = (found_link ->> 'link_id')::uuid;
  if link.used_at is not null then
    return private.returned_error('LINK_USED', 'This was already signed.');
  end if;

  -- ── Payload (size first: nothing large is looked at twice) ──
  if p is null or jsonb_typeof(p) <> 'object' or pg_column_size(p) > 100000
     or exists (select 1 from jsonb_each(p) e where e.key in ('name', 'signature', 'condition', 'note')
                and jsonb_typeof(e.value) not in ('string', 'null')) then
    return private.returned_error('VALIDATION_FAILED', 'The details could not be read.');
  end if;
  v_name := nullif(btrim(p ->> 'name'), '');
  v_note := nullif(btrim(p ->> 'note'), '');
  v_sig  := nullif(p ->> 'signature', '');
  v_cond := p ->> 'condition';
  problem := case
    when v_name is null or length(v_name) > 120 then 'Enter your name, at most 120 characters.'
    when length(v_note) > 1000 then 'The note must be at most 1000 characters.'
    when coalesce(v_cond, '') <> all (enum_range(null::public.asset_condition)::text[]) then 'Choose the condition of the item.'
    when length(v_sig) > 81942 then 'The signature is too large.'
    -- iVBORw0KGgo is the PNG file header in base64.
    when v_sig !~ '^data:image/png;base64,iVBORw0KGgo[A-Za-z0-9+/]+={0,2}$' then 'The signature must be a PNG image.'
  end;
  if problem is not null then
    return private.returned_error('VALIDATION_FAILED', problem);
  end if;
  select o.* into org from public.organizations o where o.id = link.organization_id;
  if v_sig is null and org.require_signature then
    return private.returned_error('SIGNATURE_REQUIRED', format('%s asks for a signature.', org.name));
  end if;

  -- ── Locks: asset, pending handovers, organization, loan, link; then look again ──
  select a.* into asset from public.assets a
  join public.loans x on x.asset_id = a.id where x.id = link.loan_id for no key update of a;
  perform private.expire_handovers(asset.id);
  perform 1 from public.organizations o where o.id = link.organization_id for key share;
  select x.* into l from public.loans x where x.id = link.loan_id for update;
  select k.* into link from public.loan_links k where k.id = link.id for update;
  if link.used_at is not null then
    return private.returned_error('LINK_USED', 'This was already signed.');
  end if;
  if link.revoked_at is not null or l.asset_id <> asset.id
     or not ((link.kind = 'out' and l.status in ('approved', 'ready')) or (link.kind = 'back' and l.status = 'out')) then
    return private.returned_error('LINK_INVALID', 'This link does not work any more. Ask for a new one.');
  end if;
  if link.kind = 'out' and (asset.archived_at is not null or asset.status <> 'available'
       or exists (select 1 from public.handovers h where h.asset_id = asset.id and h.status = 'pending')) then
    return private.returned_error('LOAN_STATE', format('This item cannot be handed out right now. Please ask %s.',
      coalesce(private.member_name(link.created_by_member_id), org.name)));
  end if;

  -- ── Record ──
  insert into public.loan_signatures (organization_id, loan_id, link_id, kind, signed_name, signature, condition, note, signed_at)
  values (l.organization_id, l.id, link.id, link.kind, v_name, v_sig, v_cond::public.asset_condition, v_note, now());
  update public.loan_links set used_at = now() where id = link.id;
  perform private.move_guest_loan(l, link.kind = 'out', v_cond::public.asset_condition, null, true);
  return jsonb_build_object('signed_at', now());
end;
$$;

-- ══ Early access ══════════════════════════════════════════════════════════════
-- p: {name, email, company, hands_over: [text], team_size, website?}. "website" is a field people do
-- not see: whoever fills it in gets the usual answer and nothing is stored. The answer never says
-- whether an address is known. Asking again corrects the answers until someone has looked at them.
create function public.request_early_access(p jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_name    text;
  v_email   text;
  v_company text;
  v_size    text;
  v_what    text[];
  problem   text;
begin
  if not private.within_rate_limit('early:addr', private.client_address(), 10, interval '1 hour')
     or not private.within_rate_limit('early:all', 'all', 300, interval '1 hour') then
    return private.returned_error('RATE_LIMITED', 'Too many requests right now. Please try again in an hour.');
  end if;
  if p is null or jsonb_typeof(p) <> 'object' or pg_column_size(p) > 8000 then
    return private.returned_error('VALIDATION_FAILED', 'The details could not be read.');
  end if;
  if nullif(btrim(p ->> 'website'), '') is not null then
    return jsonb_build_object('ok', true);
  end if;

  v_name    := nullif(btrim(p ->> 'name'), '');
  v_email   := lower(nullif(btrim(p ->> 'email'), ''));
  v_company := nullif(btrim(p ->> 'company'), '');
  v_size    := p ->> 'team_size';
  if jsonb_typeof(p -> 'hands_over') = 'array' then
    select array_agg(distinct btrim(x)) into v_what from jsonb_array_elements_text(p -> 'hands_over') x where btrim(x) <> '';
  end if;
  problem := case
    when v_name is null or length(v_name) > 120 then 'Please enter your name.'
    when v_email is null or length(v_email) > 254 or v_email !~ '^[^@\s]+@[^@\s]+\.[^@\s]{2,}$' then 'Please enter your work email.'
    when v_company is null or length(v_company) > 160 then 'Please enter your company.'
    when v_what is null or cardinality(v_what) > 10 or exists (select 1 from unnest(v_what) x where length(x) > 60)
      then 'Please choose what you hand over.'
    when v_size is null or v_size not in ('1-3', '4-10', '11-250', '250+') then 'Please choose how many people you are.'
  end;
  if problem is not null then
    return private.returned_error('VALIDATION_FAILED', problem);
  end if;

  -- Past the limit per address the answer stays the same, but nothing changes any more.
  if private.within_rate_limit('early:email', v_email, 10, interval '1 day') then
    insert into public.early_access_requests as r (name, email, company, hands_over, team_size)
    values (v_name, v_email, v_company, v_what, v_size)
    on conflict (lower(email)) do update
      set name = excluded.name, company = excluded.company, hands_over = excluded.hands_over, team_size = excluded.team_size
      where r.status = 'new';
  end if;
  return jsonb_build_object('ok', true);
end;
$$;

-- The privacy policy promises it: a request is deleted after 12 months, unless that person became a
-- customer. It counts from the first request; asking again does not keep the old answers longer.
create function private.delete_old_early_access_requests()
returns integer
language plpgsql
security definer
set search_path = ''
as $$
declare
  deleted integer;
begin
  delete from public.early_access_requests r
  where r.created_at < now() - interval '12 months' and r.status <> 'joined';
  get diagnostics deleted = row_count;
  return deleted;
end;
$$;

-- Once a day where pg_cron is available, like expire-pending-handovers (20261214000001_handovers.sql).
-- If the job cannot be set up, the migration still succeeds: schedule it from the dashboard.
do $$
begin
  if exists (select 1 from pg_catalog.pg_available_extensions where name = 'pg_cron') then
    begin
      if not exists (select 1 from pg_catalog.pg_extension where extname = 'pg_cron') then
        create extension pg_cron with schema pg_catalog;
      end if;
      execute $cron$select cron.schedule('delete-old-early-access-requests', '17 3 * * *',
                                         'select private.delete_old_early_access_requests()')$cron$;
    exception when others then
      raise warning 'pg_cron job delete-old-early-access-requests was not scheduled: %', sqlerrm;
    end;
  end if;
end;
$$;

-- ══ Owner console ═════════════════════════════════════════════════════════════
create function public.is_platform_admin()
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1 from public.platform_admins a join public.profiles p on p.id = a.user_id
    where a.user_id = (select auth.uid()) and p.deleted_at is null);
$$;

create function private.require_platform_admin()
returns void
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
  if not public.is_platform_admin() then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'This page is for the people who run Handover.';
  end if;
end;
$$;

-- Counts per organization, never an item, a person, a photo or a signature. Archived organizations
-- are left out. plan is the tier that applies now, so it always agrees with the limits next to it.
create function public.hq_data()
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
  perform private.require_platform_admin();
  return jsonb_build_object(
    'accounts', coalesce((
      select jsonb_agg(jsonb_build_object(
          'organization_id', o.id,
          'name', o.name,
          'plan', private.effective_tier(o.id),
          'created_at', o.created_at,
          'members', coalesce(m.n, 0),
          'member_limit', private.plan_limit(o.id, 'members'),
          'items', coalesce(a.n, 0),
          'item_limit', private.plan_limit(o.id, 'assets'),
          'handovers', coalesce(h.n, 0),
          'handovers30d', coalesce(h.recent, 0),
          'payment_problem', coalesce(s.status in ('grace_period', 'on_hold'), false),
          'last_activity_at', e.at)
        order by o.created_at desc, o.id)
      from public.organizations o
      left join public.subscriptions s on s.organization_id = o.id
      left join (select x.organization_id as id, count(*) as n from public.organization_members x
                 where x.status = 'active' group by 1) m on m.id = o.id
      left join (select x.organization_id as id, count(*) as n from public.assets x
                 where x.archived_at is null group by 1) a on a.id = o.id
      left join (select x.organization_id as id, count(*) as n,
                        count(*) filter (where x.completed_at > now() - interval '30 days') as recent
                 from public.handovers x where x.status = 'completed' group by 1) h on h.id = o.id
      left join lateral (select x.occurred_at as at from public.asset_history x where x.organization_id = o.id
                         order by x.occurred_at desc limit 1) e on true
      where o.archived_at is null), '[]'::jsonb),
    'requests', coalesce((
      select jsonb_agg(jsonb_build_object('id', r.id, 'name', r.name, 'email', r.email, 'company', r.company,
          'hands_over', r.hands_over, 'team_size', r.team_size, 'status', r.status, 'created_at', r.created_at)
        order by r.created_at desc, r.id)
      from (select * from public.early_access_requests order by created_at desc limit 1000) r), '[]'::jsonb));
end;
$$;

create function public.set_early_access_status(p_id uuid, p_status text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  old_status text;
begin
  perform private.require_platform_admin();
  if p_status is null or p_status not in ('new', 'invited', 'joined', 'declined') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'status must be new, invited, joined or declined.';
  end if;
  select r.status into old_status from public.early_access_requests r where r.id = p_id for update;
  if old_status is null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown request.';
  end if;
  update public.early_access_requests set status = p_status where id = p_id;
  perform private.audit_action(null, 'rpc:set_early_access_status', 'early_access_requests', p_id,
    jsonb_build_object('from', old_status, 'to', p_status));
end;
$$;

-- ══ Privileges ════════════════════════════════════════════════════════════════
revoke all on function private.within_rate_limit(text, text, int, interval), private.client_address(),
  private.returned_error(text, text), private.find_loan_link(text, text, int), private.require_platform_admin(),
  private.delete_old_early_access_requests()
  from public, anon, authenticated;
revoke all on function public.loan_link_view(text), public.sign_loan_link(text, jsonb), public.request_early_access(jsonb),
  public.is_platform_admin(), public.hq_data(), public.set_early_access_status(uuid, text)
  from public, anon, authenticated, service_role;
grant execute on function public.loan_link_view(text), public.sign_loan_link(text, jsonb), public.request_early_access(jsonb)
  to anon, authenticated;
grant execute on function public.is_platform_admin(), public.hq_data(), public.set_early_access_status(uuid, text)
  to authenticated;
