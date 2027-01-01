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
#                                   (RESEND_NOT_CONFIGURED); the emailed token is not the inviter's,
#                                   and nothing that was stored contains either
#   invitation_public_preview_anon  the anon key previews an invitation: masked address, no email;
#                                   only the emailed link needs no confirmation
#   invitation_resend_rate_limited  resending within a minute is refused (RATE_LIMITED)
#   accept_invitation_signup        a person without an account signs up with the emailed token (no
#                                   confirmation email), can sign in at once and is a member;
#                                   for an address with an account the answer is ACCOUNT_EXISTS
#   invitation_inviter_token_proves_nothing
#                                   with the token the inviter got, no confirmed account, no sign-in and
#                                   no membership come out; the invitation stays pending
#   invitation_shared_link_join     that link joins after the address is confirmed with the real email
#                                   (Mailpit); a second try with another password changes nothing
#
# The emailed token is read from the mailbox that seed.sh installs. Needs scripts/e2e/seed.sh and scripts/e2e/serve-functions.sh to have run.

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
# What the invited inbox got: the last token handed to send-invitation-email (see seed.sh).
mailed() { admin_get "/rest/v1/e2e_mailbox?invitation_id=eq.$1&select=token&order=id.desc&limit=1" | jq -r '.[0].token // empty' || true; }
mailed_token="$(mailed "$inv_id")"
status="" error=""
for _ in $(seq 1 30); do
  row="$(admin_get "/rest/v1/organization_invitations?id=eq.$inv_id&select=email_status,email_error" || echo '[]')"
  status="$(jq -r '.[0].email_status' <<<"$row")" error="$(jq -r '.[0].email_error' <<<"$row")"
  [[ "$status" == not_configured || "$status" == sent || "$status" == failed ]] && break
  sleep 2
done
# The tokens must not be stored anywhere pg_net keeps after sending (net._http_response holds the
# function's answers), nor in the audit trail.
leaks="$(docker exec "$DB_CONTAINER" psql -At -U postgres -d postgres -c \
  "select (select count(*) from net._http_response where content like any (array['%$inv_token%', '%$mailed_token%']))
        + (select count(*) from public.audit_logs where coalesce(before::text,'') || coalesce(after::text,'') like any (array['%$inv_token%', '%$mailed_token%']))" 2>&1 || true)"
if [[ -n "$inv_token" && -n "$mailed_token" && "$mailed_token" != "$inv_token" && "$queued" == queued && "$status" == not_configured && "$error" == RESEND_NOT_CONFIGURED && "$leaks" == 0 ]]; then
  record invitation_email_not_configured pass "" $((SECONDS - start))
else
  record invitation_email_not_configured fail "create_invitation email_status '$queued'; after the function: status '$status', error '$error'; token copies found: '$leaks'" $((SECONDS - start))
fi

start=$SECONDS
preview="$(http POST /rest/v1/rpc/invitation_public_preview "$(jq -nc --arg t "$inv_token" '{p_token:$t}')" "$ANON_KEY" || true)"
mailed_preview="$(http POST /rest/v1/rpc/invitation_public_preview "$(jq -nc --arg t "$mailed_token" '{p_token:$t}')" "$ANON_KEY" || true)"
if [[ "$(jq -r '.status' <<<"$preview")" == pending && "$(jq -r '.organization_name' <<<"$preview")" == "$ORG_NAME" \
      && "$(jq -r '.email_masked' <<<"$preview")" == "e•••@example.com" && "$(jq -r 'has("email")' <<<"$preview")" == false \
      && "$(jq -r '.email_confirmation_required' <<<"$preview")" == true \
      && "$(jq -c 'del(.email_confirmation_required)' <<<"$preview")" == "$(jq -c 'del(.email_confirmation_required)' <<<"$mailed_preview")" \
      && "$(jq -r '.email_confirmation_required' <<<"$mailed_preview")" == false ]]; then
  record invitation_public_preview_anon pass "" $((SECONDS - start))
else
  record invitation_public_preview_anon fail "anon preview answered: $preview; for the emailed link: $mailed_preview" $((SECONDS - start))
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

# accept-invitation-signup with TOKEN and PASSWORD -> body, then the HTTP status on the last line.
invitation_signup() {
  curl -sS -X POST "$API_URL/functions/v1/accept-invitation-signup" -H "apikey: $ANON_KEY" \
    -H 'Content-Type: application/json' -w '\n%{http_code}' \
    -d "$(jq -nc --arg t "$1" --arg p "$2" '{token:$t, password:$p, full_name:"Ema Invitee"}')" || true
}
# Signing in -> "ok", or Supabase Auth's error code.
try_sign_in() {
  curl -sS -X POST "$API_URL/auth/v1/token?grant_type=password" -H "apikey: $ANON_KEY" -H 'Content-Type: application/json' \
    -d "$(jq -nc --arg e "$1" --arg p "$2" '{email:$e, password:$p}')" \
    | jq -r 'if .access_token then "ok" else (.error_code // "unknown") end' || true
}
# "status/role" of EMAIL in the organization, or "none".
membership() {
  local user
  user="$(admin_get "/rest/v1/profiles?email=eq.$1&select=id" | jq -r '.[0].id // empty' || true)"
  [[ -n "$user" ]] || { echo none; return; }
  admin_get "/rest/v1/organization_members?organization_id=eq.$ORG_ID&user_id=eq.$user&select=status,role" \
    | jq -r '.[0] | if . then "\(.status)/\(.role)" else "none" end' || true
}
invite() { # email -> create_invitation's answer
  rpc "$OWNER_TOKEN" create_invitation "$(jq -nc --arg o "$ORG_ID" --arg e "$1" \
    '{p_organization_id:$o, p_email:$e, p_role:"member"}')" || true
}

# ── The emailed link: one step ──
start=$SECONDS
signup="$(invitation_signup "$mailed_token" "$PASSWORD")"
signup_code="${signup##*$'\n'}" signup_body="${signup%$'\n'*}"
signed_in="$(try_sign_in "$invitee" "$PASSWORD")"
member_status="$(membership "$invitee")"
# An invitation for an address that has an account: both of its links say so.
existing="$(invite "$EXISTING_INVITEE_EMAIL")"
exists_codes=""
for token in "$(mailed "$(jq -r .invitation_id <<<"$existing")")" "$(jq -r .token <<<"$existing")"; do
  exists="$(invitation_signup "$token" "$PASSWORD")"
  exists_codes+="${exists##*$'\n'}:$(jq -r '.error.code' <<<"${exists%$'\n'*}") "
done
if [[ "$signup_code" == 200 && "$(jq -r .status <<<"$signup_body")" == joined && "$signed_in" == ok \
      && "$member_status" == active/member && "$exists_codes" == "409:ACCOUNT_EXISTS 409:ACCOUNT_EXISTS " ]]; then
  record accept_invitation_signup pass "" $((SECONDS - start))
else
  record accept_invitation_signup fail "signup HTTP $signup_code ($signup_body); sign-in '$signed_in'; membership '$member_status'; existing account '$exists_codes'" $((SECONDS - start))
fi

# ── The link the inviter has: no proof of the inbox ──
# What the inviter can do with it, for an address that has no account. They must not end up with an
# account that works, and the invitation must still be there for the person it is for.
start=$SECONDS
shared="e2e-sharedlink-$RUN_ID@example.com"
created="$(invite "$shared")"
link_token="$(jq -r '.token // empty' <<<"$created")" link_id="$(jq -r '.invitation_id // empty' <<<"$created")"
link_preview="$(http POST /rest/v1/rpc/invitation_public_preview "$(jq -nc --arg t "$link_token" '{p_token:$t}')" "$ANON_KEY" \
  | jq -r .email_confirmation_required || true)"
signup="$(invitation_signup "$link_token" "$PASSWORD")"
signup_code="${signup##*$'\n'}" signup_body="${signup%$'\n'*}"
confirmed="$(docker exec "$DB_CONTAINER" psql -At -U postgres -d postgres -c \
  "select count(*) || ' account, confirmed: ' || coalesce(max(email_confirmed_at)::text, 'never') from auth.users where email = '$shared'" 2>&1 || true)"
signed_in="$(try_sign_in "$shared" "$PASSWORD")"
member_status="$(membership "$shared")"
invitation="$(admin_get "/rest/v1/organization_invitations?id=eq.$link_id&select=status" | jq -r '.[0].status' || true)"
if [[ "$link_preview" == true && "$signup_code" == 409 && "$(jq -r .error.code <<<"$signup_body")" == EMAIL_CONFIRMATION_REQUIRED \
      && "$confirmed" == "1 account, confirmed: never" && "$signed_in" == email_not_confirmed \
      && "$member_status" == none && "$invitation" == pending ]]; then
  record invitation_inviter_token_proves_nothing pass "" $((SECONDS - start))
else
  record invitation_inviter_token_proves_nothing fail "preview asks for confirmation: '$link_preview'; signup HTTP $signup_code ($signup_body); $confirmed; sign-in '$signed_in'; membership '$member_status'; invitation '$invitation'" $((SECONDS - start))
fi

# ── …but it still joins whoever opens the confirmation email ──
# Before that, somebody else tries the same link with another password: the waiting account keeps its own.
start=$SECONDS
other_password="Other-$PASSWORD"
invitation_signup "$link_token" "$other_password" >/dev/null
mail_url="${MAILPIT_URL:-${INBUCKET_URL:-http://127.0.0.1:54324}}"
confirm_link=""
for _ in $(seq 1 15); do
  message="$(curl -sS -G "$mail_url/api/v1/search" --data-urlencode "query=to:$shared" | jq -r '.messages[0].ID // empty' || true)"
  if [[ -n "$message" ]]; then
    confirm_link="$(curl -sS "$mail_url/api/v1/message/$message" | jq -r '.Text' | grep -oE 'https?://[^ )]+/auth/v1/verify[^ )]+' | head -n 1 || true)"
    [[ -n "$confirm_link" ]] && break
  fi
  sleep 2
done
# It answers with a redirect back to the app.
back_to="$(curl -sS -o /dev/null -w '%{redirect_url}' "$confirm_link" || true)"
with_other="$(try_sign_in "$shared" "$other_password")"
new_token="$(sign_in "$shared" "$PASSWORD" 2>/dev/null || true)"
rpc "$new_token" accept_invitation "$(jq -nc --arg t "$link_token" '{p_token:$t}')" >/dev/null || true
member_status="$(membership "$shared")"
if [[ "$back_to" == handover://auth-callback* && "$with_other" == invalid_credentials && "$member_status" == active/member ]]; then
  record invitation_shared_link_join pass "" $((SECONDS - start))
else
  record invitation_shared_link_join fail "confirmation link leads to '${back_to%%[#?]*}'; the other password: '$with_other'; membership '$member_status'" $((SECONDS - start))
fi

(( FAILURES == 0 ))
