#!/usr/bin/env bash
# Builds the host simulator and runs the HTTP end-to-end suite against it.
# The portable core unit suite is compiled separately; see docs/TESTING.md.
#
#   bash tools/native_build.sh
#
# Works on Linux and on MSYS2/Git-Bash on Windows. The end-to-end suite
# starts the simulator itself, so nothing has to be running beforehand.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

# MSYS2's cc1plus needs its DLL directory on PATH; without this g++ fails with
# exit 127 and no diagnostic.
if [ -d /c/msys64/mingw64/bin ]; then
  export PATH="/c/msys64/mingw64/bin:/c/msys64/usr/bin:$PATH"
fi

mkdir -p .build

EXE_SUFFIX=""
CXXFLAGS="-std=c++17 -O1 -Wall -Wextra"
if [ "$(uname -s)" = "MINGW"* ] || [ "$(uname -s)" = "MSYS"* ]; then
  EXE_SUFFIX=".exe"
  CXXFLAGS="$CXXFLAGS -lws2_32"
else
  CXXFLAGS="$CXXFLAGS -DINVALID_SOCKET='(-1)' -pthread"
fi

echo "== host simulator =="
# shellcheck disable=SC2086
g++ $CXXFLAGS -I firmware/lib/sntch_core/include \
  tools/host_sim/main.cpp firmware/lib/sntch_core/src/*.cpp \
  -o ".build/host_sim$EXE_SUFFIX"

echo
echo "== end-to-end protocol suite =="
SNTCH_SIM_EXE="$ROOT/.build/host_sim$EXE_SUFFIX" \
  SNTCH_E2E_DATA="$ROOT/.build/e2e-data" \
  SNTCH_E2E_PORT="${SNTCH_E2E_PORT:-8099}" \
  python3 tools/e2e_test.py
