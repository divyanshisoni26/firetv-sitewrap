#!/bin/bash
# Usage: ./build.sh "App Name" https://site.com [cursor|dpad]
# Builds out/<AppName>.apk  (needs: aapt zipalign apksigner dalvik-exchange javac, python3-pil)
set -e
NAME="$1"; URL="$2"; MODE="${3:-dpad}"
[ -z "$NAME" ] || [ -z "$URL" ] && { echo "usage: $0 \"App Name\" https://url [cursor|dpad]"; exit 1; }
HERE="$(cd "$(dirname "$0")" && pwd)"
SLUG=$(echo "$NAME" | tr 'A-Z' 'a-z' | tr -c 'a-z0-9\n' '_' | sed 's/_*$//')
PKG="com.sitewrap.$SLUG"
ANDROID_JAR=/usr/lib/android-sdk/platforms/android-23/android.jar
W="$HERE/work/$SLUG"; rm -rf "$W"; mkdir -p "$W/res/drawable" "$W/src/com/sitewrap/app" "$W/cls" "$HERE/out" "$HERE/keys"
CURSOR=true; UAEXTRA=""; URLBAR=${URLBAR:-false}
[ "$MODE" = "dpad" ] && CURSOR=false
python3 "$HERE/make_icons.py" "$NAME" "$W/res/drawable"
sed -e "s|@PKG@|$PKG|" -e "s|@NAME@|$NAME|" "$HERE/tpl/AndroidManifest.xml" > "$W/AndroidManifest.xml"
sed -e "s|@URL@|$URL|" -e "s|@CURSOR@|$CURSOR|" -e "s|@UAEXTRA@|$UAEXTRA|" -e "s|@URLBAR@|$URLBAR|" -e "s|@STAMP@|$(date +%H%M)|" "$HERE/tpl/MainActivity.java" > "$W/src/com/sitewrap/app/MainActivity.java"
javac -nowarn -source 8 -target 8 -bootclasspath "$ANDROID_JAR" -d "$W/cls" "$W/src/com/sitewrap/app/MainActivity.java" 2>&1 | grep -v -E "^(warning|Note|[0-9]+ warning)" || true
dalvik-exchange --dex --output="$W/classes.dex" "$W/cls" 2>&1 | grep -v "Picked up" || true
aapt package -f -M "$W/AndroidManifest.xml" -S "$W/res" -I "$ANDROID_JAR" -F "$W/unsigned.apk"
(cd "$W" && aapt add unsigned.apk classes.dex >/dev/null)
zipalign -f 4 "$W/unsigned.apk" "$W/aligned.apk"
[ -f "$HERE/keys/sitewrap.jks" ] || keytool -genkeypair -keystore "$HERE/keys/sitewrap.jks" -storepass sitewrap -keypass sitewrap -alias sw -keyalg RSA -keysize 2048 -validity 9000 -dname "CN=SiteWrap" >/dev/null 2>&1
apksigner sign --ks "$HERE/keys/sitewrap.jks" --ks-pass pass:sitewrap --key-pass pass:sitewrap --out "$HERE/out/$SLUG.apk" "$W/aligned.apk"
echo "built: $HERE/out/$SLUG.apk  (package $PKG)"
