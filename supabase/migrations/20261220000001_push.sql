-- Handover — Phase 2: push notifications (FCM) and receipt follow-ups.
--
--   device_tokens                                    FCM registration tokens, one row per app install
--   register_device_token(p_token, p_platform, p_app_version) → void   (signed-in users)
--   unregister_device_token(p_token)                 → void           (signed-in users)
--   receipt_branding(p_organization_id)              → jsonb          (service role: receipt generator)
--   notify_receipt_ready(p_handover_id)              → int            (service role: receipt generator)
--   Optional pg_net wiring of the generate-receipt and send-push Edge Functions (Supabase Vault).
--
-- Error codes: NOT_AUTHORIZED, VALIDATION_FAILED, HANDOVER_NOT_FOUND.
--
-- Supabase grants ALL on new public tables and functions to anon, authenticated and service_role by
-- default, so every object below revokes those grants first and grants back only what it needs.

-- ══ device_tokens ═════════════════════════════════════════════════════════════

create table public.device_tokens (
  id           uuid primary key default gen_random_uuid(),
  user_id      uuid not null default auth.uid() references public.profiles (id) on delete cascade,
  fcm_token    text not null unique check (fcm_token ~ '^[A-Za-z0-9_:.-]+$' and length(fcm_token) <= 4096),
  platform     text not null check (platform in ('android', 'web')),
  app_version  text check (app_version is null or length(app_version) <= 40),
  created_at   timestamptz not null default now(),
  updated_at   timestamptz not null default now()
);
create index device_tokens_user_idx on public.device_tokens (user_id, updated_at desc);

comment on table public.device_tokens is
  'FCM registration tokens. A token belongs to the user who registered it last; send-push reads them '
  'with the service role and deletes tokens that FCM reports as unregistered.';

create trigger device_tokens_set_updated_at before update on public.device_tokens
  for each row execute function private.set_updated_at();

alter table public.device_tokens enable row level security;

revoke all on public.device_tokens from public, anon, authenticated, service_role;
grant select, insert, delete on public.device_tokens to authenticated;
grant update (platform, app_version) on public.device_tokens to authenticated;
-- send-push: read a recipient's tokens and remove the ones FCM rejects.
grant select, delete on public.device_tokens to service_role;

-- Users see and manage only their own tokens. Registering goes through register_device_token, which
-- also takes over a token that another account registered earlier on the same device.
create policy device_tokens_select on public.device_tokens for select to authenticated
  using (user_id = (select auth.uid()));
create policy device_tokens_insert on public.device_tokens for insert to authenticated
  with check (user_id = (select auth.uid()));
create policy device_tokens_update on public.device_tokens for update to authenticated
  using (user_id = (select auth.uid()))
  with check (user_id = (select auth.uid()));
create policy device_tokens_delete on public.device_tokens for delete to authenticated
  using (user_id = (select auth.uid()));

-- ── register_device_token ─────────────────────────────────────────────────────
-- Upsert on the token. A token registered by another user (sign-out without unregister, then a
-- different account signs in on the same device) moves to the caller, so pushes follow the person
-- who is signed in. Each user keeps at most 10 tokens; the least recently registered are dropped.
create function public.register_device_token(p_token text, p_platform text, p_app_version text default null)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller    uuid := auth.uid();
  v_token   text := trim(p_token);
  v_version text := nullif(trim(p_app_version), '');
begin
  if caller is null or not exists (select 1 from public.profiles p where p.id = caller) then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to register for notifications.';
  end if;
  if v_token is null or v_token !~ '^[A-Za-z0-9_:.-]+$' or length(v_token) > 4096 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'p_token must be an FCM registration token.';
  end if;
  if p_platform is null or p_platform not in ('android', 'web') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'p_platform must be android or web.';
  end if;
  if length(v_version) > 40 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'p_app_version must be at most 40 characters.';
  end if;

  insert into public.device_tokens (user_id, fcm_token, platform, app_version)
  values (caller, v_token, p_platform, v_version)
  on conflict (fcm_token) do update
    set user_id = excluded.user_id, platform = excluded.platform, app_version = excluded.app_version,
        updated_at = now();

  delete from public.device_tokens t
  where t.user_id = caller
    and t.id not in (select k.id from public.device_tokens k where k.user_id = caller
                     order by k.updated_at desc, k.id limit 10);
end;
$$;

-- ── unregister_device_token ───────────────────────────────────────────────────
-- Removes the caller's own token (sign-out). Unknown tokens and other users' tokens are ignored.
create function public.unregister_device_token(p_token text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
  if auth.uid() is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to manage notifications.';
  end if;
  delete from public.device_tokens t where t.fcm_token = trim(p_token) and t.user_id = auth.uid();
end;
$$;

-- ══ Receipts ══════════════════════════════════════════════════════════════════

-- One definition of "what branding to render", shared by the members' RPC and the receipt generator:
-- branding is enabled only while the effective tier is paid.
create function private.branding_json(org_id uuid)
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
  select jsonb_build_object(
    'organization_id', o.id,
    'tier', t.tier,
    'enabled', t.tier <> 'free',
    'logo_path', o.logo_path,
    'brand_color', o.brand_color)
  from public.organizations o
  cross join lateral (select private.effective_tier(o.id) as tier) t
  where o.id = org_id;
$$;

create or replace function public.organization_branding(p_organization_id uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
  if auth.uid() is null or p_organization_id is null
     or p_organization_id not in (select private.member_org_ids()) then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'You are not a member of this organization.';
  end if;
  return private.branding_json(p_organization_id);
end;
$$;

-- The same answer for the receipt generator, which has no user (service role only).
create function public.receipt_branding(p_organization_id uuid)
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
  select private.branding_json(p_organization_id);
$$;

-- Tells the parties of a handover that its receipt PDF is ready (type receipt_ready). Called by the
-- receipt generator after it records receipt_path. Idempotent: a party that already has a
-- receipt_ready notification for this handover gets no second one. Only active members are notified.
-- Returns the number of notifications created.
create function public.notify_receipt_ready(p_handover_id uuid)
returns int
language plpgsql
security definer
set search_path = ''
as $$
declare
  h         public.handovers;
  asset     public.assets;
  recipient uuid;
  created   int := 0;
begin
  -- Only the handover row is locked (like cancel_handover), so concurrent calls serialize here.
  select x.* into h from public.handovers x where x.id = p_handover_id for update;
  if h.id is null then
    raise exception 'HANDOVER_NOT_FOUND' using errcode = 'P0001', detail = 'Handover not found.';
  end if;
  if h.receipt_path is null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'This handover has no receipt yet.';
  end if;
  select a.* into asset from public.assets a where a.id = h.asset_id;

  for recipient in
    select m.id from public.organization_members m
    where m.id in (h.sender_member_id, h.receiver_member_id)
      and m.organization_id = h.organization_id and m.status = 'active'
    order by m.id
  loop
    continue when exists (
      select 1 from public.notifications n
      where n.recipient_member_id = recipient and n.type = 'receipt_ready'
        and n.data ->> 'handover_id' = h.id::text);
    perform private.notify(h.organization_id, recipient, 'receipt_ready',
      case when h.status = 'completed' then 'Receipt ready' else 'Rejection record ready' end,
      case when h.status = 'completed'
        then format('Receipt %s for %s (%s) is ready.', h.receipt_number, asset.name, asset.asset_tag)
        else format('The record of the rejected handover of %s (%s) is ready.', asset.name, asset.asset_tag)
      end,
      jsonb_strip_nulls(jsonb_build_object('handover_id', h.id, 'asset_id', h.asset_id,
                                           'receipt_number', h.receipt_number)));
    created := created + 1;
  end loop;
  return created;
end;
$$;

comment on column public.notifications.type is
  'handover_request | return_request | handover_completed | handover_rejected | handover_cancelled | '
  'handover_expired | receipt_ready';

-- ══ Privileges ════════════════════════════════════════════════════════════════

revoke all on function private.branding_json(uuid) from public, anon, authenticated, service_role;
revoke all on function public.register_device_token(text, text, text) from public, anon, authenticated, service_role;
revoke all on function public.unregister_device_token(text) from public, anon, authenticated, service_role;
revoke all on function public.receipt_branding(uuid) from public, anon, authenticated, service_role;
revoke all on function public.notify_receipt_ready(uuid) from public, anon, authenticated, service_role;

grant execute on function public.register_device_token(text, text, text) to authenticated;
grant execute on function public.unregister_device_token(text) to authenticated;
grant execute on function public.receipt_branding(uuid) to service_role;
grant execute on function public.notify_receipt_ready(uuid) to service_role;

-- ══ Optional: call the Edge Functions from the database (pg_net + Supabase Vault) ══
-- An alternative to Dashboard Database Webhooks (docs/api/push.md, docs/api/receipts.md). Nothing
-- here holds a secret: the functions URL and the webhook secrets are read from Vault when a request
-- is made, and the triggers do nothing until these Vault secrets exist:
--   handover_functions_url   https://<project-ref>.supabase.co/functions/v1
--   receipt_webhook_secret   same value as the generate-receipt RECEIPT_WEBHOOK_SECRET
--   push_webhook_secret      same value as the send-push PUSH_WEBHOOK_SECRET
-- Created only where pg_net and Vault are available (hosted Supabase); local test databases have
-- neither, and the migration still succeeds. The function bodies are created with EXECUTE so that no
-- function in a database without pg_net/Vault references their relations. A failed call never fails
-- the transaction that caused it.
do $$
begin
  if not exists (select 1 from pg_catalog.pg_namespace where nspname = 'vault')
     or not exists (select 1 from pg_catalog.pg_available_extensions where name = 'pg_net') then
    return;
  end if;
  begin
    if not exists (select 1 from pg_catalog.pg_extension where extname = 'pg_net') then
      create extension pg_net;
    end if;

    execute $fn$
      create function private.call_edge_function(fn text, secret_name text, payload jsonb)
      returns void
      language plpgsql
      security definer
      set search_path = ''
      as $body$
      declare
        base   text;
        secret text;
      begin
        select s.decrypted_secret into base from vault.decrypted_secrets s where s.name = 'handover_functions_url';
        select s.decrypted_secret into secret from vault.decrypted_secrets s where s.name = secret_name;
        if base is null or secret is null then
          return;
        end if;
        perform net.http_post(
          url := rtrim(base, '/') || '/' || fn,
          body := payload,
          headers := jsonb_build_object('Content-Type', 'application/json', 'x-webhook-secret', secret),
          timeout_milliseconds := 10000);
      exception when others then
        raise warning 'Edge Function % was not called: %', fn, sqlerrm;
      end;
      $body$
    $fn$;

    execute $fn$
      create function private.request_receipt()
      returns trigger
      language plpgsql
      security definer
      set search_path = ''
      as $body$
      begin
        perform private.call_edge_function('generate-receipt', 'receipt_webhook_secret',
          jsonb_build_object('handover_id', new.id));
        return null;
      end;
      $body$
    $fn$;

    execute $fn$
      create function private.request_push()
      returns trigger
      language plpgsql
      security definer
      set search_path = ''
      as $body$
      begin
        perform private.call_edge_function('send-push', 'push_webhook_secret',
          jsonb_build_object('notification_id', new.id));
        return null;
      end;
      $body$
    $fn$;

    execute 'revoke all on function private.call_edge_function(text, text, jsonb), private.request_receipt(), '
            'private.request_push() from public, anon, authenticated, service_role';
    execute $t$
      create trigger handovers_request_receipt after update of status on public.handovers
        for each row when (old.status is distinct from new.status and new.status in ('completed', 'rejected'))
        execute function private.request_receipt()
    $t$;
    execute $t$
      create trigger notifications_request_push after insert on public.notifications
        for each row execute function private.request_push()
    $t$;
  exception when others then
    raise warning 'pg_net wiring of the Edge Functions was not set up: %', sqlerrm;
  end;
end;
$$;
