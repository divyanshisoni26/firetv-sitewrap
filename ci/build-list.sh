#!/bin/bash
# Builds every app listed in a file (default: apps.txt). One app per line:
#   App Name | https://site.example | mode=dpad browser=false agent=tv zoom=100 lock=false adblock=false icon=https://... sound=https://...
# Everything after the URL is optional. Blank lines and lines starting with # are skipped.
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
LIST="${1:-$HERE/apps.txt}"
n=0
while IFS= read -r line || [ -n "$line" ]; do
    line="${line%%$'\r'}"
    case "$line" in ''|'#'*) continue ;; esac
    IFS='|' read -r name url opts <<< "$line"
    name="$(echo "$name" | sed 's/^ *//; s/ *$//')"
    url="$(echo "$url" | sed 's/^ *//; s/ *$//')"
    mode=dpad; browser=false; agent=tv; zoom=100; lock=false; adblock=false; icon=""; sound=""
    for kv in ${opts:-}; do
        k="${kv%%=*}"; v="${kv#*=}"
        case "$k" in
            mode) mode="$v" ;; browser) browser="$v" ;; agent) agent="$v" ;; zoom) zoom="$v" ;;
            lock) lock="$v" ;; adblock) adblock="$v" ;; icon) icon="$v" ;; sound) sound="$v" ;;
            *) echo "error: unknown option '$k' for $name" >&2; exit 1 ;;
        esac
    done
    echo "::group::$name"
    URLBAR="$browser" AGENT="$agent" ZOOM="$zoom" LOCK="$lock" ADBLOCK="$adblock" ICON_URL="$icon" INTRO_SOUND="$sound" \
        bash "$HERE/build.sh" "$name" "$url" "$mode"
    echo "::endgroup::"
    n=$((n + 1))
done < "$LIST"
[ "$n" -gt 0 ] || { echo "error: no apps listed in $LIST" >&2; exit 1; }
echo "built $n app(s)"
