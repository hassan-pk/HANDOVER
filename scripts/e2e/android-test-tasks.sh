#!/usr/bin/env bash
# Prints the Gradle task paths for the modules that HAVE instrumented tests (src/androidTest), e.g.
#   scripts/e2e/android-test-tasks.sh connectedDebugAndroidTest  ->  :core:database:connectedDebugAndroidTest
# Building test APKs for every module (root `assembleDebugAndroidTest`) runs D8 for ~15 empty test
# APKs in parallel and runs out of heap on a CI runner; only modules with tests need one.
set -euo pipefail
task="${1:?task name, e.g. assembleDebugAndroidTest}"
cd "$(dirname "${BASH_SOURCE[0]}")/../../android"
find . -path ./build-logic -prune -o -type d -path '*/src/androidTest' -print | sort | while read -r dir; do
  module="${dir#./}"; module="${module%/src/androidTest}"
  printf ':%s:%s\n' "${module//\//:}" "$task"
done
