#!/usr/bin/env bash
# Serves the Edge Functions on the LOCAL stack and wires the receipt trigger and the invitation
# emails to them.
#
# 1. Generates throw-away RECEIPT_WEBHOOK_SECRET and INVITE_WEBHOOK_SECRET into
#    build/e2e/functions.env (never committed, never uploaded). RESEND_API_KEY is deliberately NOT
#    set: send-invitation-email then records email_status = 'not_configured' (RESEND_NOT_CONFIGURED)
#    instead of sending, which verify-backend.sh asserts.
# 2. Starts `supabase functions serve` in the background (log: build/e2e/functions-serve.log).
#    JWT verification is off at the gateway, as in production (docs/api/receipts.md): each function
#    authenticates callers itself.
# 3. Wires receipts the same way as production "option B" (docs/api/push.md): the push migration's
#    pg_net trigger `handovers_request_receipt` reads two Vault secrets. They are created in the
#    local database pointing at the Kong gateway's address INSIDE the Docker network
#    (http://supabase_kong_<project_id>:8000/functions/v1), which the database container can reach.
#    push_webhook_secret is deliberately NOT set: send-push needs Firebase credentials, so the push
#    trigger stays a no-op. invite_webhook_secret IS set: create_invitation / resend_invitation call
#    send-invitation-email through pg_net (20261223000001_invitation_email.sql).
#
# scripts/e2e/verify-backend.sh then proves the wiring end to end (receipt_path appears).

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
load_supabase_env

PROJECT_ID="$(sed -n 's/^project_id *= *"\(.*\)"/\1/p' "$E2E_ROOT/supabase/config.toml")"
DB_CONTAINER="supabase_db_${PROJECT_ID}"
FUNCTIONS_URL_IN_DOCKER="http://supabase_kong_${PROJECT_ID}:8000/functions/v1"
SECRET="$(openssl rand -hex 32)"
INVITE_SECRET="$(openssl rand -hex 32)"

{
  printf 'RECEIPT_WEBHOOK_SECRET=%s\n' "$SECRET"
  printf 'INVITE_WEBHOOK_SECRET=%s\n' "$INVITE_SECRET"
  # The links in (unsent) invitation emails; the app is opened with handover:// in the flows.
  printf 'INVITE_LINK_BASE=%s\n' "https://handover-web-brown.vercel.app"
} > "$E2E_OUT/functions.env"
chmod 600 "$E2E_OUT/functions.env"

log "Starting supabase functions serve"
(cd "$E2E_ROOT" && nohup supabase functions serve --no-verify-jwt \
  --env-file "$E2E_OUT/functions.env" \
  --import-map supabase/functions/deno.json \
  > "$E2E_OUT/functions-serve.log" 2>&1 &)

# Wait until the gateway reaches the function (an unauthenticated POST must answer 401).
for i in $(seq 1 60); do
  code="$(curl -s -o /dev/null -w '%{http_code}' -X POST "$API_URL/functions/v1/generate-receipt" \
    -H 'Content-Type: application/json' -d '{}' || true)"
  [[ "$code" == 401 ]] && break
  sleep 3
done
[[ "$code" == 401 ]] || { tail -n 50 "$E2E_OUT/functions-serve.log" >&2; die "generate-receipt not reachable (last HTTP $code)"; }
log "Edge Functions are up (generate-receipt answered 401 without a secret, as expected)"
# Each function boots on its first request (a cold start can answer 502 for a while): retry.
wait_for() { # function expected-status body
  local fn="$1" want="$2" body="$3" code=""
  for _ in $(seq 1 40); do
    code="$(curl -s -o /dev/null -w '%{http_code}' -X POST "$API_URL/functions/v1/$fn" \
      -H 'Content-Type: application/json' -d "$body" || true)"
    [[ "$code" == "$want" ]] && return 0
    sleep 3
  done
  tail -n 50 "$E2E_OUT/functions-serve.log" >&2
  die "$fn not ready (last HTTP $code, expected $want)"
}
# Without the webhook secret send-invitation-email must refuse (401); an empty body is a 400 for
# accept-invitation-signup (no token).
wait_for send-invitation-email 401 '{}'
wait_for accept-invitation-signup 400 '{}'
log "Invitation functions are up"

log "Writing Vault secrets in $DB_CONTAINER"
docker exec -i "$DB_CONTAINER" psql -v ON_ERROR_STOP=1 -U postgres -d postgres <<SQL
delete from vault.secrets where name in ('handover_functions_url', 'receipt_webhook_secret', 'invite_webhook_secret');
select vault.create_secret('$FUNCTIONS_URL_IN_DOCKER', 'handover_functions_url');
select vault.create_secret('$SECRET', 'receipt_webhook_secret');
select vault.create_secret('$INVITE_SECRET', 'invite_webhook_secret');
select case when to_regproc('private.request_receipt') is null
  then 'MISSING: pg_net receipt trigger was not created by the push migration'
  else 'ok: pg_net receipt trigger present' end as receipt_trigger;
select case when position('send-invitation-email' in pg_get_functiondef('private.invitation_email_request(uuid, text)'::regprocedure)) = 0
  then 'MISSING: pg_net invitation email request was not created by the invitation email migration'
  else 'ok: pg_net invitation email request present' end as invitation_email;
SQL
