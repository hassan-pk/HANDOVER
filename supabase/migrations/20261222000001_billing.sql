-- Handover — Phase 3: Google Play Billing subscriptions.
--
--   public.billing_products                 catalogue of Play subscription products → plan tier
--   public.billing_events                   append-only log of verifications and RTDN messages
--   public.begin_play_purchase(p_organization_id) → {obfuscated_account_id}          (owner only)
--   public.billing_status(p_organization_id)      → {tier, effective_tier, status, …} (members)
--   private.apply_play_subscription(…)            → applies a verified Play purchase state
--
-- Service-role entry points for the Edge Functions (verify-play-purchase, play-rtdn). PostgREST only
-- exposes `public`, so these are thin wrappers around the private functions, executable by the
-- service role only:
--   public.play_apply_subscription(…), public.play_record_event(…),
--   public.play_account_id(p_organization_id), public.play_account_organization(p_obfuscated_account_id)
--
-- Entitlement rule (private.effective_tier, used by private.plan_limit): an organization has its
-- subscription's tier while the status is active or grace_period, or canceled with
-- current_period_end still in the future (Play keeps a canceled subscription usable until the end
-- of the paid period). Every other case, including a missing row, is the free tier.
--
-- Error codes: NOT_AUTHORIZED, VALIDATION_FAILED, UNKNOWN_PRODUCT, PRODUCT_NOT_AVAILABLE,
-- INVALID_PLAY_STATE, PURCHASE_TOKEN_IN_USE, SUBSCRIPTION_MANAGED_MANUALLY, ORGANIZATION_NOT_FOUND.

-- ══ Products ══════════════════════════════════════════════════════════════════
-- product_id must equal the Play Console subscription product id (one product per row, each with a
-- single auto-renewing base plan). The seeded ids are placeholders: create products with exactly
-- these ids in the Play Console, or update the rows before launch.
create table public.billing_products (
  product_id  text primary key check (product_id ~ '^[a-z0-9][a-z0-9._]{0,98}$'),
  tier        public.plan_tier not null check (tier not in ('free', 'enterprise')),
  period      text not null check (period in ('monthly', 'yearly')),
  active      boolean not null default true,
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now()
);

create trigger billing_products_set_updated_at before update on public.billing_products
  for each row execute function private.set_updated_at();

insert into public.billing_products (product_id, tier, period) values
  ('handover_pro_monthly',      'pro',      'monthly'),
  ('handover_pro_yearly',       'pro',      'yearly'),
  ('handover_business_monthly', 'business', 'monthly'),
  ('handover_business_yearly',  'business', 'yearly');

-- ══ Events ════════════════════════════════════════════════════════════════════
-- One row per verification and per processed RTDN message. message_id is the Pub/Sub message id and
-- makes redelivered messages no-ops. Purchase tokens are stored only as SHA-256 hashes; payloads
-- are redacted (private.billing_redact). Deliberately no foreign key, like audit_logs: the log
-- outlives the organization, and RTDN messages that match no organization are kept too.
create table public.billing_events (
  id                   bigint generated always as identity primary key,
  organization_id      uuid,
  source               text not null check (source in ('play_rtdn', 'verify')),
  event_type           text not null check (length(event_type) between 1 and 80),
  result               text not null check (length(result) between 1 and 80),
  message_id           text check (message_id is null or length(message_id) between 1 and 200),
  purchase_token_hash  text check (purchase_token_hash is null or purchase_token_hash ~ '^[0-9a-f]{64}$'),
  product_id           text,
  play_state           text,
  payload              jsonb not null default '{}'::jsonb,
  created_at           timestamptz not null default now()
);
create unique index billing_events_message_id_uq on public.billing_events (message_id) where message_id is not null;
create index billing_events_org_created_idx on public.billing_events (organization_id, created_at desc);
create index billing_events_token_idx on public.billing_events (purchase_token_hash);

create trigger billing_events_append_only before update or delete on public.billing_events
  for each row execute function private.forbid_mutation();

-- ══ Subscriptions: one Play purchase can entitle at most one organization ═════
create unique index subscriptions_purchase_token_uq on public.subscriptions (purchase_token)
  where purchase_token is not null;

-- ══ Obfuscated account ids ════════════════════════════════════════════════════
-- The Android app passes this id to BillingFlowParams.setObfuscatedAccountId. Play returns it with
-- every purchase, which is how verification and RTDN map a purchase back to its organization and
-- why a token cannot be replayed into another organization. It is HMAC-SHA256(organization id,
-- pepper): opaque, stable, never the raw uuid. Ids are stored so that lookups are indexed. The
-- pepper must never change once purchases exist.
create table private.billing_settings (
  id              boolean primary key default true check (id),
  account_pepper  bytea not null default extensions.gen_random_bytes(32)
);
insert into private.billing_settings default values;

create table private.billing_accounts (
  organization_id        uuid primary key references public.organizations (id) on delete cascade,
  obfuscated_account_id  text not null unique check (obfuscated_account_id ~ '^[0-9a-f]{64}$'),
  created_at             timestamptz not null default now()
);

revoke all on private.billing_settings, private.billing_accounts from public, anon, authenticated;

create function private.billing_account_id(org_id uuid)
returns text
language plpgsql
security definer
set search_path = ''
as $$
declare
  account_id text;
begin
  select encode(extensions.hmac(convert_to(org_id::text, 'UTF8'), s.account_pepper, 'sha256'), 'hex')
  into account_id
  from private.billing_settings s;

  insert into private.billing_accounts (organization_id, obfuscated_account_id)
  values (org_id, account_id)
  on conflict (organization_id) do nothing;
  return account_id;
end;
$$;

create function private.billing_account_organization(account_id text)
returns uuid
language sql
stable
security definer
set search_path = ''
as $$
  select a.organization_id from private.billing_accounts a where a.obfuscated_account_id = account_id;
$$;

-- ══ Entitlement ═══════════════════════════════════════════════════════════════
create function private.is_entitled(s public.subscriptions)
returns boolean
language sql
stable
set search_path = ''
as $$
  select s.status in ('active', 'grace_period')
      or (s.status = 'canceled' and s.current_period_end is not null and s.current_period_end > now());
$$;

-- The tier whose limits apply now (first defined in 20261216000001_import_branding; redefined
-- here with the canceled-but-paid-up rule). Lapsed or missing subscriptions are free.
create or replace function private.effective_tier(org_id uuid)
returns public.plan_tier
language sql
stable
security definer
set search_path = ''
as $$
  select coalesce(
    (select s.tier from public.subscriptions s
     where s.organization_id = org_id and private.is_entitled(s)),
    'free'::public.plan_tier);
$$;

create or replace function private.plan_limit(org_id uuid, resource text)
returns int
language sql
stable
security definer
set search_path = ''
as $$
  select case private.effective_tier(org_id)
    when 'free'       then case resource when 'assets' then 25   when 'members' then 3   end
    when 'pro'        then case resource when 'assets' then 250  when 'members' then 10  end
    when 'business'   then case resource when 'assets' then 5000 when 'members' then 250 end
    when 'enterprise' then null
  end;
$$;

-- A subscription managed by sales (Enterprise, or any manual grant) that is currently entitled.
-- Play purchases must not overwrite it.
create function private.is_managed_manually(s public.subscriptions)
returns boolean
language sql
stable
set search_path = ''
as $$
  select (s.provider = 'manual' or s.tier = 'enterprise') and private.is_entitled(s);
$$;

-- ══ Helpers ═══════════════════════════════════════════════════════════════════
-- Removes purchase tokens (any key containing "token", any case) from a payload, recursively.
create function private.billing_redact(payload jsonb)
returns jsonb
language plpgsql
immutable
set search_path = ''
as $$
declare
  k text;
  v jsonb;
  out jsonb;
begin
  case jsonb_typeof(payload)
    when 'object' then
      out := '{}'::jsonb;
      for k, v in select * from jsonb_each(payload) loop
        if lower(k) like '%token%' then
          continue;
        end if;
        out := out || jsonb_build_object(k, private.billing_redact(v));
      end loop;
      return out;
    when 'array' then
      select coalesce(jsonb_agg(private.billing_redact(e) order by i), '[]'::jsonb)
      into out
      from jsonb_array_elements(payload) with ordinality as t(e, i);
      return out;
    else
      return payload;
  end case;
end;
$$;

-- Play SubscriptionPurchaseV2.subscriptionState → subscription_status. null = leave unchanged
-- (pending payment). Unknown states raise INVALID_PLAY_STATE.
create function private.play_state_status(play_state text)
returns public.subscription_status
language plpgsql
immutable
set search_path = ''
as $$
begin
  case play_state
    when 'SUBSCRIPTION_STATE_ACTIVE'          then return 'active'::public.subscription_status;
    when 'SUBSCRIPTION_STATE_IN_GRACE_PERIOD' then return 'grace_period'::public.subscription_status;
    when 'SUBSCRIPTION_STATE_ON_HOLD'         then return 'on_hold'::public.subscription_status;
    when 'SUBSCRIPTION_STATE_PAUSED'          then return 'paused'::public.subscription_status;
    when 'SUBSCRIPTION_STATE_CANCELED'        then return 'canceled'::public.subscription_status;
    when 'SUBSCRIPTION_STATE_EXPIRED'         then return 'expired'::public.subscription_status;
    when 'SUBSCRIPTION_STATE_PENDING', 'SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED' then return null;
    else
      raise exception 'INVALID_PLAY_STATE' using errcode = 'P0001',
        detail = format('Unsupported subscription state %s.', coalesce(play_state, 'null'));
  end case;
end;
$$;

create function private.billing_state(org_id uuid)
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
  select jsonb_build_object(
    'organization_id', org_id,
    'tier', coalesce(s.tier, 'free'),
    'status', coalesce(s.status, 'active'),
    'provider', coalesce(s.provider, 'none'),
    'product_id', s.product_id,
    'current_period_end', s.current_period_end,
    'effective_tier', private.effective_tier(org_id))
  from (select 1) one
  left join public.subscriptions s on s.organization_id = org_id;
$$;

-- Serializes work on one Pub/Sub message id and reports whether it was already processed.
create function private.billing_message_seen(p_message_id text)
returns boolean
language plpgsql
security definer
set search_path = ''
as $$
begin
  if p_message_id is null then
    return false;
  end if;
  perform pg_advisory_xact_lock(hashtextextended('billing_events:' || p_message_id, 0));
  return exists (select 1 from public.billing_events e where e.message_id = p_message_id);
end;
$$;

-- ══ Record an event without applying anything ═════════════════════════════════
-- For RTDN messages that change nothing (test notifications, unmatched purchases, other packages).
-- Returns false when the message id was already recorded.
create function private.record_billing_event(
  p_organization_id uuid, p_source text, p_event_type text, p_result text,
  p_message_id text default null, p_purchase_token text default null,
  p_product_id text default null, p_play_state text default null, p_payload jsonb default '{}'::jsonb)
returns boolean
language plpgsql
security definer
set search_path = ''
as $$
begin
  if private.billing_message_seen(p_message_id) then
    return false;
  end if;
  insert into public.billing_events (organization_id, source, event_type, result, message_id,
    purchase_token_hash, product_id, play_state, payload)
  values (p_organization_id, p_source, p_event_type, p_result, p_message_id,
    case when p_purchase_token is not null then private.sha256_hex(p_purchase_token) end,
    p_product_id, p_play_state, private.billing_redact(coalesce(p_payload, '{}'::jsonb)));
  return true;
end;
$$;

-- ══ Apply a verified Play subscription state ══════════════════════════════════
-- Called only after the Edge Function has fetched the purchase from the Play Developer API and
-- matched it to the organization. Idempotent: applying the same state again changes nothing but
-- the event log; a repeated message id is a no-op ({"result":"duplicate"}).
--
-- Results: applied | pending (payment pending: no change) | ignored_stale_token (a lapsed state for
-- a token that is no longer the organization's current purchase, e.g. after an upgrade) | duplicate.
create function private.apply_play_subscription(
  org uuid, product_id text, purchase_token text, play_state text, expiry timestamptz,
  purchased_by uuid, source text default 'verify', event_type text default null,
  message_id text default null, payload jsonb default '{}'::jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  product     public.billing_products;
  sub         public.subscriptions;
  new_status  public.subscription_status;
  outcome     text := 'applied'::text;
  incoming_entitled boolean;
begin
  if source is null or source not in ('verify', 'play_rtdn') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown event source.';
  end if;
  if purchase_token is null or length(purchase_token) not between 1 and 4096 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Invalid purchase token.';
  end if;

  -- Lock the organization first: concurrent verifications and notifications for it run in order.
  perform 1 from public.organizations o where o.id = org for update;
  if not found then
    raise exception 'ORGANIZATION_NOT_FOUND' using errcode = 'P0001';
  end if;

  if private.billing_message_seen(message_id) then
    return private.billing_state(org) || jsonb_build_object('result', 'duplicate');
  end if;

  select p.* into product from public.billing_products p where p.product_id = apply_play_subscription.product_id;
  if product.product_id is null then
    raise exception 'UNKNOWN_PRODUCT' using errcode = 'P0001', detail = 'The product is not in billing_products.';
  end if;
  -- Retired products keep renewing for existing subscribers (RTDN), but cannot be bought anew.
  if source = 'verify' and not product.active then
    raise exception 'PRODUCT_NOT_AVAILABLE' using errcode = 'P0001', detail = 'The product is no longer sold.';
  end if;

  new_status := private.play_state_status(play_state);

  if exists (select 1 from public.subscriptions s
             where s.purchase_token = apply_play_subscription.purchase_token and s.organization_id <> org) then
    raise exception 'PURCHASE_TOKEN_IN_USE' using errcode = 'P0001',
      detail = 'This purchase is already linked to another organization.';
  end if;

  select s.* into sub from public.subscriptions s where s.organization_id = org for update;

  if new_status is null then
    outcome := 'pending';
  else
    if sub.id is not null and private.is_managed_manually(sub) then
      raise exception 'SUBSCRIPTION_MANAGED_MANUALLY' using errcode = 'P0001',
        detail = 'This organization''s plan is managed by sales.';
    end if;

    incoming_entitled := new_status in ('active', 'grace_period')
      or (new_status = 'canceled' and expiry is not null and expiry > now());

    if sub.id is not null and sub.purchase_token is not null
       and sub.purchase_token <> apply_play_subscription.purchase_token
       and not incoming_entitled and private.is_entitled(sub) then
      -- A lapsed or replaced purchase must not downgrade the purchase that superseded it.
      outcome := 'ignored_stale_token';
    else
      insert into public.subscriptions as s (organization_id, tier, status, provider, product_id,
        purchase_token, purchased_by, current_period_end)
      values (org, product.tier, new_status, 'google_play', product.product_id,
        apply_play_subscription.purchase_token, purchased_by, expiry)
      on conflict (organization_id) do update set
        tier = excluded.tier,
        status = excluded.status,
        provider = excluded.provider,
        product_id = excluded.product_id,
        purchase_token = excluded.purchase_token,
        purchased_by = coalesce(excluded.purchased_by,
          case when s.purchase_token = excluded.purchase_token then s.purchased_by end),
        current_period_end = excluded.current_period_end;
    end if;
  end if;

  insert into public.billing_events (organization_id, source, event_type, result, message_id,
    purchase_token_hash, product_id, play_state, payload)
  values (org, source, coalesce(event_type, source), outcome, message_id,
    private.sha256_hex(purchase_token), product.product_id, play_state,
    private.billing_redact(coalesce(payload, '{}'::jsonb)));

  return private.billing_state(org) || jsonb_build_object('result', outcome);
end;
$$;

-- ══ App RPCs ══════════════════════════════════════════════════════════════════
-- Step 1 of an in-app purchase: the owner asks for the id to pass to setObfuscatedAccountId.
create function public.begin_play_purchase(p_organization_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  me  public.organization_members;
  sub public.subscriptions;
begin
  if (select auth.uid()) is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to subscribe.';
  end if;
  me := private.current_member(p_organization_id);
  if me.id is null or me.role <> 'owner' then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Only the owner can manage the subscription.';
  end if;
  select s.* into sub from public.subscriptions s where s.organization_id = p_organization_id;
  if sub.id is not null and private.is_managed_manually(sub) then
    raise exception 'SUBSCRIPTION_MANAGED_MANUALLY' using errcode = 'P0001',
      detail = 'This organization''s plan is managed by sales.';
  end if;
  return jsonb_build_object('obfuscated_account_id', private.billing_account_id(p_organization_id));
end;
$$;

-- The plan as members see it, with the tier whose limits currently apply.
create function public.billing_status(p_organization_id uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  me public.organization_members;
begin
  me := private.current_member(p_organization_id);
  if me.id is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Not a member of this organization.';
  end if;
  return private.billing_state(p_organization_id) || jsonb_build_object(
    'can_manage', me.role = 'owner',
    'members_limit', private.plan_limit(p_organization_id, 'members'),
    'assets_limit', private.plan_limit(p_organization_id, 'assets'));
end;
$$;

-- ══ Service-role wrappers (PostgREST exposes only `public`) ═══════════════════
create function public.play_apply_subscription(
  p_organization_id uuid, p_product_id text, p_purchase_token text, p_play_state text,
  p_expiry timestamptz, p_purchased_by uuid, p_source text, p_event_type text,
  p_message_id text default null, p_payload jsonb default '{}'::jsonb)
returns jsonb
language sql
set search_path = ''
as $$
  select private.apply_play_subscription(p_organization_id, p_product_id, p_purchase_token,
    p_play_state, p_expiry, p_purchased_by, p_source, p_event_type, p_message_id, p_payload);
$$;

create function public.play_record_event(
  p_organization_id uuid, p_source text, p_event_type text, p_result text,
  p_message_id text default null, p_purchase_token text default null,
  p_product_id text default null, p_play_state text default null, p_payload jsonb default '{}'::jsonb)
returns boolean
language sql
set search_path = ''
as $$
  select private.record_billing_event(p_organization_id, p_source, p_event_type, p_result,
    p_message_id, p_purchase_token, p_product_id, p_play_state, p_payload);
$$;

create function public.play_account_id(p_organization_id uuid)
returns text
language sql
set search_path = ''
as $$
  select private.billing_account_id(p_organization_id);
$$;

create function public.play_account_organization(p_obfuscated_account_id text)
returns uuid
language sql
stable
set search_path = ''
as $$
  select private.billing_account_organization(p_obfuscated_account_id);
$$;

-- ══ Row-level security and privileges ═════════════════════════════════════════
alter table public.billing_products enable row level security;
alter table public.billing_events   enable row level security;
revoke all on public.billing_products, public.billing_events from anon, authenticated, service_role;

grant select on public.billing_products to authenticated;
create policy billing_products_select on public.billing_products for select to authenticated
  using (true);

grant select on public.billing_events to authenticated;
create policy billing_events_select on public.billing_events for select to authenticated
  using (organization_id in (select private.org_ids_with_role('{owner}')));

grant select, insert, update on public.billing_products to service_role;
grant select, insert on public.billing_events to service_role;

revoke all on function
  private.billing_account_id(uuid), private.billing_account_organization(text),
  private.is_entitled(public.subscriptions), private.effective_tier(uuid),
  private.is_managed_manually(public.subscriptions), private.billing_redact(jsonb),
  private.play_state_status(text), private.billing_state(uuid),
  private.billing_message_seen(text),
  private.record_billing_event(uuid, text, text, text, text, text, text, text, jsonb),
  private.apply_play_subscription(uuid, text, text, text, timestamptz, uuid, text, text, text, jsonb)
  from public;
grant execute on function private.effective_tier(uuid) to authenticated, service_role;
grant execute on function
  private.billing_account_id(uuid), private.billing_account_organization(text),
  private.record_billing_event(uuid, text, text, text, text, text, text, text, jsonb),
  private.apply_play_subscription(uuid, text, text, text, timestamptz, uuid, text, text, text, jsonb)
  to service_role;

revoke all on function
  public.begin_play_purchase(uuid), public.billing_status(uuid),
  public.play_apply_subscription(uuid, text, text, text, timestamptz, uuid, text, text, text, jsonb),
  public.play_record_event(uuid, text, text, text, text, text, text, text, jsonb),
  public.play_account_id(uuid), public.play_account_organization(text)
  from public, anon, authenticated, service_role;
grant execute on function public.begin_play_purchase(uuid), public.billing_status(uuid) to authenticated;
grant execute on function
  public.play_apply_subscription(uuid, text, text, text, timestamptz, uuid, text, text, text, jsonb),
  public.play_record_event(uuid, text, text, text, text, text, text, text, jsonb),
  public.play_account_id(uuid), public.play_account_organization(text)
  to service_role;
