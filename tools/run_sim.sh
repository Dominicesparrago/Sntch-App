#!/usr/bin/env bash
# Runs the SNTCH host simulator: the firmware core served over HTTP.
#
# This is the same C++ core the ESP32 runs (firmware/lib/sntch_core), so it
# behaves like the real controller - same endpoints, same error codes, same
# session state machine. Use it to exercise the Android app without hardware.
#
#   bash tools/run_sim.sh [port] [data-dir]
#
# Default port 8080, data in .sim-data/. Teacher PIN: 246810.
# For a phone or emulator on another host use http://<this-PC-IP>:<port>.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

PORT="${1:-8080}"
DATA="${2:-$ROOT/.sim-data}"

# MSYS2's cc1plus needs its DLL directory on PATH; without this g++ fails with
# exit 127 and no diagnostic.
if [ -d /c/msys64/mingw64/bin ]; then
  export PATH="/c/msys64/mingw64/bin:/c/msys64/usr/bin:$PATH"
fi

EXE="$ROOT/.build/host_sim"
CXXFLAGS="-std=c++17 -O1 -Wall -Wextra"
# INVALID_SOCKET only exists in winsock2.h; POSIX needs it declared.
if [ "$(uname -s)" = "MINGW"* ] || [ "$(uname -s)" = "MSYS"* ]; then
  EXE="$ROOT/.build/host_sim.exe"
  CXXFLAGS="$CXXFLAGS -lws2_32"
else
  CXXFLAGS="$CXXFLAGS -DINVALID_SOCKET='(-1)' -pthread"
fi

if [ ! -x "$EXE" ]; then
  echo "== building host simulator =="
  mkdir -p "$ROOT/.build"
  # shellcheck disable=SC2086
  g++ $CXXFLAGS -I firmware/lib/sntch_core/include \
    tools/host_sim/main.cpp firmware/lib/sntch_core/src/*.cpp \
    -o "$EXE"
fi

mkdir -p "$DATA"
echo "Controller simulator: http://127.0.0.1:$PORT"
echo "Teacher PIN: 246810, data: $DATA"
echo "For a phone on the same network use http://<this-PC-IP>:$PORT, not 127.0.0.1."
exec "$EXE" "$PORT" "$DATA"
