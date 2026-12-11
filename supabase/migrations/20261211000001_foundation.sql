-- Handover — foundation: schemas, extensions, enum types and generic trigger functions.
--
-- Conventions used by every later migration:
--   * Business tables live in `public` (exposed through PostgREST, always with RLS enabled).
--   * Helpers live in `private`, which PostgREST does not expose.
--   * Every SECURITY DEFINER function pins `search_path = ''` and schema-qualifies every name.
--   * Business-rule violations are raised as: raise exception 'RULE_CODE' using errcode = 'P0001', detail = '...';
--     The Android client maps RULE_CODE to a typed error (core/common RuleCode).

create schema if not exists extensions;
create extension if not exists pgcrypto with schema extensions;

create schema if not exists private;
revoke all on schema private from public;
grant usage on schema private to authenticated, service_role;

-- ── Enum types (mirrored in android/core/model Enums.kt) ──────────────────────
create type public.member_role         as enum ('owner', 'admin', 'manager', 'member');
create type public.member_status       as enum ('active', 'suspended', 'removed');
create type public.invitation_status   as enum ('pending', 'accepted', 'revoked', 'expired');
create type public.asset_status        as enum ('available', 'assigned', 'maintenance', 'retired', 'lost');
create type public.asset_condition     as enum ('new', 'good', 'fair', 'poor', 'damaged', 'unusable');
create type public.handover_type       as enum ('issue', 'transfer', 'return');
create type public.handover_status     as enum ('pending', 'completed', 'rejected', 'cancelled', 'expired');
create type public.party_role          as enum ('sender', 'receiver');
create type public.ack_decision        as enum ('confirmed', 'accepted_with_discrepancies', 'rejected');
create type public.discrepancy_type    as enum ('damage', 'missing_accessory', 'wrong_item', 'serial_mismatch', 'other');
create type public.plan_tier           as enum ('free', 'pro', 'business', 'enterprise');
create type public.subscription_status as enum ('active', 'grace_period', 'on_hold', 'paused', 'canceled', 'expired');

-- ── Generic helpers ───────────────────────────────────────────────────────────

-- URL-safe random token. 16 bytes → 22 characters (128 bits of entropy).
create function private.random_token(num_bytes int default 16)
returns text
language sql
volatile
set search_path = ''
as $$
  select rtrim(translate(encode(extensions.gen_random_bytes(num_bytes), 'base64'), '+/', '-_'), '=');
$$;

-- SHA-256 hex digest, used to store invitation tokens without storing the tokens themselves.
create function private.sha256_hex(input text)
returns text
language sql
immutable
set search_path = ''
as $$
  select encode(extensions.digest(input, 'sha256'), 'hex');
$$;

-- BEFORE UPDATE trigger: maintains updated_at. Incremental sync relies on it.
create function private.set_updated_at()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  new.updated_at := now();
  return new;
end;
$$;

-- BEFORE UPDATE OR DELETE trigger for append-only tables. Fires for every role, including the
-- service role, so records cannot be silently edited or removed through any API.
create function private.forbid_mutation()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  raise exception 'APPEND_ONLY'
    using errcode = 'P0001',
          detail = format('%s rows cannot be %s.', tg_table_name, lower(tg_op) || 'd');
end;
$$;
