#!/bin/bash
# Copies LiveView's captures off the phone over USB into captures/<date>/ (no Wi-Fi).
# Photos: Pictures/LiveView. Clips: Movies/LiveView. JSON sidecars: Documents/LiveView.
set -e
cd "$(dirname "$0")"
DEST=../captures/$(date +%Y-%m-%d)
mkdir -p "$DEST/photos" "$DEST/clips" "$DEST/json"
pull() { adb shell "ls '$1'" >/dev/null 2>&1 && adb pull "$1/." "$2" || echo "nothing in $1"; }
pull /sdcard/Pictures/LiveView "$DEST/photos"
pull /sdcard/Movies/LiveView "$DEST/clips"
pull /sdcard/Documents/LiveView "$DEST/json"
echo "Pulled to $(cd "$DEST" && pwd):"
ls "$DEST"/photos "$DEST"/clips "$DEST"/json | head -40
