#!/usr/bin/env bash
# Backend end-to-end checks that need no device: the receipt pipeline and account deletion, run
# against the LOCAL stack through the same RPCs and Edge Functions the app uses. Writes JUnit XML to
# build/e2e/backend-junit.xml so the job summary can report each check as PASSED / FAILED.
#
#   receipt_for_completed_handover  issue (owner -> member2) + accept => receipt_path + sha256 recorded
#                                   by generate-receipt, called by the pg_net trigger (no manual call)
#   receipt_pdf_hash_matches        the stored PDF's SHA-256 equals handovers.receipt_sha256
#   receipt_for_rejected_handover   issue + reject => rejection record generated
#   delete_account_edge_function    a fresh user deletes their account; the token stops working
#   invitation_email_not_configured create_invitation queues the email (pg_net, Vault secret
#                                   invite_webhook_secret) and send-invitation-email, without
#                                   RESEND_API_KEY, records email_status 'not_configured'
#                                   (RESEND_NOT_CONFIGURED); nothing it stored contains the token
#   invitation_public_preview_anon  the anon key previews an invitation: masked address, no email
#   invitation_resend_rate_limited  resending within a minute is refused (RATE_LIMITED)
#   accept_invitation_signup        a person without an account signs up with the token (no
#                                   confirmation email), can sign in at once and is a member;
#                                   a second sign-up with an existing account answers ACCOUNT_EXISTS
#
# Needs scripts/e2e/seed.sh and scripts/e2e/serve-functions.sh to have run.

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
load_supabase_env
load_seed

JUNIT="$E2E_OUT/backend-junit.xml"
CASES=()
FAILURES=0

record() { # name status(pass|fail) message seconds
  local name="$1" status="$2" msg="${3:-}" secs="${4:-0}"
  msg="$(printf '%s' "$msg" | sed 's/&/\&amp;/g; s/</\&lt;/g; s/>/\&gt;/g; s/"/\&quot;/g')"
  if [[ "$status" == pass ]]; then
    CASES+=("<testcase classname=\"backend\" name=\"$name\" time=\"$secs\"/>")
    log "PASSED $name"
  else
    CASES+=("<testcase classname=\"backend\" name=\"$name\" time=\"$secs\"><failure message=\"$msg\"/></testcase>")
    FAILURES=$((FAILURES + 1))
    log "FAILED $name: $msg"
  fi
}

write_junit() {
  {
    printf '<?xml version="1.0" encoding="UTF-8"?>\n'
    printf '<testsuites><testsuite name="backend" tests="%d" failures="%d">\n' "${#CASES[@]}" "$FAILURES"
    printf '%s\n' "${CASES[@]}"
    printf '</testsuite></testsuites>\n'
  } > "$JUNIT"
}


user_id() { http GET /auth/v1/user "" "$1" "$ANON_KEY" | jq -r .id; }
member_id() { admin_get "/rest/v1/organization_members?organization_id=eq.$ORG_ID&user_id=eq.$1&select=id" | jq -r '.[0].id'; }

OWNER_TOKEN="$(sign_in "$OWNER_EMAIL" "$PASSWORD")"
MEMBER2_TOKEN="$(sign_in "$MEMBER2_EMAIL" "$PASSWORD")"
OWNER_MEMBER="$(member_id "$(user_id "$OWNER_TOKEN")")"
MEMBER2_MEMBER="$(member_id "$(user_id "$MEMBER2_TOKEN")")"

new_asset() {
  rpc "$OWNER_TOKEN" create_asset "$(jq -nc --arg c "$(uuid)" --arg o "$ORG_ID" --arg n "$1" \
    '{p:{client_id:$c, organization_id:$o, name:$n, category:"Tool"}}')" | jq -r .id
}

issue_to_member2() { # asset_id -> handover id
  rpc "$OWNER_TOKEN" submit_handover "$(jq -nc --arg c "$(uuid)" --arg a "$(uuid)" --arg o "$ORG_ID" \
    --arg asset "$1" --arg s "$OWNER_MEMBER" --arg r "$MEMBER2_MEMBER" \
    '{p:{client_id:$c, organization_id:$o, type:"issue", asset_id:$asset, sender_member_id:$s,
         receiver_member_id:$r, sender_ack:{client_id:$a, condition:"good"},
         accessories:[{name:"Charger", quantity:1, present_at_send:true}]}}')" | jq -r .id
}

respond() { # handover_id decision notes
  rpc "$MEMBER2_TOKEN" respond_to_handover "$(jq -nc --arg h "$1" --arg c "$(uuid)" --arg d "$2" --arg n "$3" \
    '{p:{handover_id:$h, client_id:$c, decision:$d, condition:"good", notes:(if $n == "" then null else $n end)}}')" \
    | jq -r .status
}

wait_receipt() { # handover_id -> prints "path sha" or fails after 90 s
  local row
  for _ in $(seq 1 45); do
    row="$(admin_get "/rest/v1/handovers?id=eq.$1&select=receipt_path,receipt_sha256")"
    if [[ "$(jq -r '.[0].receipt_path' <<<"$row")" != null ]]; then
      jq -r '.[0] | "\(.receipt_path) \(.receipt_sha256)"' <<<"$row"
      return 0
    fi
    sleep 2
  done
  return 1
}

dump_net_responses() {
  local db="supabase_db_$(sed -n 's/^project_id *= *"\(.*\)"/\1/p' "$E2E_ROOT/supabase/config.toml")"
  docker exec "$db" psql -U postgres -d postgres -c \
    "select id, status_code, error_msg, left(content, 300) as content, created from net._http_response order by id desc limit 20" \
    > "$E2E_OUT/pg_net-responses.txt" 2>&1 || true
}
trap 'dump_net_responses; write_junit' EXIT

# ── Completed handover → receipt ─────────────────────────────────────────────
start=$SECONDS
asset="$(new_asset "Receipt Drill $RUN_ID" || true)"
handover="$(issue_to_member2 "$asset" || true)"
status="$(respond "$handover" confirmed "" || true)"
if [[ "$status" != completed ]]; then
  record receipt_for_completed_handover fail "respond_to_handover returned status '$status'" $((SECONDS - start))
  record receipt_pdf_hash_matches fail "no completed handover"
elif receipt="$(wait_receipt "$handover")"; then
  record receipt_for_completed_handover pass "" $((SECONDS - start))
  path="${receipt% *}" sha="${receipt#* }"
  curl -sS -o "$E2E_OUT/receipt-completed.pdf" "$API_URL/storage/v1/object/receipts/$path" \
    -H "apikey: $SERVICE_ROLE_KEY" -H "Authorization: Bearer $SERVICE_ROLE_KEY"
  actual="$(sha256sum "$E2E_OUT/receipt-completed.pdf" | cut -d' ' -f1)"
  if [[ "$actual" == "$sha" ]] && head -c 4 "$E2E_OUT/receipt-completed.pdf" | grep -q '%PDF'; then
    record receipt_pdf_hash_matches pass
  else
    record receipt_pdf_hash_matches fail "stored PDF sha256 $actual != recorded $sha"
  fi
else
  record receipt_for_completed_handover fail "receipt_path still null 90 s after completion (see pg_net-responses.txt, functions-serve.log)" $((SECONDS - start))
  record receipt_pdf_hash_matches fail "no receipt generated"
fi

# ── Rejected handover → rejection record ─────────────────────────────────────
start=$SECONDS
asset="$(new_asset "Reject Drill $RUN_ID" || true)"
handover="$(issue_to_member2 "$asset" || true)"
status="$(respond "$handover" rejected "Wrong item delivered" || true)"
if [[ "$status" != rejected ]]; then
  record receipt_for_rejected_handover fail "respond_to_handover returned status '$status'" $((SECONDS - start))
elif wait_receipt "$handover" >/dev/null; then
  record receipt_for_rejected_handover pass "" $((SECONDS - start))
else
  record receipt_for_rejected_handover fail "receipt_path still null 90 s after rejection" $((SECONDS - start))
fi

# ── delete-account Edge Function ─────────────────────────────────────────────
start=$SECONDS
doomed="e2e-delete-$RUN_ID@example.com"
create_user "$doomed" "$PASSWORD" "Dee Leted" >/dev/null
token="$(sign_in "$doomed" "$PASSWORD")"
body="$(curl -sS -X POST "$API_URL/functions/v1/delete-account" -H "Authorization: Bearer $token" \
  -H "apikey: $ANON_KEY" -H 'Content-Type: application/json' -d '{"confirm":"DELETE"}' -w '\n%{http_code}')"
code="${body##*$'\n'}"
after="$(curl -s -o /dev/null -w '%{http_code}' -X POST "$API_URL/auth/v1/token?grant_type=password" \
  -H "apikey: $ANON_KEY" -H 'Content-Type: application/json' \
  -d "$(jq -nc --arg e "$doomed" --arg p "$PASSWORD" '{email:$e, password:$p}')")"
if [[ "$code" == 200 && "$after" == 400 ]]; then
  record delete_account_edge_function pass "" $((SECONDS - start))
else
  record delete_account_edge_function fail "delete-account HTTP $code (${body%$'\n'*}); sign-in afterwards HTTP $after" $((SECONDS - start))
fi

# ── Invitation emails, public preview, resend, sign-up by invitation ─────────
DB_CONTAINER="supabase_db_$(sed -n 's/^project_id *= *"\(.*\)"/\1/p' "$E2E_ROOT/supabase/config.toml")"
invitee="e2e-emailinvite-$RUN_ID@example.com"
start=$SECONDS
created="$(rpc "$OWNER_TOKEN" create_invitation "$(jq -nc --arg o "$ORG_ID" --arg e "$invitee" \
  '{p_organization_id:$o, p_email:$e, p_role:"member"}')" || true)"
inv_token="$(jq -r '.token // empty' <<<"$created")"
inv_id="$(jq -r '.invitation_id // empty' <<<"$created")"
queued="$(jq -r '.email_status // empty' <<<"$created")"
status="" error=""
for _ in $(seq 1 30); do
  row="$(admin_get "/rest/v1/organization_invitations?id=eq.$inv_id&select=email_status,email_error" || echo '[]')"
  status="$(jq -r '.[0].email_status' <<<"$row")" error="$(jq -r '.[0].email_error' <<<"$row")"
  [[ "$status" == not_configured || "$status" == sent || "$status" == failed ]] && break
  sleep 2
done
# The token must not be stored anywhere pg_net keeps after sending (net._http_response holds the
# function's answers), nor in the audit trail.
leaks="$(docker exec "$DB_CONTAINER" psql -At -U postgres -d postgres -c \
  "select (select count(*) from net._http_response where content like '%' || '$inv_token' || '%')
        + (select count(*) from public.audit_logs where coalesce(before::text,'') || coalesce(after::text,'') like '%' || '$inv_token' || '%')" 2>&1 || true)"
if [[ -n "$inv_token" && "$queued" == queued && "$status" == not_configured && "$error" == RESEND_NOT_CONFIGURED && "$leaks" == 0 ]]; then
  record invitation_email_not_configured pass "" $((SECONDS - start))
else
  record invitation_email_not_configured fail "create_invitation email_status '$queued'; after the function: status '$status', error '$error'; token copies found: '$leaks'" $((SECONDS - start))
fi

start=$SECONDS
preview="$(http POST /rest/v1/rpc/invitation_public_preview "$(jq -nc --arg t "$inv_token" '{p_token:$t}')" "$ANON_KEY" || true)"
if [[ "$(jq -r '.status' <<<"$preview")" == pending && "$(jq -r '.organization_name' <<<"$preview")" == "$ORG_NAME" \
      && "$(jq -r '.email_masked' <<<"$preview")" == "e•••@example.com" && "$(jq -r 'has("email")' <<<"$preview")" == false ]]; then
  record invitation_public_preview_anon pass "" $((SECONDS - start))
else
  record invitation_public_preview_anon fail "anon preview answered: $preview" $((SECONDS - start))
fi

start=$SECONDS
resend_body="$(curl -sS -X POST "$API_URL/rest/v1/rpc/resend_invitation" -H "apikey: $ANON_KEY" \
  -H "Authorization: Bearer $OWNER_TOKEN" -H 'Content-Type: application/json' \
  -d "$(jq -nc --arg i "$inv_id" '{p_invitation_id:$i}')" || true)"
if [[ "$(jq -r '.message // empty' <<<"$resend_body")" == RATE_LIMITED ]]; then
  record invitation_resend_rate_limited pass "" $((SECONDS - start))
else
  record invitation_resend_rate_limited fail "resend right after create answered: $resend_body" $((SECONDS - start))
fi

start=$SECONDS
signup="$(curl -sS -X POST "$API_URL/functions/v1/accept-invitation-signup" -H "apikey: $ANON_KEY" \
  -H 'Content-Type: application/json' -w '\n%{http_code}' \
  -d "$(jq -nc --arg t "$inv_token" --arg p "$PASSWORD" '{token:$t, password:$p, full_name:"Ema Invitee"}')" || true)"
signup_code="${signup##*$'\n'}" signup_body="${signup%$'\n'*}"
new_token="$(sign_in "$invitee" "$PASSWORD" 2>/dev/null || true)"
member_status=""
if [[ -n "$new_token" && "$new_token" != null ]]; then
  new_user="$(user_id "$new_token" || true)"
  member_status="$(admin_get "/rest/v1/organization_members?organization_id=eq.$ORG_ID&user_id=eq.$new_user&select=status,role" \
    | jq -r '.[0] | "\(.status)/\(.role)"' || true)"
fi
# The same address again (a second invitation): the account exists now.
again="$(rpc "$OWNER_TOKEN" create_invitation "$(jq -nc --arg o "$ORG_ID" --arg e "$EXISTING_INVITEE_EMAIL" \
  '{p_organization_id:$o, p_email:$e, p_role:"member"}')" | jq -r .token || true)"
exists="$(curl -sS -X POST "$API_URL/functions/v1/accept-invitation-signup" -H "apikey: $ANON_KEY" \
  -H 'Content-Type: application/json' -w '\n%{http_code}' \
  -d "$(jq -nc --arg t "$again" --arg p "$PASSWORD" '{token:$t, password:$p, full_name:"Someone"}')" || true)"
exists_code="${exists##*$'\n'}" exists_body="${exists%$'\n'*}"
if [[ "$signup_code" == 200 && "$(jq -r .status <<<"$signup_body")" == joined && "$member_status" == active/member \
      && "$exists_code" == 409 && "$(jq -r .error.code <<<"$exists_body")" == ACCOUNT_EXISTS ]]; then
  record accept_invitation_signup pass "" $((SECONDS - start))
else
  record accept_invitation_signup fail "signup HTTP $signup_code ($signup_body); membership '$member_status'; existing account HTTP $exists_code ($exists_body)" $((SECONDS - start))
fi

(( FAILURES == 0 ))
