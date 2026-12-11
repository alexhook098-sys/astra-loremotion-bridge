#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

usage() {
  cat <<'USAGE'
Usage: ./generate.sh START.png TARGET.png OUTPUT_DIR [INTERMEDIATES] [PRESET]
PRESET: fast | balanced | quality (default: balanced)

Env:
  RIFE_BIN=/path/to/rife-ncnn-vulkan
  RIFE_MODEL=/path/to/rife-v4.6/model
  GPU_ID=0
USAGE
}

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" || $# -lt 3 || $# -gt 5 ]]; then
  usage
  exit 2
fi

START="$1"
TARGET="$2"
OUT="$3"
INTERMEDIATES="${4:-20}"
PRESET="${5:-balanced}"
GPU_ID="${GPU_ID:-0}"
RIFE_BIN="${RIFE_BIN:-$HOME/rife-v4.6-adreno-no-precision/rife-v4.6/rife-ncnn-vulkan}"
RIFE_MODEL="${RIFE_MODEL:-$HOME/rife-v4.6-adreno-no-precision/rife-v4.6/model}"

[[ -f "$START" ]] || { echo "ERROR: start image not found: $START" >&2; exit 2; }
[[ -f "$TARGET" ]] || { echo "ERROR: target image not found: $TARGET" >&2; exit 2; }
[[ -x "$RIFE_BIN" ]] || { echo "ERROR: RIFE executable not found or not executable: $RIFE_BIN" >&2; exit 2; }
[[ -f "$RIFE_MODEL/flownet.param" && -f "$RIFE_MODEL/flownet.bin" ]] || {
  echo "ERROR: expected flownet.param and flownet.bin in: $RIFE_MODEL" >&2
  exit 2
}
[[ "$INTERMEDIATES" =~ ^[0-9]+$ ]] && (( INTERMEDIATES >= 1 )) || {
  echo "ERROR: INTERMEDIATES must be a positive integer" >&2
  exit 2
}
case "$PRESET" in
  fast|balanced|quality) ;;
  *) echo "ERROR: PRESET must be fast, balanced, or quality" >&2; exit 2 ;;
esac

# This build detects RIFE v4 support from the model path string.
if [[ "$RIFE_MODEL" != *rife-v4* ]]; then
  echo "ERROR: model path must contain 'rife-v4' for custom timestep support." >&2
  echo "Use the v4.6 model directory, not a generic folder name." >&2
  exit 2
fi

command -v python >/dev/null 2>&1 || { echo "ERROR: Python is required." >&2; exit 2; }
python -c 'from PIL import Image' >/dev/null 2>&1 || {
  echo "ERROR: Pillow is required. Install it with: pip install pillow" >&2
  exit 2
}

mkdir -p "$OUT/prepared"
PREP_DIR="$OUT/prepared"

# Remove old numbered frames so a rerun cannot leave stale frames behind.
rm -f "$OUT"/frame_[0-9][0-9][0-9].png

python - "$START" "$TARGET" "$PREP_DIR" "$PRESET" <<'PY'
import sys
from pathlib import Path
from PIL import Image

start_path, target_path, out_dir, preset = sys.argv[1:]
width_caps = {"fast": 240, "balanced": 360, "quality": 480}
cap = width_caps[preset]

with Image.open(start_path) as im:
    start = im.convert("RGB")
with Image.open(target_path) as im:
    target = im.convert("RGB")

sw, sh = start.size
tw, th = target.size
if not sw or not sh or not tw or not th:
    raise SystemExit("ERROR: input image has an invalid size")

start_ratio = sw / sh
target_ratio = tw / th
if abs(start_ratio - target_ratio) / start_ratio > 0.01:
    raise SystemExit(
        "ERROR: start and target aspect ratios differ by more than 1%. "
        "Crop/align them to the same aspect ratio before interpolation."
    )

# Never upscale. Use one shared output size for both images.
work_width = min(cap, sw, tw)
work_height = max(1, round(work_width / start_ratio))
size = (work_width, work_height)

resampling = getattr(Image, "Resampling", Image).LANCZOS
start = start.resize(size, resampling)
target = target.resize(size, resampling)

out = Path(out_dir)
out.mkdir(parents=True, exist_ok=True)
start.save(out / "start.png", format="PNG", optimize=True)
target.save(out / "target.png", format="PNG", optimize=True)

print(f"Preset: {preset} (maximum width {cap}px)")
print(f"Prepared both inputs: {size[0]}x{size[1]} (aspect ratio preserved; no upscaling)")
PY

PREP_START="$PREP_DIR/start.png"
PREP_TARGET="$PREP_DIR/target.png"
cp "$PREP_START" "$OUT/frame_000.png"
CURRENT="$OUT/frame_000.png"

for ((i=1; i<=INTERMEDIATES; i++)); do
  REMAINING=$((INTERMEDIATES + 1 - i))
  STEP="$(awk -v r="$REMAINING" 'BEGIN { printf "%.8f", 1/(r+1) }')"
  NEXT="$OUT/frame_$(printf '%03d' "$i").png"
  echo "[$i/$INTERMEDIATES] timestep=$STEP"
  "$RIFE_BIN" -0 "$CURRENT" -1 "$PREP_TARGET" -o "$NEXT" -s "$STEP" -m "$RIFE_MODEL" -g "$GPU_ID"
  [[ -s "$NEXT" ]] || { echo "ERROR: RIFE did not create $NEXT" >&2; exit 3; }
  CURRENT="$NEXT"
done

FINAL_INDEX=$((INTERMEDIATES + 1))
cp "$PREP_TARGET" "$OUT/frame_$(printf '%03d' "$FINAL_INDEX").png"
echo "Done: $((INTERMEDIATES + 2)) frames saved in $OUT"
echo "Prepared source images are preserved in: $PREP_DIR"
