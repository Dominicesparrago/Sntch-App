#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

core=firmware/lib/sntch_core
test_dir=firmware/test/hardware_v2
mkdir -p .build
out=$(mktemp -d .build/hardware-v2-tests.XXXXXXXX)
trap 'rm -rf -- "$out"' EXIT
compiler=${CXX:-c++}
flags=(-std=c++17 -O1 -Wall -Wextra -Werror -I "$core/include" -I firmware/include -I firmware/src)

for source in "$core"/src/*.cpp; do
  name=${source##*/}
  "$compiler" "${flags[@]}" -c "$source" -o "$out/${name%.cpp}.o"
done

for suite in "$test_dir"/*_test.cpp; do
  name=${suite##*/}
  executable="$out/${name%.cpp}"
  "$compiler" "${flags[@]}" "$suite" "$out"/*.o -o "$executable"
  "$executable"
done

"$compiler" "${flags[@]}" firmware/test/core_tests.cpp "$out"/*.o -o "$out/core_tests"
"$out/core_tests"
