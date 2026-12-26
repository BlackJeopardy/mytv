#!/bin/sh
# Copies the Mountainous Mist and Woodland Cottage pictures to a TV running MyTV.
# Usage: tools/push-artwork.sh [adb serial, e.g. 192.168.1.50:5555]
set -e
cd "$(dirname "$0")/.."
ADB="adb${1:+ -s $1}"
DIR=/sdcard/Android/data/tv.mytv/files/backgrounds
$ADB shell mkdir -p "$DIR"
for f in artwork/*.jpg; do $ADB push "$f" "$DIR/" >/dev/null && echo "copied $(basename "$f")"; done
