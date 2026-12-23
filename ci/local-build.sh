#!/bin/bash
# Build an app on your own computer (macOS, Linux or WSL) with Docker, signed with your own key.
# Use it for things you don't want in a public GitHub repo, such as your own intro sound.
#
#   bash ci/local-build.sh "App Name" https://site.example [dpad|cursor]
#
# Environment (all optional):
#   KEYSTORE=~/sitewrap.jks   your signing key (default ~/sitewrap.jks); you are asked for its password
#   KEY_ALIAS=sw              key alias
#   INTRO_SOUND=~/Downloads/sound.mp3   your own intro sound (stays on this computer)
#   URLBAR, AGENT, ZOOM, LOCK, ADBLOCK, ICON_URL, UPDATE_REPO   same as build.sh
#
# The APK is written to out/. Install it with: adb install -r out/<name>.apk
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
[ $# -ge 2 ] || { echo "usage: $0 \"App Name\" https://url [dpad|cursor]" >&2; exit 1; }
command -v docker >/dev/null || { echo "error: Docker is not installed" >&2; exit 1; }
docker info >/dev/null 2>&1 || { echo "error: Docker is not running (open Docker Desktop first)" >&2; exit 1; }

KEYSTORE="${KEYSTORE:-$HOME/sitewrap.jks}"
KEYSTORE="${KEYSTORE/#\~/$HOME}"
[ -f "$KEYSTORE" ] || { echo "error: signing key not found: $KEYSTORE (set KEYSTORE=...)" >&2; exit 1; }
if [ -z "${KEYSTORE_PASS:-}" ]; then
    read -r -s -p "Password for $KEYSTORE: " KEYSTORE_PASS; echo
fi

mounts=(-v "$HERE":/src -v "$KEYSTORE":/keys/release.jks:ro)
sound_arg=""
if [ -n "${INTRO_SOUND:-}" ]; then
    case "$INTRO_SOUND" in
        http://*|https://*) sound_arg="$INTRO_SOUND" ;;
        *)
            INTRO_SOUND="${INTRO_SOUND/#\~/$HOME}"
            [ -f "$INTRO_SOUND" ] || { echo "error: sound file not found: $INTRO_SOUND" >&2; exit 1; }
            ext="${INTRO_SOUND##*.}"
            mounts+=(-v "$INTRO_SOUND":/sound/intro."$ext":ro)
            sound_arg="/sound/intro.$ext" ;;
    esac
fi

echo "Building in Docker (the first run downloads Ubuntu and the Android tools)..."
docker run --rm "${mounts[@]}" \
    -e KEYSTORE_PASS="$KEYSTORE_PASS" -e KEY_ALIAS="${KEY_ALIAS:-sw}" -e INTRO_SOUND="$sound_arg" \
    -e URLBAR="${URLBAR:-false}" -e AGENT="${AGENT:-tv}" -e ZOOM="${ZOOM:-100}" -e LOCK="${LOCK:-false}" \
    -e ADBLOCK="${ADBLOCK:-false}" -e ICON_URL="${ICON_URL:-}" -e UPDATE_REPO="${UPDATE_REPO:-}" \
    ubuntu:24.04 bash -c '
set -e
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq >/dev/null
apt-get install -y -qq --no-install-recommends aapt apksigner zipalign dalvik-exchange libandroid-23-java \
    python3-pil fonts-dejavu-core default-jdk-headless ca-certificates >/dev/null 2>&1
export KEYSTORE_B64="$(base64 -w0 /keys/release.jks)"
cd /src && bash build.sh "$0" "$1" "$2"
' "$1" "$2" "${3:-dpad}"
