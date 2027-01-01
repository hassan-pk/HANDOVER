-- Handover — invitation security.
--
-- What was wrong:
--   1. create_invitation / resend_invitation gave the inviter the same token that was emailed, and
--      accept-invitation-signup took that token as proof that its holder reads the invited inbox. An
--      inviter could therefore create a confirmed account, with a password of their choice, in someone
--      else's name.
--   2. An admin could invite someone as an admin, although only the owner may grant admin (update_member).
--   3. Pending invitations outlived their inviter's removal, suspension or demotion.
--
-- Now every invitation has two secrets, both opening /invite/<token>:
--   * the LINK token (token_hash), returned to the inviter to copy and share. It identifies the
--     invitation and proves nothing about the inbox: the person confirms the address themselves, by
--     normal email confirmation or by signing in to an account that has it confirmed;
--   * the INBOX token (private.invitation_inbox_tokens), handed only to send-invitation-email. Only this one lets
--     accept-invitation-signup create an already confirmed account.
-- Invitations from before this migration have only a link token, whichever way it reached the person:
-- their links keep working, with the address confirmation. Resending one gives it both.
--
--   invitation_signup_context(p_token) → {…invitation_signup_check, proves_inbox}   (service role)
--   invitation_signup_check(p_token)   → as before, but only for an inbox token: a function deployed
--                                        before this migration can no longer confirm a copied link
--   invitation_public_preview(p_token) → also email_confirmation_required

-- ══ The emailed secret ════════════════════════════════════════════════════════

-- A table of its own, not a column: nothing that reads, returns or audits an invitation row can carry it.
create table private.invitation_inbox_tokens (
  invitation_id  uuid primary key references public.organization_invitations (id) on delete cascade,
  token_hash     text not null unique
);
comment on table private.invitation_inbox_tokens is
  'sha256 of the token that exists only in the invitation email: whoever has it reads the invited inbox. '
  'No row for invitations created before it existed.';
comment on column public.organization_invitations.token_hash is
  'sha256 of the link token the inviter can share. Holding it does not prove anything about the inbox.';
alter table private.invitation_inbox_tokens enable row level security;
revoke all on private.invitation_inbox_tokens from public, anon, authenticated, service_role;

-- The invitation either token opens, or a row of nulls.
create function private.invitation_by_token(p_token text)
returns public.organization_invitations
language sql
stable
security definer
set search_path = ''
as $$
  select i.*
  from public.organization_invitations i
  where i.token_hash = private.sha256_hex(p_token)
     or i.id = (select t.invitation_id from private.invitation_inbox_tokens t where t.token_hash = private.sha256_hex(p_token));
$$;

create function private.proves_inbox(p_invitation_id uuid, p_token text)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1 from private.invitation_inbox_tokens t
    where t.invitation_id = p_invitation_id and t.token_hash = private.sha256_hex(p_token));
$$;

-- Who may hand out a role by invitation, now: an active owner any role, an active admin everything
-- below admin (the rule of update_member). Never null, so that a missing inviter means no.
create function private.can_grant_by_invitation(
  inviter_role public.member_role,
  inviter_status public.member_status,
  granted public.member_role
)
returns boolean
language sql
immutable
set search_path = ''
as $$
  select coalesce(
    inviter_status = 'active' and granted <> 'owner'
      and (inviter_role = 'owner' or (inviter_role = 'admin' and granted <> 'admin')),
    false);
$$;

-- ══ create_invitation / resend_invitation ═════════════════════════════════════
-- Same results as before. `token` is the link token; the inbox token goes to the email alone.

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
  link_token   text;
  inbox_token  text;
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

  -- Read again under the lock: the inviter may have been removed or demoted while this call waited.
  inviter := private.current_member(p_organization_id);
  if not private.can_grant_by_invitation(inviter.role, inviter.status, p_role) then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = case when inviter.role = 'admin' then 'Only the owner can invite someone as an admin.'
                    else 'Only owners and admins can invite members.' end;
  end if;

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

  -- Two secrets: the link for the inviter, and another one that goes only into the email.
  link_token := private.random_token(24);
  inbox_token := private.random_token(24);

  insert into public.organization_invitations
    (organization_id, email, role, department_id, token_hash, status, invited_by, expires_at)
  values
    (p_organization_id, norm_email, p_role, p_department_id, private.sha256_hex(link_token), 'pending', inviter.id, inv_expires)
  returning id into inv_id;
  insert into private.invitation_inbox_tokens (invitation_id, token_hash) values (inv_id, private.sha256_hex(inbox_token));

  perform private.audit_action(p_organization_id, 'rpc:create_invitation', 'organization_invitations', inv_id,
    jsonb_build_object('email', norm_email, 'role', p_role, 'department_id', p_department_id,
                       'revoked_invitation_id', revoked_id));

  email_state := private.queue_invitation_email(inv_id, inbox_token);

  return jsonb_build_object('invitation_id', inv_id, 'token', link_token, 'expires_at', inv_expires,
                            'email_status', email_state);
end;
$$;

create or replace function public.resend_invitation(p_invitation_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller       uuid := auth.uid();
  inv          public.organization_invitations;
  me           public.organization_members;
  link_token   text;
  inbox_token  text;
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

  me := private.current_member(inv.organization_id);
  if not private.can_grant_by_invitation(me.role, me.status, inv.role) then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = case when me.role = 'admin' then 'Only the owner can resend an admin''s invitation.'
                    else 'Only owners and admins can resend invitations.' end;
  end if;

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

  link_token := private.random_token(24);
  inbox_token := private.random_token(24);

  update public.organization_invitations i
  set token_hash = private.sha256_hex(link_token),
      expires_at = inv_expires
  where i.id = inv.id;
  insert into private.invitation_inbox_tokens (invitation_id, token_hash) values (inv.id, private.sha256_hex(inbox_token))
  on conflict (invitation_id) do update set token_hash = excluded.token_hash;

  perform private.audit_action(inv.organization_id, 'rpc:resend_invitation', 'organization_invitations', inv.id,
    jsonb_build_object('email', inv.email, 'previous_expires_at', inv.expires_at, 'expires_at', inv_expires));

  email_state := private.queue_invitation_email(inv.id, inbox_token);

  return jsonb_build_object('invitation_id', inv.id, 'token', link_token, 'expires_at', inv_expires,
                            'email_status', email_state);
end;
$$;

-- ══ Previews ══════════════════════════════════════════════════════════════════

create or replace function public.invitation_preview(p_token text)
returns jsonb
language plpgsql
volatile
security definer
set search_path = ''
as $$
declare
  caller uuid := auth.uid();
  inv    public.organization_invitations;
  result jsonb;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to view this invitation.';
  end if;

  inv := private.invitation_by_token(p_token);

  if inv.id is null or inv.status in ('revoked', 'accepted') then
    raise exception 'INVITATION_INVALID' using errcode = 'P0001', detail = 'This invitation is not valid.';
  end if;

  if inv.status = 'expired' or inv.expires_at <= now() then
    raise exception 'INVITATION_EXPIRED' using errcode = 'P0001', detail = 'This invitation has expired.';
  end if;

  select jsonb_build_object(
    'organization_name', o.name,
    'role', inv.role,
    'invited_by_name', p.full_name,
    'email', inv.email,
    'expires_at', inv.expires_at)
  into result
  from public.organizations o
  join public.organization_members m on m.id = inv.invited_by
  join public.profiles p on p.id = m.user_id
  where o.id = inv.organization_id;

  return result;
end;
$$;

-- email_confirmation_required: this link does not prove the inbox, so a new account goes through the
-- normal email confirmation (the app asks for the address instead of offering the one-step sign-up).
create or replace function public.invitation_public_preview(p_token text)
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

  inv := private.invitation_by_token(p_token);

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
    'expires_at', inv.expires_at,
    'email_confirmation_required', not private.proves_inbox(inv.id, p_token))
  into result
  from public.organizations o
  left join public.organization_members m on m.id = inv.invited_by
  left join public.profiles p on p.id = m.user_id and p.deleted_at is null
  where o.id = inv.organization_id and o.archived_at is null;

  return coalesce(result, jsonb_build_object('status', 'invalid'));
end;
$$;

-- ══ For send-invitation-email (service role) ══════════════════════════════════
-- Only the inbox token is ever emailed.
create or replace function public.invitation_email_context(p_invitation_id uuid, p_token text)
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
  where i.id = p_invitation_id and private.proves_inbox(i.id, p_token);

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

-- ══ For accept-invitation-signup (service role) ═══════════════════════════════
-- Validates a token for a sign-up and counts the attempt (at most 10 an hour per invitation).
-- proves_inbox says whether the account may be created already confirmed.
create function public.invitation_signup_context(p_token text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  inv          public.organization_invitations;
  existing_id  uuid;
begin
  inv := private.invitation_by_token(p_token);
  -- Locked by id and checked again: a resend may have replaced the token meanwhile.
  select i.* into inv from public.organization_invitations i
  where i.id = inv.id and (i.token_hash = private.sha256_hex(p_token) or private.proves_inbox(i.id, p_token))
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
    'existing_user_id', existing_id,
    'proves_inbox', private.proves_inbox(inv.id, p_token));
end;
$$;

-- For a function deployed before this migration, which takes any answer as proof of the inbox.
create or replace function public.invitation_signup_check(p_token text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  context jsonb := public.invitation_signup_context(p_token);
begin
  if not (context ->> 'proves_inbox')::boolean then
    raise exception 'INVITATION_INVALID' using errcode = 'P0001',
      detail = 'This link was not delivered to the invited address.';
  end if;
  return context - 'proves_inbox';
end;
$$;

-- ══ accept_invitation ═════════════════════════════════════════════════════════
create or replace function public.accept_invitation(p_token text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller       uuid := auth.uid();
  caller_email text;
  confirmed_at timestamptz;
  inviter      public.organization_members;
  inv          public.organization_invitations;
  existing     public.organization_members;
  member_id    uuid;
  member_limit int;
  active_count int;
begin
  if caller is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to accept this invitation.';
  end if;

  -- Locks: the person's profile, the organization, then the invitation and the membership. Account
  -- deletion takes the profile before the organization, and create/resend_invitation and every
  -- membership change take the organization before invitations; the same order here cannot deadlock.
  perform 1 from public.profiles p where p.id = caller for key share;
  inv := private.invitation_by_token(p_token);
  perform 1 from public.organizations o where o.id = inv.organization_id for update;
  -- Read again under the lock: it may have been accepted, revoked or resent while this call waited.
  select i.* into inv
  from public.organization_invitations i
  where i.id = inv.id and (i.token_hash = private.sha256_hex(p_token) or private.proves_inbox(i.id, p_token))
  for update;

  if inv.id is null or inv.status in ('revoked', 'accepted') then
    raise exception 'INVITATION_INVALID' using errcode = 'P0001', detail = 'This invitation is not valid.';
  end if;

  if inv.status = 'expired' or inv.expires_at <= now() then
    -- The raise rolls this update back; it documents intent and is harmless.
    update public.organization_invitations set status = 'expired' where id = inv.id and status = 'pending';
    raise exception 'INVITATION_EXPIRED' using errcode = 'P0001', detail = 'This invitation has expired.';
  end if;

  -- The invitation is only as good as the inviter's right to send it today.
  select m.* into inviter from public.organization_members m where m.id = inv.invited_by;
  if not private.can_grant_by_invitation(inviter.role, inviter.status, inv.role)
     or exists (select 1 from public.organizations o where o.id = inv.organization_id and o.archived_at is not null) then
    raise exception 'INVITATION_INVALID' using errcode = 'P0001', detail = 'This invitation is not valid.';
  end if;

  select u.email, u.email_confirmed_at into caller_email, confirmed_at from auth.users u where u.id = caller;
  if caller_email is null or lower(trim(caller_email)) <> lower(inv.email) then
    raise exception 'INVITATION_EMAIL_MISMATCH' using errcode = 'P0001',
      detail = 'This invitation was sent to a different email address.';
  end if;
  -- An account only claims its address until that is confirmed.
  if confirmed_at is null then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001',
      detail = 'Confirm your email address first, then open the invitation again.';
  end if;

  select m.* into existing
  from public.organization_members m
  where m.organization_id = inv.organization_id and m.user_id = caller
  for update;

  if existing.id is not null and existing.status = 'active' then
    raise exception 'ALREADY_MEMBER' using errcode = 'P0001', detail = 'You are already a member of this organization.';
  end if;

  member_limit := private.plan_limit(inv.organization_id, 'members');
  if member_limit is not null then
    select count(*) into active_count
    from public.organization_members m
    where m.organization_id = inv.organization_id and m.status = 'active';
    if active_count >= member_limit then
      raise exception 'PLAN_LIMIT_REACHED' using errcode = 'P0001',
        detail = format('This organization''s plan allows %s members.', member_limit);
    end if;
  end if;

  if existing.id is not null then
    update public.organization_members m
    set status = 'active', role = inv.role, department_id = inv.department_id, joined_at = now()
    where m.id = existing.id
    returning m.id into member_id;
  else
    insert into public.organization_members (organization_id, user_id, role, status, department_id)
    values (inv.organization_id, caller, inv.role, 'active', inv.department_id)
    returning id into member_id;
  end if;

  update public.organization_invitations
  set status = 'accepted', accepted_member_id = member_id
  where id = inv.id;

  perform private.audit_action(inv.organization_id, 'rpc:accept_invitation', 'organization_invitations', inv.id,
    jsonb_build_object('member_id', member_id, 'role', inv.role, 'reactivated', existing.id is not null));

  return jsonb_build_object('organization_id', inv.organization_id, 'member_id', member_id);
end;
$$;

-- ══ An invitation ends with its inviter's right to send it ════════════════════
-- Covers set_member_status, update_member, transfer_ownership, leave_organization and account
-- deletion. All of them hold the organization lock, so the order is organization, member, invitation.
create function private.revoke_unbacked_invitations()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  update public.organization_invitations i
  set status = 'revoked'
  where i.invited_by = new.id and i.status = 'pending'
    and not private.can_grant_by_invitation(new.role, new.status, i.role);
  return null;
end;
$$;

create trigger organization_members_revoke_invitations
  after update of role, status on public.organization_members
  for each row when (old.role is distinct from new.role or old.status is distinct from new.status)
  execute function private.revoke_unbacked_invitations();

create index organization_invitations_invited_by_idx
  on public.organization_invitations (invited_by) where status = 'pending';

-- Invitations that are already in that state today.
update public.organization_invitations i
set status = 'revoked'
from public.organization_members m
where m.id = i.invited_by and i.status = 'pending'
  and not private.can_grant_by_invitation(m.role, m.status, i.role);

-- ══ Privileges ════════════════════════════════════════════════════════════════

revoke all on function private.invitation_by_token(text),
  private.proves_inbox(uuid, text),
  private.can_grant_by_invitation(public.member_role, public.member_status, public.member_role),
  private.revoke_unbacked_invitations() from public, anon, authenticated, service_role;
revoke all on function public.invitation_signup_context(text) from public, anon, authenticated, service_role;
grant execute on function public.invitation_signup_context(text) to service_role;
