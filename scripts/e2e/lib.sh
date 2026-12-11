#!/usr/bin/env bash
# Shared helpers for the E2E scripts. Source it; it does not run anything by itself.
#
# Talks to a LOCAL Supabase stack (`supabase start`) only. The keys it uses are the well-known
# local development keys printed by `supabase status`; no production secret is ever needed.

set -euo pipefail

E2E_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
E2E_OUT="${E2E_OUT:-$E2E_ROOT/build/e2e}"
mkdir -p "$E2E_OUT"

log() { printf '[e2e] %s\n' "$*" >&2; }
die() { printf '[e2e] ERROR: %s\n' "$*" >&2; exit 1; }

# Loads API_URL, ANON_KEY and SERVICE_ROLE_KEY from the running local stack (once).
load_supabase_env() {
  if [[ -n "${API_URL:-}" && -n "${ANON_KEY:-}" && -n "${SERVICE_ROLE_KEY:-}" ]]; then return; fi
  local env_file="$E2E_OUT/supabase-status.env"
  (cd "$E2E_ROOT" && supabase status -o env) > "$env_file" 2>/dev/null \
    || die "supabase status failed: is the local stack running (supabase start)?"
  # shellcheck disable=SC1090
  set -a; source "$env_file"; set +a
  [[ -n "${API_URL:-}" ]] || die "API_URL missing from supabase status"
  [[ -n "${ANON_KEY:-}" ]] || die "ANON_KEY missing from supabase status"
  [[ -n "${SERVICE_ROLE_KEY:-}" ]] || die "SERVICE_ROLE_KEY missing from supabase status"
  export API_URL ANON_KEY SERVICE_ROLE_KEY
}

# http METHOD PATH [JSON] [BEARER] [APIKEY] -> prints body; fails on HTTP >= 400.
http() {
  local method="$1" path="$2" body="${3:-}" bearer="${4:-$SERVICE_ROLE_KEY}" apikey="${5:-}"
  [[ -n "$apikey" ]] || apikey="$bearer"
  local args=(-sS -X "$method" "$API_URL$path" -H "apikey: $apikey" -H "Authorization: Bearer $bearer"
    -H "Content-Type: application/json" -w '\n%{http_code}')
  [[ -n "$body" ]] && args+=(--data "$body")
  local out code
  out="$(curl "${args[@]}")"
  code="${out##*$'\n'}"
  out="${out%$'\n'*}"
  if (( code >= 400 )); then
    printf '[e2e] HTTP %s %s -> %s: %s\n' "$method" "$path" "$code" "$out" >&2
    return 1
  fi
  printf '%s' "$out"
}

# Creates a confirmed user through the Auth admin API; prints the user id.
create_user() {
  local email="$1" password="$2" name="$3"
  http POST /auth/v1/admin/users "$(jq -nc --arg e "$email" --arg p "$password" --arg n "$name" \
    '{email:$e, password:$p, email_confirm:true, user_metadata:{full_name:$n}}')" | jq -r .id
}

# Signs in with email + password; prints the access token.
sign_in() {
  local email="$1" password="$2"
  http POST '/auth/v1/token?grant_type=password' \
    "$(jq -nc --arg e "$email" --arg p "$password" '{email:$e, password:$p}')" "$ANON_KEY" \
    | jq -r .access_token
}

# rpc TOKEN NAME JSON -> calls a Postgres function as the signed-in user.
rpc() { http POST "/rest/v1/rpc/$2" "$3" "$1" "$ANON_KEY"; }

# rest_as TOKEN METHOD PATH [JSON] -> PostgREST as the signed-in user (RLS applies).
rest_as() { http "$2" "$3" "${4:-}" "$1" "$ANON_KEY"; }

# Service-role PostgREST read (bypasses RLS) for assertions.
admin_get() { http GET "$1"; }

uuid() { cat /proc/sys/kernel/random/uuid; }

# Exports the KEY=VALUE lines of build/e2e/seed.env (values may contain spaces; not shell-quoted).
load_seed() {
  local line
  [[ -f "$E2E_OUT/seed.env" ]] || die "$E2E_OUT/seed.env not found: run scripts/e2e/seed.sh first"
  while IFS= read -r line; do
    [[ -z "$line" || "$line" == \#* ]] && continue
    export "${line%%=*}=${line#*=}"
  done < "$E2E_OUT/seed.env"
}
