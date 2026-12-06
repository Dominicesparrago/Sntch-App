#!/usr/bin/env bash
# Renders every app screen to PNG without a phone and without an emulator.
#
#   bash tools/visual_test.sh
#
# Output: android/app/build/screenshots/*.png
#
# The Robolectric test starts its own in-process HTTP stub for the
# controller, so no simulator has to be running.
#
# Requires a JDK 17+ and an Android SDK with platforms;android-36:
#   export JAVA_HOME=/path/to/jdk
#   export ANDROID_HOME=/path/to/android-sdk
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

: "${JAVA_HOME:?set JAVA_HOME to a JDK 17 or newer}"
: "${ANDROID_HOME:?set ANDROID_HOME to an Android SDK with platforms;android-36}"

echo "== rendering screens =="
# `bash gradlew` because the checked-out wrapper has no exec bit on Linux.
(
  cd android
  bash gradlew :app:testDebugUnitTest \
    --tests "com.sntch.app.ui.ScreenshotTest" \
    --console=plain
)

echo
echo "Screenshots: $ROOT/android/app/build/screenshots"
ls -1 "$ROOT/android/app/build/screenshots" 2>/dev/null || true
