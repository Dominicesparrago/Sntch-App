"""Refresh the committed explorer previews from the Android screenshot suite."""
from pathlib import Path
from PIL import Image

root = Path(__file__).resolve().parents[2]
renders = root / "android/app/build/screenshots"
output = root / "explorer/src/assets/sntch"
sources = sorted(renders.glob("*.png"))
if not sources:
    raise SystemExit("No Android test renders found; run tools/visual_test.sh first.")
output.mkdir(parents=True, exist_ok=True)
for source in sources:
    with Image.open(source) as image:
        image.thumbnail((560, 1216), Image.Resampling.LANCZOS)
        image.save(output / f"{source.stem}.webp", quality=90, method=6)
