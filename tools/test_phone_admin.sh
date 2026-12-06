#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p .build/phone_admin
src=firmware/lib/sntch_core
panel=firmware/lib/sntch_panel/src
qr=firmware/lib/sntch_qr/src
node tools/generate_panel.mjs --check
cc -std=c99 -O2 -Wall -Wextra -c "$qr/qrcodegen.c" -o .build/phone_admin/qr.o
flags=(-std=c++17 -O2 -Wall -Wextra '-DSNTCH_AP_PASSWORD="host-tests"' '-DSNTCH_TEACHER_PIN="58372649"'
  -DSNTCH_PHONE_ADMIN=1 -DSNTCH_HARDWARE_SIM=1 -I firmware/test/phone_admin_host -I firmware/src -I firmware/include
  -I "$src/include" -I "$panel" -I "$qr" -I firmware/phone_admin)
c++ "${flags[@]}" firmware/test/phone_admin_host/phone_admin.cpp firmware/phone_admin/*.cpp \
  "$src"/src/*.cpp .build/phone_admin/qr.o -o .build/phone_admin/tests
card=$(mktemp -d .build/phone_admin/card.XXXXXX)
trap 'rm -rf -- "$card"' EXIT
.build/phone_admin/tests "$card"
