#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" || $# -lt 2 || $# -gt 3 ]]; then
  echo "Usage: $0 INPUT_DIR OUTPUT.mp4 [FPS]"
  exit 2
fi

INPUT_DIR="$1"
OUTPUT="$2"
FPS="${3:-24}"

command -v ffmpeg >/dev/null 2>&1 || { echo "ERROR: ffmpeg not found in PATH" >&2; exit 2; }
[[ -d "$INPUT_DIR" ]] || { echo "ERROR: input directory not found: $INPUT_DIR" >&2; exit 2; }
[[ "$FPS" =~ ^[0-9]+([.][0-9]+)?$ ]] || { echo "ERROR: FPS must be numeric" >&2; exit 2; }
[[ -f "$INPUT_DIR/frame_000.png" ]] || { echo "ERROR: frame_000.png not found" >&2; exit 2; }

ffmpeg -y -framerate "$FPS" -i "$INPUT_DIR/frame_%03d.png" \
  -c:v libx264 -pix_fmt yuv420p -movflags +faststart "$OUTPUT"

echo "Video saved: $OUTPUT"
