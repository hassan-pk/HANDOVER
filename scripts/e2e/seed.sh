#!/usr/bin/env bash
# Seeds the LOCAL Supabase stack with the accounts and data the Maestro flows use, and writes them
# to build/e2e/seed.env (KEY=VALUE, one per line) for scripts/e2e/run-maestro.sh.
#
# Everything goes through the real public interfaces, so seeded state passes every business rule:
#   - users: Auth admin API (confirmed, like a user who clicked the email link)
#   - organization, invitations, memberships, assets: the app's RPCs, called AS those users
# The only service-role write is the plan upgrade of the seeded organization (a manual grant, as
# sales would do), so member/asset limits of the free plan do not interfere with the flows.
#
# It also installs the "mailbox" (public.e2e_mailbox): CI sends no invitation email, so the token that
# only the email carries is recorded where the database hands it to send-invitation-email. Nothing else
# has it, the inviter's API answer included, so reading it here stands for opening the invited inbox.
#
# Every run uses fresh e-mail addresses (RUN_ID suffix), so it can run again on the same stack.
#
# Usage: scripts/e2e/seed.sh            (needs `supabase start` running, curl and jq)

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
load_supabase_env

RUN_ID="${RUN_ID:-$(date +%s)}"
PASSWORD="${E2E_PASSWORD:-E2ePassw0rd2026}"
email_for() { printf 'e2e-%s-%s@example.com' "$1" "$RUN_ID"; }

OWNER_EMAIL="$(email_for owner)"
MEMBER_EMAIL="$(email_for member)"
MEMBER2_EMAIL="$(email_for member2)"
FOUNDER_EMAIL="$(email_for founder)"
JOINER_EMAIL="$(email_for joiner)"
TZ_USER_EMAIL="$(email_for tz)"
UI_INVITEE_EMAIL="$(email_for invitee)"
NEW_USER_EMAIL="$(email_for new)"
# Invitees of the invitation sign-up checks: SIGNUP has no account (flow 17 signs up in the app);
# EXISTING has one (verify-backend.sh expects ACCOUNT_EXISTS for it).
INVITE_SIGNUP_EMAIL="$(email_for signup)"
EXISTING_INVITEE_EMAIL="$(email_for existing)"
# Opens a link the inviter shared instead of the email (flow 17, second half).
SHARED_INVITEE_EMAIL="$(email_for shared)"
ORG_NAME="E2E Org $RUN_ID"
NEW_ORG_NAME="Founder Org $RUN_ID"
QR_ASSET_NAME="QR Laptop $RUN_ID"

# As supabase_admin, who owns pg_net's queue. Readable with the local service-role key only.
log "Installing the mailbox"
docker exec -i "supabase_db_$(sed -n 's/^project_id *= *"\(.*\)"/\1/p' "$E2E_ROOT/supabase/config.toml")" \
  psql -q -v ON_ERROR_STOP=1 -U supabase_admin -d postgres >/dev/null <<'SQL'
set client_min_messages = warning;
create table if not exists public.e2e_mailbox (
  id             bigint generated always as identity primary key,
  invitation_id  uuid not null,
  token          text not null
);
alter table public.e2e_mailbox enable row level security;
revoke all on public.e2e_mailbox from public, anon, authenticated;
grant select on public.e2e_mailbox to service_role;
create or replace function public.e2e_deliver() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  mail jsonb := convert_from(new.body, 'UTF8')::jsonb;
begin
  insert into public.e2e_mailbox (invitation_id, token) values ((mail ->> 'invitation_id')::uuid, mail ->> 'token');
  return new;
end $$;
revoke all on function public.e2e_deliver() from public, anon, authenticated;
drop trigger if exists e2e_deliver on net.http_request_queue;
create trigger e2e_deliver after insert on net.http_request_queue for each row
  when (new.url like '%/send-invitation-email') execute function public.e2e_deliver();
notify pgrst, 'reload schema';
SQL

log "Run $RUN_ID: creating users"
create_user "$OWNER_EMAIL" "$PASSWORD" "Olivia Owner" >/dev/null
create_user "$MEMBER_EMAIL" "$PASSWORD" "Mo Member" >/dev/null
create_user "$MEMBER2_EMAIL" "$PASSWORD" "Mia Member" >/dev/null
create_user "$FOUNDER_EMAIL" "$PASSWORD" "Fred Founder" >/dev/null
create_user "$JOINER_EMAIL" "$PASSWORD" "Jo Joiner" >/dev/null
create_user "$TZ_USER_EMAIL" "$PASSWORD" "Tia Zone" >/dev/null
create_user "$EXISTING_INVITEE_EMAIL" "$PASSWORD" "Eli Existing" >/dev/null
# NEW_USER_EMAIL is NOT created: the registration flow signs it up through the app.

OWNER_TOKEN="$(sign_in "$OWNER_EMAIL" "$PASSWORD")"
MEMBER_TOKEN="$(sign_in "$MEMBER_EMAIL" "$PASSWORD")"
MEMBER2_TOKEN="$(sign_in "$MEMBER2_EMAIL" "$PASSWORD")"

log "Creating organization '$ORG_NAME' as the owner"
ORG_ID="$(rpc "$OWNER_TOKEN" create_organization \
  "$(jq -nc --arg n "$ORG_NAME" '{p_name:$n, p_timezone:"Europe/London", p_department_names:["IT","Operations"]}')" \
  | jq -r .organization_id)"
[[ "$ORG_ID" =~ ^[0-9a-f-]{36}$ ]] || die "create_organization returned no id"

# Manual plan grant (service role), as sales would do: the free plan allows only 3 members.
http PATCH "/rest/v1/subscriptions?organization_id=eq.$ORG_ID" '{"tier":"business","provider":"manual","status":"active"}' >/dev/null

log "Inviting and adding the members"
for pair in "$MEMBER_EMAIL:$MEMBER_TOKEN" "$MEMBER2_EMAIL:$MEMBER2_TOKEN"; do
  email="${pair%%:*}" token="${pair#*:}"
  invite="$(rpc "$OWNER_TOKEN" create_invitation \
    "$(jq -nc --arg o "$ORG_ID" --arg e "$email" '{p_organization_id:$o, p_email:$e, p_role:"member"}')" | jq -r .token)"
  rpc "$token" accept_invitation "$(jq -nc --arg t "$invite" '{p_token:$t}')" >/dev/null
done

log "Creating the asset used by the QR flow"
QR_TOKEN="$(rpc "$OWNER_TOKEN" create_asset "$(jq -nc --arg c "$(uuid)" --arg o "$ORG_ID" --arg n "$QR_ASSET_NAME" \
  '{p:{client_id:$c, organization_id:$o, name:$n, category:"Laptop", brand:"Lenovo", serial_number:"QR-SERIAL-1"}}')" \
  | jq -r .qr_token)"
[[ -n "$QR_TOKEN" && "$QR_TOKEN" != null ]] || die "create_asset returned no qr_token"

# Values for the flows. API_URL is the HOST view of the stack (Maestro's JavaScript runs on the
# host, not on the device); the app itself is built with http://10.0.2.2:54321.
cat > "$E2E_OUT/seed.env" <<ENV
RUN_ID=$RUN_ID
PASSWORD=$PASSWORD
OWNER_EMAIL=$OWNER_EMAIL
MEMBER_EMAIL=$MEMBER_EMAIL
MEMBER2_EMAIL=$MEMBER2_EMAIL
FOUNDER_EMAIL=$FOUNDER_EMAIL
JOINER_EMAIL=$JOINER_EMAIL
TZ_USER_EMAIL=$TZ_USER_EMAIL
UI_INVITEE_EMAIL=$UI_INVITEE_EMAIL
NEW_USER_EMAIL=$NEW_USER_EMAIL
INVITE_SIGNUP_EMAIL=$INVITE_SIGNUP_EMAIL
EXISTING_INVITEE_EMAIL=$EXISTING_INVITEE_EMAIL
SHARED_INVITEE_EMAIL=$SHARED_INVITEE_EMAIL
ORG_NAME=$ORG_NAME
ORG_ID=$ORG_ID
NEW_ORG_NAME=$NEW_ORG_NAME
QR_ASSET_NAME=$QR_ASSET_NAME
QR_TOKEN=$QR_TOKEN
API_URL=$API_URL
ANON_KEY=$ANON_KEY
SERVICE_ROLE_KEY=$SERVICE_ROLE_KEY
ENV
log "Seed written to $E2E_OUT/seed.env (org $ORG_ID)"
