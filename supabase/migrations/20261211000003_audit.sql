-- Handover — audit trail. Every insert, update and delete on business tables is recorded with the
-- acting user and the before/after row. The log itself is append-only for every role.

create table public.audit_logs (
  id               bigint generated always as identity primary key,
  -- Deliberately no foreign key: the audit trail must outlive whatever it describes.
  organization_id  uuid,
  actor_user_id    uuid,
  action           text not null,   -- insert | update | delete | rpc:<function name>
  entity_type      text not null,
  entity_id        uuid,
  before           jsonb,
  after            jsonb,
  created_at       timestamptz not null default now()
);
create index audit_logs_org_created_idx on public.audit_logs (organization_id, created_at desc);
create index audit_logs_entity_idx on public.audit_logs (entity_type, entity_id);

create trigger audit_logs_append_only before update or delete on public.audit_logs
  for each row execute function private.forbid_mutation();

alter table public.audit_logs enable row level security;
revoke all on public.audit_logs from anon, authenticated;
grant select on public.audit_logs to authenticated;
grant select on public.audit_logs to service_role;

create policy audit_logs_select on public.audit_logs for select to authenticated
  using (organization_id in (select private.org_ids_with_role('{owner,admin}')));

-- Columns that must never be copied into the audit trail.
create function private.audit_redact(row_data jsonb)
returns jsonb
language sql
immutable
set search_path = ''
as $$
  select row_data - array['purchase_token', 'token_hash'];
$$;

-- Explicit entry for RPC-level actions (e.g. 'rpc:submit_handover'), called from SECURITY DEFINER functions.
create function private.audit_action(org_id uuid, action_name text, target_type text, target_id uuid, details jsonb default null)
returns void
language sql
security definer
set search_path = ''
as $$
  insert into public.audit_logs (organization_id, actor_user_id, action, entity_type, entity_id, after)
  values (org_id, (select auth.uid()), action_name, target_type, target_id, details);
$$;

-- AFTER row trigger. Updates that change nothing but updated_at are not recorded.
create function private.audit_row_change()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  old_data jsonb := case when tg_op in ('UPDATE', 'DELETE') then private.audit_redact(to_jsonb(old)) end;
  new_data jsonb := case when tg_op in ('INSERT', 'UPDATE') then private.audit_redact(to_jsonb(new)) end;
  row_data jsonb := coalesce(new_data, old_data);
  org_id   uuid;
begin
  if tg_op = 'UPDATE' and (old_data - 'updated_at') = (new_data - 'updated_at') then
    return null;
  end if;

  org_id := case
    when tg_table_name = 'organizations' then (row_data ->> 'id')::uuid
    else (row_data ->> 'organization_id')::uuid
  end;

  insert into public.audit_logs (organization_id, actor_user_id, action, entity_type, entity_id, before, after)
  values (org_id, (select auth.uid()), lower(tg_op), tg_table_name, (row_data ->> 'id')::uuid, old_data, new_data);
  return null;
end;
$$;

revoke all on function private.audit_redact(jsonb), private.audit_action(uuid, text, text, uuid, jsonb),
  private.audit_row_change() from public;

create trigger organizations_audit after insert or update or delete on public.organizations
  for each row execute function private.audit_row_change();
create trigger departments_audit after insert or update or delete on public.departments
  for each row execute function private.audit_row_change();
create trigger organization_members_audit after insert or update or delete on public.organization_members
  for each row execute function private.audit_row_change();
create trigger organization_invitations_audit after insert or update or delete on public.organization_invitations
  for each row execute function private.audit_row_change();
create trigger locations_audit after insert or update or delete on public.locations
  for each row execute function private.audit_row_change();
create trigger subscriptions_audit after insert or update or delete on public.subscriptions
  for each row execute function private.audit_row_change();
