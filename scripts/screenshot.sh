#!/usr/bin/env bash
# Captures the connected Karoo's screen into docs/screenshots/<name>.png for the README.
#   scripts/screenshot.sh <name> [top bottom [left right]]   # optional crop, in pixels
# Retake the affected screenshots whenever a field's visuals change.
set -euo pipefail
PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$PROJECT_DIR/scripts/env.sh"

NAME="${1:?usage: scripts/screenshot.sh <name> [top bottom [left right]]}"
[[ "$NAME" =~ ^[a-z0-9-]+$ ]] || { echo "name must be lowercase letters, digits and dashes" >&2; exit 2; }
OUT="$PROJECT_DIR/docs/screenshots/$NAME.png"
mkdir -p "$(dirname "$OUT")"

TMP="$(mktemp --suffix=.png)"
trap 'rm -f "$TMP"' EXIT
adb exec-out screencap -p > "$TMP"
if [[ $# -ge 3 ]]; then
    java "$PROJECT_DIR/scripts/CropPng.java" "$TMP" "$OUT" "${@:2}"
else
    cp "$TMP" "$OUT"
fi
echo "Saved $OUT"
