#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
stamp="$(date -u +%Y%m%dT%H%M%SZ)-$$"
remote="/data/misc/perfetto-traces/leviathan-${stamp}.perfetto-trace"
local_file="${1:-leviathan-${stamp}.perfetto-trace}"
if [[ -e "$local_file" ]]; then
  echo "Refusing to overwrite $local_file" >&2
  exit 1
fi
adb shell perfetto --txt -c - -o "$remote" < "$here/leviathan-perfetto.pbtxt"
adb pull "$remote" "$local_file"
adb shell rm "$remote"
printf 'Trace saved locally: %s\n' "$local_file"
