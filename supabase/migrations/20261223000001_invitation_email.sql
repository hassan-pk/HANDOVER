-- Handover — invitation emails, resend, a public invitation preview and sign-up by invitation.
--
--   organization_invitations.email_status / email_error / email_queued_at / email_sent_at /
--     email_send_count                    delivery state of the invitation email (owners and admins read it)
--   create_invitation(...)               → unchanged result; now also queues the invitation email
--   resend_invitation(p_invitation_id)   → {invitation_id, token, expires_at, email_status}  (owner/admin)
--   invitation_public_preview(p_token)   → {status, organization_name, invited_by_name, role, email_masked, expires_at}
--                                          (anon and signed-in: the web landing page and the app's join screen)
--   invitation_email_context(p_invitation_id, p_token) → jsonb   (service role: send-invitation-email)
--   record_invitation_email(p_invitation_id, p_status, p_error, p_message_id) → void   (service role)
--   invitation_signup_check(p_token)     → jsonb   (service role: accept-invitation-signup)
--   accept_invitation_for_user(p_token, p_user_id) → {organization_id, member_id}   (service role)
--
-- The raw token exists only inside create_invitation / resend_invitation (and in the email). It is
-- handed to the send-invitation-email Edge Function through pg_net, exactly like the receipt trigger
-- of 20261220000001_push.sql: the functions URL and a shared secret are read from Supabase Vault
--   handover_functions_url   https://<project-ref>.supabase.co/functions/v1   (shared with receipts)
--   invite_webhook_secret    same value as the function secret INVITE_WEBHOOK_SECRET
-- pg_net keeps the request (and so the token) in net.http_request_queue only until it is sent; the
-- function's answer, which pg_net stores in net._http_response, never contains the token. Nothing
-- else stores or logs it. An email problem never fails the invitation: without pg_net/Vault (or the
-- secrets) the invitation is created with email_status = 'not_configured'.
--
-- Error codes: NOT_AUTHORIZED, VALIDATION_FAILED, INVITATION_INVALID, INVITATION_EXPIRED,
-- RATE_LIMITED (plus those of create_invitation / accept_invitation).
--
-- Supabase grants ALL on new public functions to anon, authenticated and service_role by default, so
-- every function below revokes those grants first and grants back only what it needs.

-- ══ Columns ═══════════════════════════════════════════════════════════════════

alter table public.organization_invitations
  add column email_status     text check (email_status in ('queued', 'sent', 'failed', 'not_configured')),
  add column email_error      text check (email_error is null or email_error ~ '^[A-Z0-9_]{1,64}$'),
  add column email_queued_at  timestamptz,
  add column email_sent_at    timestamptz,
  add column email_send_count int not null default 0 check (email_send_count >= 0),
  -- accept-invitation-signup attempts, for its rate limit (a fixed one-hour window).
  add column signup_attempts      int not null default 0 check (signup_attempts >= 0),
  add column signup_window_start  timestamptz;

comment on column public.organization_invitations.email_status is
  'Delivery of the invitation email: queued (handed to send-invitation-email), sent (accepted by the '
  'email provider), failed (see email_error), not_configured (email is not set up on this project). '
  'Null for invitations created before invitation emails existed.';
comment on column public.organization_invitations.email_error is
  'Machine-readable reason of the last failure, e.g. RESEND_NOT_CONFIGURED, RESEND_HTTP_422, '
  'EMAIL_WEBHOOK_NOT_CONFIGURED. Never contains the token or provider responses.';

-- Owners and admins read the delivery state (same RLS policy as the rest of the row).
grant select (email_status, email_error, email_queued_at, email_sent_at, email_send_count)
  on public.organization_invitations to authenticated;

-- ══ Queueing the email ═══════════════════════════════════════════════════════

-- Hands {invitation_id, token} to send-invitation-email. Returns 'queued', or 'not_configured' when
-- pg_net, Vault or one of the two Vault secrets is missing. This default version (no pg_net) always
-- answers 'not_configured'; the block at the end of this file replaces it where pg_net and Vault
-- exist. Never raises.
create function private.invitation_email_request(p_invitation_id uuid, p_token text)
returns text
language sql
security definer
set search_path = ''
as $$
  select 'not_configured'::text;
$$;

-- Queues the email of an invitation and records the outcome on the row. Never raises: an email
-- problem must not fail the invitation.
create function private.queue_invitation_email(p_invitation_id uuid, p_token text)
returns text
language plpgsql
security definer
set search_path = ''
as $$
declare
  outcome text;
begin
  begin
    outcome := private.invitation_email_request(p_invitation_id, p_token);
  exception when others then
    raise warning 'invitation email was not queued: %', sqlerrm;
    outcome := 'failed';
  end;

  update public.organization_invitations i
  set email_status = case when outcome = 'queued' then 'queued'
                          when outcome = 'not_configured' then 'not_configured'
                          else 'failed' end,
      email_error = case when outcome = 'queued' then null
                         when outcome = 'not_configured' then 'EMAIL_WEBHOOK_NOT_CONFIGURED'
                         else 'EMAIL_QUEUE_FAILED' end,
      email_queued_at = now(),
      email_sent_at = null,
      email_send_count = i.email_send_count + 1
  where i.id = p_invitation_id;

  return outcome;
end;
$$;

-- ══ create_invitation: unchanged contract, now also emails ════════════════════

create or replace function public.create_invitation(
  p_organization_id uuid,
  p_email text,
  p_role public.member_role default 'member',
  p_department_id uuid default null
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller       uuid := auth.uid();
  inviter      public.organization_members;
  norm_email   text := lower(trim(p_email));
  raw_token    text;
  inv_id       uuid;
  inv_expires  timestamptz := now() + interval '7 days';
  member_limit int;
  used         int;
  revoked_id   uuid;
  email_state  text;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to invite members.';
  end if;

  inviter := private.current_member(p_organization_id);
  if inviter.id is null or inviter.role not in ('owner', 'admin') then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners and admins can invite members.';
  end if;

  if p_role is null or p_role = 'owner' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Invitations cannot grant the owner role.';
  end if;

  if norm_email is null or norm_email !~ '^[^@\s]+@[^@\s]+\.[^@\s]+$' or length(norm_email) > 254 then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Enter a valid email address.';
  end if;

  if p_department_id is not null and not exists (
    select 1 from public.departments d
    where d.id = p_department_id and d.organization_id = p_organization_id and d.archived_at is null
  ) then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'Unknown department.';
  end if;

  -- Serialize invitation and membership changes per organization so the plan limit holds.
  perform 1 from public.organizations o where o.id = p_organization_id for update;

  if exists (
    select 1
    from public.organization_members m
    join public.profiles p on p.id = m.user_id
    where m.organization_id = p_organization_id and m.status = 'active' and lower(p.email) = norm_email
  ) then
    raise exception 'ALREADY_MEMBER' using errcode = 'P0001', detail = 'This person is already a member.';
  end if;

  -- Pending invitations past their expiry no longer hold a seat.
  update public.organization_invitations i
  set status = 'expired'
  where i.organization_id = p_organization_id and i.status = 'pending' and i.expires_at <= now();

  -- Re-invite: the previous pending invitation for this address is revoked.
  update public.organization_invitations i
  set status = 'revoked'
  where i.organization_id = p_organization_id and i.status = 'pending' and lower(i.email) = norm_email
  returning i.id into revoked_id;

  member_limit := private.plan_limit(p_organization_id, 'members');
  if member_limit is not null then
    select
      (select count(*) from public.organization_members m
       where m.organization_id = p_organization_id and m.status = 'active')
      + (select count(*) from public.organization_invitations i
         where i.organization_id = p_organization_id and i.status = 'pending')
    into used;
    if used >= member_limit then
      raise exception 'PLAN_LIMIT_REACHED' using errcode = 'P0001',
        detail = format('Your plan allows %s members, including pending invitations.', member_limit);
    end if;
  end if;

  raw_token := private.random_token(24);

  insert into public.organization_invitations
    (organization_id, email, role, department_id, token_hash, status, invited_by, expires_at)
  values
    (p_organization_id, norm_email, p_role, p_department_id, private.sha256_hex(raw_token), 'pending', inviter.id, inv_expires)
  returning id into inv_id;

  perform private.audit_action(p_organization_id, 'rpc:create_invitation', 'organization_invitations', inv_id,
    jsonb_build_object('email', norm_email, 'role', p_role, 'department_id', p_department_id,
                       'revoked_invitation_id', revoked_id));

  email_state := private.queue_invitation_email(inv_id, raw_token);

  return jsonb_build_object('invitation_id', inv_id, 'token', raw_token, 'expires_at', inv_expires,
                            'email_status', email_state);
end;
$$;

-- ══ resend_invitation ════════════════════════════════════════════════════════
-- Sends a pending invitation again. The token is not stored, so it cannot be re-sent: a new token is
-- issued (the old link stops working) and the invitation gets a fresh 7-day expiry. At most once a
-- minute per invitation. An expired pending invitation can be resent; it does not take a new seat
-- (it is still the same invitation), but the plan limit is checked again because expired
-- invitations stop counting.
create function public.resend_invitation(p_invitation_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller       uuid := auth.uid();
  inv          public.organization_invitations;
  me           public.organization_members;
  raw_token    text;
  inv_expires  timestamptz := now() + interval '7 days';
  member_limit int;
  used         int;
  email_state  text;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to resend invitations.';
  end if;

  select i.* into inv from public.organization_invitations i where i.id = p_invitation_id;
  -- Unknown ids and other organizations' invitations are not distinguished.
  if inv.id is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners and admins can resend invitations.';
  end if;
  me := private.current_member(inv.organization_id);
  if me.id is null or me.role not in ('owner', 'admin') then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Only owners and admins can resend invitations.';
  end if;

  -- Same lock order as create_invitation: organization, then the invitation.
  perform 1 from public.organizations o where o.id = inv.organization_id for update;
  select i.* into inv from public.organization_invitations i where i.id = p_invitation_id for update;

  if inv.status <> 'pending' then
    raise exception 'INVITATION_INVALID' using errcode = 'P0001',
      detail = 'Only pending invitations can be resent.';
  end if;

  if inv.email_queued_at is not null and inv.email_queued_at > now() - interval '1 minute' then
    raise exception 'RATE_LIMITED' using errcode = 'P0001',
      detail = 'This invitation was just sent. Wait a minute before sending it again.';
  end if;

  if inv.expires_at <= now() then
    member_limit := private.plan_limit(inv.organization_id, 'members');
    if member_limit is not null then
      select
        (select count(*) from public.organization_members m
         where m.organization_id = inv.organization_id and m.status = 'active')
        + (select count(*) from public.organization_invitations i
           where i.organization_id = inv.organization_id and i.status = 'pending'
             and i.expires_at > now())
      into used;
      if used >= member_limit then
        raise exception 'PLAN_LIMIT_REACHED' using errcode = 'P0001',
          detail = format('Your plan allows %s members, including pending invitations.', member_limit);
      end if;
    end if;
  end if;

  raw_token := private.random_token(24);

  update public.organization_invitations i
  set token_hash = private.sha256_hex(raw_token),
      expires_at = inv_expires
  where i.id = inv.id;

  perform private.audit_action(inv.organization_id, 'rpc:resend_invitation', 'organization_invitations', inv.id,
    jsonb_build_object('email', inv.email, 'previous_expires_at', inv.expires_at, 'expires_at', inv_expires));

  email_state := private.queue_invitation_email(inv.id, raw_token);

  return jsonb_build_object('invitation_id', inv.id, 'token', raw_token, 'expires_at', inv_expires,
                            'email_status', email_state);
end;
$$;

-- ══ invitation_public_preview ════════════════════════════════════════════════
-- What a token holder may see before signing in: the web landing page (/invite/<token>) and the
-- app's join screen while signed out. Callable by anon. It never raises for a bad token, and an
-- unknown token answers exactly like a malformed one ({"status":"invalid"}), so the answer reveals
-- nothing beyond what the token itself grants. Details are returned only while the invitation can be
-- accepted; the address is masked (j•••@example.com).
create function private.mask_email(p_email text)
returns text
language sql
immutable
set search_path = ''
as $$
  select case
    when p_email is null or position('@' in p_email) < 2 then null
    else left(p_email, 1) || '•••' || substr(p_email, position('@' in p_email))
  end;
$$;

create function public.invitation_public_preview(p_token text)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  inv    public.organization_invitations;
  result jsonb;
begin
  if p_token is null or length(p_token) not between 16 and 256 or p_token !~ '^[A-Za-z0-9_-]+$' then
    return jsonb_build_object('status', 'invalid');
  end if;

  select i.* into inv from public.organization_invitations i where i.token_hash = private.sha256_hex(p_token);

  if inv.id is null then
    return jsonb_build_object('status', 'invalid');
  end if;
  if inv.status in ('accepted', 'revoked') then
    return jsonb_build_object('status', inv.status::text);
  end if;
  if inv.status = 'expired' or inv.expires_at <= now() then
    return jsonb_build_object('status', 'expired');
  end if;

  select jsonb_build_object(
    'status', 'pending',
    'organization_name', o.name,
    'invited_by_name', nullif(trim(p.full_name), ''),
    'role', inv.role,
    'email_masked', private.mask_email(inv.email),
    'expires_at', inv.expires_at)
  into result
  from public.organizations o
  left join public.organization_members m on m.id = inv.invited_by
  left join public.profiles p on p.id = m.user_id and p.deleted_at is null
  where o.id = inv.organization_id and o.archived_at is null;

  return coalesce(result, jsonb_build_object('status', 'invalid'));
end;
$$;

-- ══ For send-invitation-email (service role) ═════════════════════════════════
-- The email's content, only for the invitation's current token while it can be accepted. Raises
-- INVITATION_INVALID / INVITATION_EXPIRED otherwise (e.g. revoked or resent before the email went out).
create function public.invitation_email_context(p_invitation_id uuid, p_token text)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  inv    public.organization_invitations;
  result jsonb;
begin
  select i.* into inv from public.organization_invitations i
  where i.id = p_invitation_id and p_token is not null and i.token_hash = private.sha256_hex(p_token);

  if inv.id is null or inv.status not in ('pending', 'expired') then
    raise exception 'INVITATION_INVALID' using errcode = 'P0001', detail = 'This invitation is not valid.';
  end if;
  if inv.status = 'expired' or inv.expires_at <= now() then
    raise exception 'INVITATION_EXPIRED' using errcode = 'P0001', detail = 'This invitation has expired.';
  end if;

  select jsonb_build_object(
    'invitation_id', inv.id,
    'email', inv.email,
    'organization_name', o.name,
    'invited_by_name', nullif(trim(p.full_name), ''),
    'role', inv.role,
    'expires_at', inv.expires_at,
    'send_count', inv.email_send_count)
  into result
  from public.organizations o
  left join public.organization_members m on m.id = inv.invited_by
  left join public.profiles p on p.id = m.user_id and p.deleted_at is null
  where o.id = inv.organization_id;

  return result;
end;
$$;

-- Records what happened to the email. 'sent' and 'failed' are final for this send; a late answer
-- for an older send (the invitation was resent meanwhile) is ignored via p_send_count.
create function public.record_invitation_email(
  p_invitation_id uuid,
  p_status text,
  p_error text default null,
  p_send_count int default null
)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
  if p_status is null or p_status not in ('sent', 'failed', 'not_configured') then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'p_status must be sent, failed or not_configured.';
  end if;
  if p_error is not null and p_error !~ '^[A-Z0-9_]{1,64}$' then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'p_error must be an error code.';
  end if;

  update public.organization_invitations i
  set email_status = p_status,
      email_error = case when p_status = 'sent' then null else coalesce(p_error, 'UNKNOWN') end,
      email_sent_at = case when p_status = 'sent' then now() else null end
  where i.id = p_invitation_id
    and (p_send_count is null or i.email_send_count = p_send_count);
end;
$$;

-- ══ For accept-invitation-signup (service role) ══════════════════════════════
-- Validates a token for a sign-up and counts the attempt (at most 10 an hour per invitation).
-- Returns the invited address and whether an account already uses it. Raises INVITATION_INVALID,
-- INVITATION_EXPIRED or RATE_LIMITED.
create function public.invitation_signup_check(p_token text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  inv          public.organization_invitations;
  existing_id  uuid;
begin
  select i.* into inv from public.organization_invitations i
  where p_token is not null and i.token_hash = private.sha256_hex(p_token)
  for update;

  if inv.id is null or inv.status in ('revoked', 'accepted') then
    raise exception 'INVITATION_INVALID' using errcode = 'P0001', detail = 'This invitation is not valid.';
  end if;
  if inv.status = 'expired' or inv.expires_at <= now() then
    raise exception 'INVITATION_EXPIRED' using errcode = 'P0001', detail = 'This invitation has expired.';
  end if;
  if not exists (select 1 from public.organizations o where o.id = inv.organization_id and o.archived_at is null) then
    raise exception 'INVITATION_INVALID' using errcode = 'P0001', detail = 'This invitation is not valid.';
  end if;

  if inv.signup_window_start is null or inv.signup_window_start <= now() - interval '1 hour' then
    update public.organization_invitations set signup_attempts = 1, signup_window_start = now() where id = inv.id;
  elsif inv.signup_attempts >= 10 then
    raise exception 'RATE_LIMITED' using errcode = 'P0001',
      detail = 'Too many attempts for this invitation. Try again in an hour.';
  else
    update public.organization_invitations set signup_attempts = inv.signup_attempts + 1 where id = inv.id;
  end if;

  select u.id into existing_id from auth.users u where lower(trim(u.email)) = inv.email limit 1;

  return jsonb_build_object(
    'invitation_id', inv.id,
    'organization_id', inv.organization_id,
    'email', inv.email,
    'existing_user_id', existing_id);
end;
$$;

-- Accepts an invitation on behalf of a user the caller (accept-invitation-signup) has just created
-- for the invited address. Runs accept_invitation as that user, so every rule (email match, plan
-- limit, deleted accounts) and the audit trail are exactly those of the app's own call.
create function public.accept_invitation_for_user(p_token text, p_user_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  prev_sub    text := current_setting('request.jwt.claim.sub', true);
  prev_claims text := current_setting('request.jwt.claims', true);
  result      jsonb;
begin
  if p_user_id is null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'p_user_id is required.';
  end if;
  -- auth.uid() reads these settings; both forms are set for the call and then restored.
  perform set_config('request.jwt.claim.sub', p_user_id::text, true);
  perform set_config('request.jwt.claims',
    jsonb_build_object('sub', p_user_id, 'role', 'authenticated')::text, true);
  result := public.accept_invitation(p_token);
  perform set_config('request.jwt.claim.sub', coalesce(prev_sub, ''), true);
  perform set_config('request.jwt.claims', coalesce(prev_claims, ''), true);
  return result;
end;
$$;

-- ══ Privileges ════════════════════════════════════════════════════════════════

revoke all on function private.invitation_email_request(uuid, text) from public, anon, authenticated, service_role;
revoke all on function private.queue_invitation_email(uuid, text) from public, anon, authenticated, service_role;
revoke all on function private.mask_email(text) from public, anon, authenticated, service_role;
revoke all on function public.create_invitation(uuid, text, public.member_role, uuid) from public, anon;
revoke all on function public.resend_invitation(uuid) from public, anon, authenticated, service_role;
revoke all on function public.invitation_public_preview(text) from public, anon, authenticated, service_role;
revoke all on function public.invitation_email_context(uuid, text) from public, anon, authenticated, service_role;
revoke all on function public.record_invitation_email(uuid, text, text, int) from public, anon, authenticated, service_role;
revoke all on function public.invitation_signup_check(text) from public, anon, authenticated, service_role;
revoke all on function public.accept_invitation_for_user(text, uuid) from public, anon, authenticated, service_role;

grant execute on function public.create_invitation(uuid, text, public.member_role, uuid) to authenticated;
grant execute on function public.resend_invitation(uuid) to authenticated;
grant execute on function public.invitation_public_preview(text) to anon, authenticated;
grant execute on function public.invitation_email_context(uuid, text) to service_role;
grant execute on function public.record_invitation_email(uuid, text, text, int) to service_role;
grant execute on function public.invitation_signup_check(text) to service_role;
grant execute on function public.accept_invitation_for_user(text, uuid) to service_role;

-- ══ pg_net + Vault: hand the email to send-invitation-email ═══════════════════
-- Created only where pg_net and Vault are available (hosted Supabase, `supabase start`); elsewhere
-- the default above answers 'not_configured'. Same pattern as the receipt trigger. The function body
-- is created with EXECUTE so that no function in a database without pg_net/Vault references them.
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
      create or replace function private.invitation_email_request(p_invitation_id uuid, p_token text)
      returns text
      language plpgsql
      security definer
      set search_path = ''
      as $body$
      declare
        base   text;
        secret text;
      begin
        select s.decrypted_secret into base from vault.decrypted_secrets s where s.name = 'handover_functions_url';
        select s.decrypted_secret into secret from vault.decrypted_secrets s where s.name = 'invite_webhook_secret';
        if base is null or secret is null then
          return 'not_configured';
        end if;
        perform net.http_post(
          url := rtrim(base, '/') || '/send-invitation-email',
          body := jsonb_build_object('invitation_id', p_invitation_id, 'token', p_token),
          headers := jsonb_build_object('Content-Type', 'application/json', 'x-webhook-secret', secret),
          timeout_milliseconds := 10000);
        return 'queued';
      exception when others then
        raise warning 'send-invitation-email was not called: %', sqlerrm;
        return 'failed';
      end;
      $body$
    $fn$;
    execute 'revoke all on function private.invitation_email_request(uuid, text) '
            'from public, anon, authenticated, service_role';
  exception when others then
    raise warning 'pg_net wiring of send-invitation-email was not set up: %', sqlerrm;
  end;
end;
$$;
