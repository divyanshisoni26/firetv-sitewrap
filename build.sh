#!/bin/bash
# Usage: ./build.sh "App Name" https://site.com [dpad|cursor]
# Builds out/<slug>.apk  (needs: aapt zipalign apksigner dalvik-exchange javac keytool, python3-pil)
#
# Optional environment:
#   URLBAR=true            address bar (hold Menu) + remember last page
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
mkdir -p "$W/res/drawable" "$W/src/com/sitewrap/app" "$W/cls" "$HERE/out" "$HERE/keys"

python3 "$HERE/make_icons.py" "$NAME" "$W/res/drawable"

# Fill templates with proper escaping (sed would mangle &, |, \ and quotes).
VERSION_CODE=$(( $(date +%s) / 60 ))
python3 - "$HERE/tpl" "$W" "$PKG" "$NAME" "$URL" "$CURSOR" "$URLBAR" "$VERSION_CODE" <<'PY'
import sys
from xml.sax.saxutils import escape
tpl, w, pkg, name, url, cursor, urlbar, vcode = sys.argv[1:]
def java_str(s):
    out = []
    for ch in s:
        if ch in '\\"': out.append('\\' + ch)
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
     {'@PKG@': pkg, '@NAME@': xml_attr(name), '@VERSIONCODE@': vcode})
fill(tpl + '/MainActivity.java', w + '/src/com/sitewrap/app/MainActivity.java',
     {'@URL@': java_str(url), '@CURSOR@': cursor, '@URLBAR@': urlbar})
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
echo "built: $HERE/out/$SLUG.apk  (package $PKG)"
