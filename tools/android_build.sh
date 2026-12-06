#!/usr/bin/env bash
# Builds the Android app and runs the JVM test suite.
#
#   bash tools/android_build.sh              # tests + debug APK
#   bash tools/android_build.sh --release    # tests + signed release APK
#
# Requires a JDK 17+ and an Android SDK with platforms;android-36:
#   export JAVA_HOME=/path/to/jdk
#   export ANDROID_HOME=/path/to/android-sdk
#
# Release signing reads android/keystore.properties (not committed) or the
# environment variables SNTCH_STORE_PASSWORD, SNTCH_KEY_PASSWORD and
# SNTCH_KEY_ALIAS. Without them the release APK is left unsigned.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT/android"

# `bash gradlew` because the checked-out wrapper has no exec bit on Linux.
GRADLE="bash gradlew"

case "${1:-debug}" in
  release)
    "$GRADLE" :app:testDebugUnitTest :app:assembleRelease --console=plain
    echo
    echo "APK: $ROOT/android/app/build/outputs/apk/release/app-release.apk"
    ;;
  *)
    "$GRADLE" :app:testDebugUnitTest :app:assembleDebug --console=plain
    echo
    echo "APK: $ROOT/android/app/build/outputs/apk/debug/app-debug.apk"
    ;;
esac
