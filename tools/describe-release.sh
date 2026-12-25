#!/bin/bash
# Writes update.json, which the app reads to find new versions. Used by the GitHub build.
# Usage: describe-release.sh <version> <folder with the APK>
set -euo pipefail
APK="panda-launcher-v$1.apk"
git log -1 --format=%B > "$2/notes.txt"
IFS=. read -r MAJOR MINOR PATCH <<< "$1"
jq -n --arg name "$1" --arg apk "$APK" --rawfile notes "$2/notes.txt" \
  --arg sha256 "$(sha256sum "$2/$APK" | cut -d' ' -f1)" \
  --argjson size "$(stat -c %s "$2/$APK")" \
  --argjson code "$((10#$MAJOR * 10000 + 10#$MINOR * 100 + 10#${PATCH:-0}))" \
  '{versionCode: $code, versionName: $name, apk: $apk, size: $size, sha256: $sha256, notes: $notes}' > "$2/update.json"
cat "$2/update.json"
