#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

usage() {
  echo "Usage: $0 START.png TARGET.png OUTPUT_DIR [INTERMEDIATES]"
  echo "Env: RIFE_BIN=/path/to/rife-ncnn-vulkan RIFE_MODEL=/path/to/rife-v4.6/model GPU_ID=0"
}

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" || $# -lt 3 || $# -gt 4 ]]; then
  usage
  exit 2
fi

START="$1"
TARGET="$2"
OUT="$3"
INTERMEDIATES="${4:-20}"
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

# This build detects RIFE v4 support from the model path string.
if [[ "$RIFE_MODEL" != *rife-v4* ]]; then
  echo "ERROR: model path must contain 'rife-v4' for custom timestep support." >&2
  echo "Use the v4.6 model directory, not a generic folder name." >&2
  exit 2
fi

mkdir -p "$OUT"
cp "$START" "$OUT/frame_000.png"
CURRENT="$OUT/frame_000.png"

for ((i=1; i<=INTERMEDIATES; i++)); do
  REMAINING=$((INTERMEDIATES + 1 - i))
  STEP="$(awk -v r="$REMAINING" 'BEGIN { printf "%.8f", 1/(r+1) }')"
  NEXT="$OUT/frame_$(printf '%03d' "$i").png"
  echo "[$i/$INTERMEDIATES] timestep=$STEP"
  "$RIFE_BIN" -0 "$CURRENT" -1 "$TARGET" -o "$NEXT" -s "$STEP" -m "$RIFE_MODEL" -g "$GPU_ID"
  [[ -s "$NEXT" ]] || { echo "ERROR: RIFE did not create $NEXT" >&2; exit 3; }
  CURRENT="$NEXT"
done

FINAL_INDEX=$((INTERMEDIATES + 1))
cp "$TARGET" "$OUT/frame_$(printf '%03d' "$FINAL_INDEX").png"
echo "Done: $((INTERMEDIATES + 2)) frames saved in $OUT"
