#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SOURCE="$ROOT/android/app/build/screenshots"
DEST="$ROOT/View Engine/frontend/applications/mobile-app/native-renders"

if [[ ! -d "$SOURCE" ]]; then
  echo "Compose screenshots are missing. Run the Android ScreenshotTest first." >&2
  exit 1
fi

mkdir -p "$DEST"
cp "$SOURCE"/*.png "$DEST"/
cp "$ROOT/user-resources/design-references/sntch-final-visual-design.html" "$DEST/final-reference.html"
echo "Exported $(find "$SOURCE" -maxdepth 1 -name '*.png' | wc -l) Compose screenshots to $DEST"
