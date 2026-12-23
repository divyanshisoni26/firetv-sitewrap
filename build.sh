#!/bin/bash
# Usage: ./build.sh "App Name" https://site.com [dpad|cursor]
# Builds out/<slug>.apk  (needs: aapt zipalign apksigner dalvik-exchange javac keytool, python3-pil)
#
# Optional environment:
#   URLBAR=true            browser build: address bar, bookmarks, D-pad focus helpers
#   AGENT=tv|desktop|mobile  how the site sees the device (default: tv)
#   ZOOM=100               text size in percent (75-200)
#   LOCK=true              keep the app on the starting website (links elsewhere are blocked)
#   ADBLOCK=true           block common ad and tracker servers
#   ICON_URL=https://...   image to use as the icon (default: the site's own icon)
#   INTRO_SOUND=file|url   your own intro sound (mp3/ogg/wav/m4a, up to 5 MB); default: the built-in one
#   UPDATE_REPO=owner/repo GitHub repo whose app-<slug> release the app checks for updates
#   KEYSTORE_B64           base64 of a .jks keystore to sign with (for CI; keeps the same key between builds)
#   KEYSTORE_PASS          keystore/key password (default: sitewrap)
#   KEY_ALIAS              key alias (default: sw)
set -euo pipefail

NAME="${1:-}"; URL="${2:-}"; MODE="${3:-dpad}"
usage() { echo "usage: $0 \"App Name\" https://url [dpad|cursor]" >&2; exit 1; }
[ -n "$NAME" ] && [ -n "$URL" ] || usage
case "$URL" in http://*|https://*) ;; *) echo "error: URL must start with http:// or https://" >&2; exit 1 ;; esac
case "$MODE" in dpad) CURSOR=false ;; cursor) CURSOR=true ;; *) echo "error: mode must be dpad or cursor" >&2; exit 1 ;; esac
URLBAR="${URLBAR:-false}"
case "$URLBAR" in true|false) ;; *) echo "error: URLBAR must be true or false" >&2; exit 1 ;; esac
AGENT="${AGENT:-tv}"; ZOOM="${ZOOM:-100}"; LOCK="${LOCK:-false}"; ADBLOCK="${ADBLOCK:-false}"
ICON_URL="${ICON_URL:-}"; UPDATE_REPO="${UPDATE_REPO:-}"; INTRO_SOUND="${INTRO_SOUND:-}"
for v in LOCK ADBLOCK; do
    case "${!v}" in true|false) ;; *) echo "error: $v must be true or false" >&2; exit 1 ;; esac
done
case "$AGENT" in
    tv)      UA="Mozilla/5.0 (Linux; Android 11; AFTKRT) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36" ;;
    desktop) UA="Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36" ;;
    mobile)  UA="Mozilla/5.0 (Linux; Android 11; Pixel 5) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36" ;;
    *) echo "error: AGENT must be tv, desktop or mobile" >&2; exit 1 ;;
esac
case "$ZOOM" in ''|*[!0-9]*) echo "error: ZOOM must be a number" >&2; exit 1 ;; esac
[ "$ZOOM" -ge 50 ] && [ "$ZOOM" -le 300 ] || { echo "error: ZOOM must be between 50 and 300" >&2; exit 1; }
case "$UPDATE_REPO" in ""|*/*) ;; *) echo "error: UPDATE_REPO must look like owner/repo" >&2; exit 1 ;; esac
KEYSTORE_PASS="${KEYSTORE_PASS:-sitewrap}"
KEY_ALIAS="${KEY_ALIAS:-sw}"

HERE="$(cd "$(dirname "$0")" && pwd)"
# Package segment: lowercase ASCII letters/digits/underscores, must start with a letter.
SLUG=$(printf '%s' "$NAME" | tr 'A-Z' 'a-z' | LC_ALL=C sed -e 's/[^a-z0-9]/_/g' -e 's/__*/_/g' -e 's/^_//' -e 's/_$//')
case "$SLUG" in [a-z]*) ;; "") SLUG="app" ;; *) SLUG="app_$SLUG" ;; esac
PKG="com.sitewrap.$SLUG"
ANDROID_JAR="${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}"
[ -f "$ANDROID_JAR" ] || { echo "error: $ANDROID_JAR not found (install libandroid-23-java)" >&2; exit 1; }

W="$HERE/work/$SLUG"; rm -rf "$W"
mkdir -p "$W/res/drawable-xhdpi" "$W/src/com/sitewrap/app" "$W/cls" "$HERE/out" "$HERE/keys"

# Icon + banner from the site's own logo (or ICON_URL); prints the accent colour for the UI.
ACCENT=$(python3 "$HERE/make_icons.py" "$NAME" "$W/res/drawable-xhdpi" "$URL" "$ICON_URL")

# Optional custom intro sound -> res/raw/intro.<ext>
if [ -n "$INTRO_SOUND" ]; then
    python3 - "$INTRO_SOUND" "$W/res/raw" <<'PY2'
import os, shutil, sys, urllib.parse, urllib.request
src, dest = sys.argv[1], sys.argv[2]
path = urllib.parse.urlparse(src).path if "://" in src else src
ext = os.path.splitext(path)[1].lower()
if ext not in (".mp3", ".ogg", ".wav", ".m4a"):
    sys.exit("error: INTRO_SOUND must be an .mp3, .ogg, .wav or .m4a file")
os.makedirs(dest, exist_ok=True)
out = os.path.join(dest, "intro" + ext)
if "://" in src:
    req = urllib.request.Request(src, headers={"User-Agent": "Mozilla/5.0"})
    with urllib.request.urlopen(req, timeout=30) as r, open(out, "wb") as f:
        f.write(r.read(5_000_001))
else:
    shutil.copyfile(src, out)
size = os.path.getsize(out)
if size > 5_000_000: sys.exit("error: INTRO_SOUND is larger than 5 MB")
if size < 1000: sys.exit("error: INTRO_SOUND looks empty")
print("intro sound: %s (%d KB)" % (os.path.basename(src), size // 1024), file=sys.stderr)
PY2
fi

# Fill templates with proper escaping (sed would mangle &, |, \ and quotes).
VERSION_CODE=$(( $(date +%s) / 60 ))
VERSION_NAME=$(date -u +%Y.%m.%d.%H%M)
UPDATE_TAG="app-$SLUG"
python3 - "$HERE/tpl" "$W" "$PKG" "$NAME" "$URL" "$CURSOR" "$URLBAR" "$VERSION_CODE" "$VERSION_NAME" \
    "$UA" "$ZOOM" "$LOCK" "$ADBLOCK" "$UPDATE_REPO" "$UPDATE_TAG" "$ACCENT" <<'PY'
import sys
from xml.sax.saxutils import escape
(tpl, w, pkg, name, url, cursor, urlbar, vcode, vname,
 ua, zoom, lock, adblock, repo, tag, accent) = sys.argv[1:]
def java_str(s):
    out = []
    for ch in s:
        if ch in '\\"': out.append('\\' + ch)
        elif ch == '\n': out.append('\\n')      # never \u000a: Java turns that into a real line break
        elif ch == '\r': out.append('\\r')
        elif ch == '\t': out.append('\\t')
        elif ord(ch) < 0x20 or ord(ch) > 0x7e: out.append('\\u%04x' % ord(ch))
        else: out.append(ch)
    return ''.join(out)
def xml_attr(s):
    # aapt also treats leading @/? and backslashes/quotes specially in resource values
    s = s.replace('\\', '\\\\').replace("'", "\\'").replace('"', '\\"')
    if s[:1] in '@?': s = '\\' + s
    return escape(s, {'"': '&quot;'})
def fill(src, dst, subs):
    t = open(src, encoding='utf-8').read()
    for k, v in subs.items():
        if k not in t: sys.exit('template %s is missing %s' % (src, k))
        t = t.replace(k, v)
    open(dst, 'w', encoding='utf-8').write(t)
fill(tpl + '/AndroidManifest.xml', w + '/AndroidManifest.xml',
     {'@PKG@': pkg, '@NAME@': xml_attr(name), '@VERSIONCODE@': vcode, '@VERSIONNAME@': vname})
fill(tpl + '/MainActivity.java', w + '/src/com/sitewrap/app/MainActivity.java',
     {'@APPNAME@': java_str(name), '@URL@': java_str(url), '@CURSOR@': cursor, '@URLBAR@': urlbar,
      '@UA@': java_str(ua), '@ZOOM@': zoom, '@LOCK@': lock, '@ADBLOCK@': adblock,
      '@UPDATE_REPO@': java_str(repo), '@UPDATE_TAG@': java_str(tag), '@VERSIONCODE@': vcode, '@ACCENT@': accent,
      '@PAGEJS@': java_str(open(tpl + '/page.js', encoding='utf-8').read().replace('__ACCENT__', '#' + accent[-6:]))})
PY

# Run a step, show its output minus noise, and stop the build if it fails.
run() {
    local log="$W/step.log"
    if ! "$@" >"$log" 2>&1; then
        grep -v -E '^(Picked up|warning: \[options\]|Note:|[0-9]+ warnings?$)' "$log" >&2 || true
        echo "error: step failed: $1" >&2; exit 1
    fi
    grep -v -E '^(Picked up|warning: \[options\]|Note:|[0-9]+ warnings?$)' "$log" || true
}

run javac -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath "$ANDROID_JAR" -d "$W/cls" "$W/src/com/sitewrap/app/MainActivity.java"
run dalvik-exchange --dex --output="$W/classes.dex" "$W/cls"
run aapt package -f -M "$W/AndroidManifest.xml" -S "$W/res" -I "$ANDROID_JAR" -F "$W/unsigned.apk"
(cd "$W" && run aapt add unsigned.apk classes.dex) >/dev/null
run zipalign -f 4 "$W/unsigned.apk" "$W/aligned.apk"

KS="$HERE/keys/sitewrap.jks"
if [ -n "${KEYSTORE_B64:-}" ]; then
    KS="$W/release.jks"
    printf '%s' "$KEYSTORE_B64" | base64 -d > "$KS"
elif [ ! -f "$KS" ]; then
    echo "note: creating a new signing key in keys/. Keep it: apps signed with another key cannot update this one." >&2
    run keytool -genkeypair -keystore "$KS" -storepass "$KEYSTORE_PASS" -keypass "$KEYSTORE_PASS" -alias "$KEY_ALIAS" \
        -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=SiteWrap"
fi
export KEYSTORE_PASS
run apksigner sign --ks "$KS" --ks-key-alias "$KEY_ALIAS" --ks-pass env:KEYSTORE_PASS --key-pass env:KEYSTORE_PASS \
    --out "$HERE/out/$SLUG.apk" "$W/aligned.apk"
rm -f "$W/release.jks"
# One line per build, used by ci/publish.sh: slug, version code, app name.
printf '%s\t%s\t%s\n' "$SLUG" "$VERSION_CODE" "$NAME" >> "$HERE/out/builds.tsv"
echo "built: $HERE/out/$SLUG.apk  (package $PKG, version $VERSION_NAME)"
