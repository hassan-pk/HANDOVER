#!/usr/bin/env bash
# Runs on the booted emulator (the script of reactivecircus/android-emulator-runner in
# .github/workflows/android-e2e.yml; also usable locally with any device attached):
#   1. instrumented tests: connectedDebugAndroidTest of every module with src/androidTest
#      (today :core:database: Room migration + DAO tests)
#   2. installs the debug APK (built against the local Supabase stack)
#   3. Maestro flows (scripts/e2e/run-maestro.sh)
#   4. logcat: streamed for the whole run, plus a final `adb logcat -d`
# Every stage runs even if an earlier one failed; each exit code is written to build/e2e/*.rc for
# the job summary, and the script fails if any stage failed.

set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
OUT="$ROOT/build/e2e"
mkdir -p "$OUT"
cd "$ROOT"

adb wait-for-device
adb shell getprop ro.build.version.release | sed 's/^/[e2e] Android /'
adb logcat -c || true
adb logcat -v threadtime > "$OUT/logcat-stream.txt" 2>&1 &
LOGCAT_PID=$!

echo "::group::Instrumented tests (connectedDebugAndroidTest)"
(cd android && ./gradlew $(../scripts/e2e/android-test-tasks.sh connectedDebugAndroidTest) --continue) 2>&1 | tee "$OUT/instrumented.log"
echo "${PIPESTATUS[0]}" > "$OUT/instrumented.rc"
echo "::endgroup::"

echo "::group::Install app"
# The optimized preview build (R8, release-like) is what testers install, so the flows run on it.
APK="$(ls android/app/build/outputs/apk/${E2E_APK_VARIANT:-preview}/*.apk | head -1)"
# The cached AVD can hold a build from an earlier run signed with another runner's debug key
# (INSTALL_FAILED_UPDATE_INCOMPATIBLE); every flow clears app data anyway, so start clean.
adb uninstall com.handover.app.debug >/dev/null 2>&1 || true
adb install -r -t "$APK" 2>&1 | tee "$OUT/install.log"
echo "${PIPESTATUS[0]}" > "$OUT/install.rc"
echo "::endgroup::"

echo "::group::Quiet the emulator"
# A freshly booted CI emulator is slow; system "isn't responding" dialogs (e.g. Pixel Launcher)
# would cover the app. Hide them (they are still logged) and go to the home screen.
adb shell settings put global hide_error_dialogs 1 || true
adb shell settings put secure anr_show_background 0 || true
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1 || true
adb shell input keyevent KEYCODE_HOME || true
echo "::endgroup::"

echo "::group::Maestro flows"
if [[ "$(cat "$OUT/install.rc")" == 0 ]]; then
  scripts/e2e/run-maestro.sh 2>&1 | tee "$OUT/maestro.log"
  echo "${PIPESTATUS[0]}" > "$OUT/maestro.rc"
else
  echo "[e2e] APK install failed: Maestro flows not run" | tee "$OUT/maestro.log"
  echo "not-run: APK install failed" > "$OUT/maestro.rc"
fi
echo "::endgroup::"

adb logcat -d -v threadtime > "$OUT/logcat.txt" 2>&1 || true
kill "$LOGCAT_PID" 2>/dev/null || true

for stage in instrumented install maestro; do
  [[ "$(cat "$OUT/$stage.rc")" == 0 ]] || { echo "[e2e] stage '$stage' did not pass ($(cat "$OUT/$stage.rc"))"; exit 1; }
done
