#!/usr/bin/env bash
# Source this file from the repository root to use the existing user-local SDK.

_sntch_sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/sntch-toolchain/android-sdk}}"
if [[ ! -d "$_sntch_sdk/platforms/android-36" ]]; then
  echo "Android SDK platform 36 not found at $_sntch_sdk" >&2
  return 1 2>/dev/null || exit 1
fi

export ANDROID_HOME="$_sntch_sdk"
export ANDROID_SDK_ROOT="$_sntch_sdk"
if command -v java >/dev/null 2>&1; then
  _sntch_java="$(readlink -f "$(command -v java)")"
  export JAVA_HOME="$(dirname "$(dirname "$_sntch_java")")"
fi
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$JAVA_HOME/bin:$PATH"
unset _sntch_sdk _sntch_java
