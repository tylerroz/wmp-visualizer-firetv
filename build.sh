#!/usr/bin/env bash
# Gradle-free build: aapt2 -> javac -> d8 -> zipalign -> apksigner
# Usage: ./build.sh            build only
#        ./build.sh install    build, install and launch on $ANDROID_SERIAL
set -euo pipefail
cd "$(dirname "$0")"

ANDROID_HOME="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"
BT="$ANDROID_HOME/build-tools/36.0.0"
PLATFORM="$ANDROID_HOME/platforms/android-30/android.jar"
OUT=build
KEYSTORE="$HOME/.android/debug.keystore"
PKG=com.tylerroz.visualizer

rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"

echo "==> aapt2 compile + link"
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$PLATFORM" --manifest AndroidManifest.xml -A assets "$OUT/res.zip"

echo "==> javac"
javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 \
  -bootclasspath "$PLATFORM" -d "$OUT/classes" \
  $(find src -name '*.java')

echo "==> d8"
(cd "$OUT/classes" && jar cf ../classes.jar .)
"$BT/d8" --release --min-api 25 --lib "$PLATFORM" --output "$OUT/dex" "$OUT/classes.jar"

echo "==> package"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  keytool -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi

echo "==> sign"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --out "$OUT/visualizer.apk" "$OUT/aligned.apk"
echo "==> built $OUT/visualizer.apk"

if [ "${1:-}" = "install" ]; then
  adb install -r "$OUT/visualizer.apk"
  adb shell pm grant "$PKG" android.permission.RECORD_AUDIO
  # Notification-listener access lets the app read Spotify's (etc.) now-playing info
  adb shell cmd notification allow_listener "$PKG/$PKG.NowPlayingService"
  adb shell am force-stop "$PKG"
  adb shell am start -n "$PKG/.MainActivity"
fi
