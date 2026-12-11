-- Handover — account deletion (Google Play: in-app and web account deletion).
--
--   account_deletion_preflight() → {can_delete, already_deleted, blockers[], organizations_to_archive[], pending_handovers}
--   process_account_deletion(p_user_id) → see private.delete_account_data (service role only; the
--                                         delete-account Edge Function calls it)
--   private.delete_account_data(p_user_id) → {deleted, user_id, already_deleted, avatar_path, ...}
--
-- Error codes: NOT_AUTHORIZED, VALIDATION_FAILED, ACCOUNT_NOT_FOUND, MEMBER_HOLDS_ASSETS,
-- OWNER_MUST_TRANSFER, ACCOUNT_DELETED.
--
-- What deletion does (one transaction; see docs/api/account-deletion.md):
--   * refuses while the person holds assets (MEMBER_HOLDS_ASSETS) or owns an organization that has
--     other active members (OWNER_MUST_TRANSFER);
--   * pending handovers they started are cancelled; pending handovers addressed to them are rejected
--     by the system (status 'rejected' with NO receiver acknowledgement — nobody acknowledged
--     anything on their behalf — plus a 'handover_rejected' history event with
--     details.system = true and details.reason = 'account_deleted');
--   * every membership becomes 'removed'; an organization they own alone is archived and its pending
--     invitations revoked; their own notification inbox is deleted;
--   * the profile is anonymised ("Deleted user", placeholder email deleted+<uuid>@invalid, no phone,
--     no avatar, deleted_at set). The auth user is soft-deleted afterwards by the Edge Function.
-- Completed handovers, acknowledgements, photos, signatures, receipts, history and audit rows are
-- kept unchanged: they are the organization's business records and stay append-only.
--
-- Audit trail: from this migration on, a top-level "email" value is never copied into audit_logs
-- (row triggers and RPC entries); it is replaced by "email_sha256" = sha256(lower(email)). Existing
-- audit rows are not rewritten: audit_logs stays append-only for every role.

-- ══ Profiles ══════════════════════════════════════════════════════════════════
alter table public.profiles add column deleted_at timestamptz;
comment on column public.profiles.deleted_at is
  'Set when the account was deleted. The row is kept (anonymised) so that records still resolve to "Deleted user".';

-- A deleted account cannot edit its profile, even with an access token issued before deletion.
drop policy profiles_update_own on public.profiles;
create policy profiles_update_own on public.profiles for update to authenticated
  using (id = (select auth.uid()) and deleted_at is null)
  with check (id = (select auth.uid()) and deleted_at is null);

-- Keeps the profile email in step with auth.users, except for deleted accounts: Supabase Auth
-- replaces a soft-deleted user's email with an obfuscated value, which must not overwrite the
-- placeholder (or resurrect anything) on the anonymised profile.
create or replace function private.handle_auth_user_change()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  display_name text := coalesce(
    nullif(trim(new.raw_user_meta_data ->> 'full_name'), ''),
    nullif(trim(new.raw_user_meta_data ->> 'name'), ''),
    split_part(new.email, '@', 1)
  );
begin
  if tg_op = 'INSERT' then
    insert into public.profiles (id, full_name, email)
    values (new.id, left(display_name, 120), new.email);
  elsif new.email is distinct from old.email then
    update public.profiles set email = new.email where id = new.id and deleted_at is null;
  end if;
  return new;
end;
$$;

-- A deleted account can never become (or stay) an active or suspended member: covers
-- accept_invitation, create_organization and set_member_status reactivation alike.
create function private.organization_members_forbid_deleted()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if new.status <> 'removed'
     and exists (select 1 from public.profiles p where p.id = new.user_id and p.deleted_at is not null) then
    raise exception 'ACCOUNT_DELETED' using errcode = 'P0001', detail = 'This account has been deleted.';
  end if;
  return new;
end;
$$;

create trigger organization_members_forbid_deleted before insert or update of status, user_id
  on public.organization_members
  for each row execute function private.organization_members_forbid_deleted();

-- ══ Audit redaction ═══════════════════════════════════════════════════════════
-- Secrets are dropped; an email address (invitations, RPC details) is replaced by its SHA-256 so the
-- audit trail can still answer "was this address invited?" without storing the address.
create or replace function private.audit_redact(row_data jsonb)
returns jsonb
language sql
immutable
set search_path = ''
as $$
  select case
    when jsonb_typeof(row_data -> 'email') = 'string' then
      (row_data - array['purchase_token', 'token_hash', 'email'])
      || jsonb_build_object('email_sha256', private.sha256_hex(lower(trim(row_data ->> 'email'))))
    else row_data - array['purchase_token', 'token_hash']
  end;
$$;

create or replace function private.audit_action(org_id uuid, action_name text, target_type text, target_id uuid, details jsonb default null)
returns void
language sql
security definer
set search_path = ''
as $$
  insert into public.audit_logs (organization_id, actor_user_id, action, entity_type, entity_id, after)
  values (org_id, (select auth.uid()), action_name, target_type, target_id, private.audit_redact(details));
$$;

revoke all on function private.audit_redact(jsonb), private.audit_action(uuid, text, text, uuid, jsonb)
  from public, anon, authenticated;

-- ══ Preflight report ══════════════════════════════════════════════════════════
-- What deleting this account would do, and what stops it. Shared by the preflight RPC and by
-- private.delete_account_data, so the app's explanation and the server's refusal never disagree.
create function private.account_deletion_report(p_user_id uuid)
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
  with mine as (
    select m.id, m.organization_id, m.role, m.status, o.name as org_name, o.archived_at
    from public.organization_members m
    join public.organizations o on o.id = m.organization_id
    where m.user_id = p_user_id
  ),
  holdings as (
    select mi.organization_id, mi.org_name, count(*) as n
    from mine mi
    join public.asset_assignments a on a.member_id = mi.id and a.ended_at is null
    group by mi.organization_id, mi.org_name
  ),
  owned as (
    select mi.organization_id, mi.org_name, mi.archived_at,
      (select count(*) from public.organization_members o2
       where o2.organization_id = mi.organization_id and o2.status = 'active' and o2.id <> mi.id) as others
    from mine mi
    where mi.role = 'owner' and mi.status = 'active'
  ),
  blockers as (
    select 1 as ord, 'MEMBER_HOLDS_ASSETS' as code, h.organization_id, h.org_name,
      format('You still hold %s %s in %s. Return or transfer %s first.',
             h.n, case when h.n = 1 then 'asset' else 'assets' end, h.org_name,
             case when h.n = 1 then 'it' else 'them' end) as detail
    from holdings h
    union all
    select 2, 'OWNER_MUST_TRANSFER', w.organization_id, w.org_name,
      format('You are the owner of %s, which has %s other active %s. Transfer ownership first.',
             w.org_name, w.others, case when w.others = 1 then 'member' else 'members' end)
    from owned w
    where w.others > 0
  ),
  pending as (
    select h.id,
      (h.sender_member_id in (select mi.id from mine mi) or h.initiated_by in (select mi.id from mine mi)) as started
    from public.handovers h
    where h.status = 'pending'
      and (h.sender_member_id in (select mi.id from mine mi)
           or h.initiated_by in (select mi.id from mine mi)
           or h.receiver_member_id in (select mi.id from mine mi))
  )
  select jsonb_build_object(
    'can_delete', not exists (select 1 from blockers),
    'already_deleted', coalesce((select p.deleted_at is not null from public.profiles p where p.id = p_user_id), false),
    'blockers', coalesce((
      select jsonb_agg(jsonb_build_object('code', b.code, 'organization_id', b.organization_id,
                                          'organization_name', b.org_name, 'detail', b.detail)
                       order by b.ord, lower(b.org_name), b.organization_id)
      from blockers b), '[]'::jsonb),
    'organizations_to_archive', coalesce((
      select jsonb_agg(jsonb_build_object('organization_id', w.organization_id, 'organization_name', w.org_name)
                       order by lower(w.org_name), w.organization_id)
      from owned w
      where w.others = 0 and w.archived_at is null), '[]'::jsonb),
    'pending_handovers', jsonb_build_object(
      'to_cancel', (select count(*) from pending x where x.started),
      'to_reject', (select count(*) from pending x where not x.started)));
$$;

-- ══ public.account_deletion_preflight ═════════════════════════════════════════
-- Read-only. The app calls it before asking for confirmation, to explain blockers.
create function public.account_deletion_preflight()
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  caller uuid := auth.uid();
begin
  if caller is null or not exists (select 1 from public.profiles p where p.id = caller) then
    raise exception 'NOT_AUTHORIZED' using errcode = 'P0001', detail = 'Sign in to delete your account.';
  end if;
  return private.account_deletion_report(caller);
end;
$$;

-- ══ private.delete_account_data ═══════════════════════════════════════════════
-- Every database effect of deleting an account, atomically, with the checks. Idempotent: a second
-- call finds nothing left to change and returns already_deleted = true. Called with the service role
-- (no auth.uid()); audit entries written here name the deleted user as the actor.
--
-- Locks, in the M3 order (handover before organization): the profile row (serializes two deletions
-- of the same account), the person's pending handovers, then their organizations (membership
-- changes and the owner check serialize on the organization row, as in leave_organization).
create function private.delete_account_data(p_user_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  prof           public.profiles;
  report         jsonb;
  first_code     text;
  member_ids     uuid[];
  h              public.handovers;
  m              public.organization_members;
  asset_name     text;
  archive_org    boolean;
  cancelled_ids  uuid[] := '{}'::uuid[];
  rejected_ids   uuid[] := '{}'::uuid[];
  archived_ids   uuid[] := '{}'::uuid[];
  removed_count  int := 0;
  revoked_count  bigint := 0;
  n              bigint := 0;
  notes_deleted  bigint := 0;
begin
  if p_user_id is null then
    raise exception 'VALIDATION_FAILED' using errcode = 'P0001', detail = 'A user id is required.';
  end if;

  select p.* into prof from public.profiles p where p.id = p_user_id for update;
  if prof.id is null then
    raise exception 'ACCOUNT_NOT_FOUND' using errcode = 'P0001', detail = 'No profile exists for this user.';
  end if;

  select coalesce(array_agg(x.id order by x.id), '{}'::uuid[]) into member_ids
  from public.organization_members x where x.user_id = p_user_id;

  perform 1 from public.handovers x
  where x.status = 'pending'
    and (x.sender_member_id = any (member_ids) or x.initiated_by = any (member_ids)
         or x.receiver_member_id = any (member_ids))
  order by x.id
  for update;

  perform 1 from public.organizations o
  where o.id in (select x.organization_id from public.organization_members x where x.user_id = p_user_id)
  order by o.id
  for update;

  -- ── Checks ──
  report := private.account_deletion_report(p_user_id);
  first_code := report -> 'blockers' -> 0 ->> 'code';
  if first_code = 'MEMBER_HOLDS_ASSETS' then
    raise exception 'MEMBER_HOLDS_ASSETS' using errcode = 'P0001',
      detail = (select string_agg(b ->> 'detail', ' ') from jsonb_array_elements(report -> 'blockers') b
                where b ->> 'code' = first_code);
  elsif first_code = 'OWNER_MUST_TRANSFER' then
    raise exception 'OWNER_MUST_TRANSFER' using errcode = 'P0001',
      detail = (select string_agg(b ->> 'detail', ' ') from jsonb_array_elements(report -> 'blockers') b
                where b ->> 'code' = first_code);
  end if;

  -- ── Pending handovers ──
  -- Started by them: cancelled (cancel_reason says why). Addressed to them: rejected by the system.
  for h in
    select x.* from public.handovers x
    where x.status = 'pending'
      and (x.sender_member_id = any (member_ids) or x.initiated_by = any (member_ids)
           or x.receiver_member_id = any (member_ids))
    order by x.created_at, x.id
  loop
    select a.name into asset_name from public.assets a where a.id = h.asset_id;

    if h.sender_member_id = any (member_ids) or h.initiated_by = any (member_ids) then
      perform set_config('handover.internal', 'on', true);
      update public.handovers
      set status = 'cancelled', cancelled_at = now(),
          cancel_reason = 'Cancelled automatically: the sender deleted their account.'
      where id = h.id
      returning * into h;
      perform set_config('handover.internal', 'off', true);

      perform private.record_history(h, 'handover_cancelled', null,
        jsonb_build_object('reason', 'account_deleted', 'system', true));
      if h.receiver_member_id is not null and not h.receiver_member_id = any (member_ids) then
        perform private.notify(h.organization_id, h.receiver_member_id, 'handover_cancelled', 'Handover cancelled',
          format('The handover of %s was cancelled because the sender''s account was deleted.', asset_name),
          jsonb_build_object('handover_id', h.id, 'asset_id', h.asset_id));
      end if;
      insert into public.audit_logs (organization_id, actor_user_id, action, entity_type, entity_id, after)
      values (h.organization_id, p_user_id, 'rpc:delete_account', 'handovers', h.id,
              jsonb_build_object('outcome', 'cancelled', 'reason', 'account_deleted'));
      cancelled_ids := cancelled_ids || h.id;
    else
      perform set_config('handover.internal', 'on', true);
      update public.handovers set status = 'rejected' where id = h.id returning * into h;
      perform set_config('handover.internal', 'off', true);

      perform private.record_history(h, 'handover_rejected', null,
        jsonb_build_object('reason', 'account_deleted', 'system', true));
      perform private.notify(h.organization_id, h.sender_member_id, 'handover_rejected', 'Handover rejected',
        format('The handover of %s was rejected automatically because the receiver''s account was deleted. It stays with you.',
               asset_name),
        jsonb_build_object('handover_id', h.id, 'asset_id', h.asset_id));
      insert into public.audit_logs (organization_id, actor_user_id, action, entity_type, entity_id, after)
      values (h.organization_id, p_user_id, 'rpc:delete_account', 'handovers', h.id,
              jsonb_build_object('outcome', 'rejected', 'reason', 'account_deleted'));
      rejected_ids := rejected_ids || h.id;
    end if;
  end loop;

  -- ── Memberships (and organizations they own alone) ──
  for m in
    select x.* from public.organization_members x
    where x.user_id = p_user_id and x.status <> 'removed'
    order by x.organization_id
  loop
    -- The checks above guarantee that an owner has no other active member here.
    archive_org := m.role = 'owner' and m.status = 'active';
    n := 0;
    if archive_org then
      update public.organization_invitations i set status = 'revoked'
      where i.organization_id = m.organization_id and i.status = 'pending';
      get diagnostics n = row_count;
      revoked_count := revoked_count + n;
      update public.organizations o set archived_at = now()
      where o.id = m.organization_id and o.archived_at is null;
      if found then
        archived_ids := archived_ids || m.organization_id;
      end if;
    end if;

    update public.organization_members x set status = 'removed' where x.id = m.id;
    removed_count := removed_count + 1;

    insert into public.audit_logs (organization_id, actor_user_id, action, entity_type, entity_id, after)
    values (m.organization_id, p_user_id, 'rpc:delete_account', 'organization_members', m.id,
            jsonb_build_object('role', m.role, 'previous_status', m.status,
                               'organization_archived', archive_org, 'invitations_revoked', n));
  end loop;

  -- ── Their own notification inbox (meaningless once nobody can read it) ──
  delete from public.notifications x where x.recipient_member_id = any (member_ids);
  get diagnostics notes_deleted = row_count;

  -- ── Profile ──
  update public.profiles p
  set full_name = 'Deleted user',
      email = 'deleted+' || p_user_id::text || '@invalid',
      phone = null,
      avatar_path = null,
      deleted_at = coalesce(p.deleted_at, now())
  where p.id = p_user_id;

  if prof.deleted_at is null then
    insert into public.audit_logs (organization_id, actor_user_id, action, entity_type, entity_id, after)
    values (null, p_user_id, 'rpc:delete_account', 'profiles', p_user_id,
            jsonb_build_object('memberships_removed', removed_count,
                               'organizations_archived', to_jsonb(archived_ids),
                               'handovers_cancelled', cardinality(cancelled_ids),
                               'handovers_rejected', cardinality(rejected_ids)));
  end if;

  return jsonb_build_object(
    'deleted', true,
    'user_id', p_user_id,
    'already_deleted', prof.deleted_at is not null,
    'avatar_path', prof.avatar_path,
    'memberships_removed', removed_count,
    'organizations_archived', to_jsonb(archived_ids),
    'invitations_revoked', revoked_count,
    'handovers_cancelled', to_jsonb(cancelled_ids),
    'handovers_rejected', to_jsonb(rejected_ids),
    'notifications_deleted', notes_deleted);
end;
$$;

-- PostgREST exposes only `public`, so the Edge Function reaches the private function through this
-- wrapper. Service role only.
create function public.process_account_deletion(p_user_id uuid)
returns jsonb
language sql
security invoker
set search_path = ''
as $$
  select private.delete_account_data(p_user_id);
$$;

-- ══ Privileges ════════════════════════════════════════════════════════════════
revoke all on function private.organization_members_forbid_deleted(), private.account_deletion_report(uuid),
  private.delete_account_data(uuid) from public, anon, authenticated, service_role;
grant execute on function private.delete_account_data(uuid) to service_role;

revoke all on function public.account_deletion_preflight() from public, anon, authenticated, service_role;
grant execute on function public.account_deletion_preflight() to authenticated;

revoke all on function public.process_account_deletion(uuid) from public, anon, authenticated, service_role;
grant execute on function public.process_account_deletion(uuid) to service_role;
