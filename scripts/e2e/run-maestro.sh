#!/usr/bin/env bash
# Runs the Maestro flows against the connected device/emulator with the seeded values.
#
#   scripts/e2e/run-maestro.sh [extra maestro args...]
#   MAESTRO_TARGET=.maestro/flows/04_asset_creation.yaml scripts/e2e/run-maestro.sh   # one flow
#
# Reads build/e2e/seed.env (scripts/e2e/seed.sh). Results:
#   build/maestro/report.xml     JUnit report (one <testcase> per flow)
#   build/maestro/artifacts/     screenshots (takeScreenshot + failure screenshots), per-flow output
#   build/maestro/debug/         Maestro debug output (commands JSON, logs)
# Flows tagged requires-m4 are excluded (see .maestro/config.yaml) unless MAESTRO_CONFIG is set.

set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SEED="$ROOT/build/e2e/seed.env"
[[ -f "$SEED" ]] || { echo "[e2e] $SEED not found: run scripts/e2e/seed.sh first" >&2; exit 2; }

args=()
while IFS= read -r line; do
  [[ -z "$line" || "$line" == \#* ]] && continue
  args+=(-e "$line")
done < "$SEED"

OUT="$ROOT/build/maestro"
mkdir -p "$OUT/artifacts" "$OUT/debug"
export MAESTRO_CLI_NO_ANALYTICS=1 MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED=true
export MAESTRO_DRIVER_STARTUP_TIMEOUT="${MAESTRO_DRIVER_STARTUP_TIMEOUT:-180000}"

# MAESTRO_CONFIG=.maestro/config-full.yaml runs every flow, including requires-m4 (m4-preview job).
if [[ -n "${MAESTRO_CONFIG:-}" ]]; then
  selection=(--config "$MAESTRO_CONFIG")
else
  selection=(--exclude-tags requires-m4)
fi

cd "$ROOT"
maestro test "${MAESTRO_TARGET:-.maestro}" \
  "${selection[@]}" \
  --format junit --output "$OUT/report.xml" \
  --test-output-dir "$OUT/artifacts" \
  --debug-output "$OUT/debug" --flatten-debug-output \
  "${args[@]}" "$@"
