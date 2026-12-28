#!/bin/sh
# Manual APK build (no Gradle): JDK 17 + Android SDK 34.
# Keystore + password live OUTSIDE the repo in ~/workspace/rishu-widget-apk/.
set -e
export JAVA_HOME="${JAVA_HOME:-$HOME/.local/jdk17}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
BT="$ANDROID_HOME/build-tools/34.0.0"
PATH="$JAVA_HOME/bin:$BT:$PATH"
SRC="$(cd "$(dirname "$0")" && pwd)"
OUT="${OUT:-$HOME/workspace/rishu-widget-apk}"
KS="${KS:-$OUT/rishuwidget.keystore}"
KS_PASS_FILE="${KS_PASS_FILE:-$OUT/keystore-password.txt}"
APK="$OUT/Rishu-Widget-v1.10.apk"

rm -rf "$OUT/build"
mkdir -p "$OUT/build/gen" "$OUT/build/classes" "$OUT/build/dex"

aapt2 compile --dir "$SRC/res" -o "$OUT/build/compiled.zip"
aapt2 link -o "$OUT/build/app-unsigned.apk" \
  -I "$ANDROID_HOME/platforms/android-34/android.jar" \
  --manifest "$SRC/AndroidManifest.xml" -R "$OUT/build/compiled.zip" \
  --auto-add-overlay --java "$OUT/build/gen" \
  --min-sdk-version 24 --target-sdk-version 34

javac -encoding UTF-8 -source 8 -target 8 \
  -bootclasspath "$ANDROID_HOME/platforms/android-34/android.jar" \
  -d "$OUT/build/classes" \
  $(find "$OUT/build/gen" -name "*.java") \
  "$SRC"/src/com/taslim/rishuwidget/*.java

jar --create --file "$OUT/build/classes.jar" -C "$OUT/build/classes" .
d8 --lib "$ANDROID_HOME/platforms/android-34/android.jar" \
  --output "$OUT/build/dex" "$OUT/build/classes.jar"

cp "$OUT/build/app-unsigned.apk" "$OUT/build/app-unaligned.apk"
cd "$OUT/build/dex" && zip -q -0 "$OUT/build/app-unaligned.apk" classes.dex
zipalign -f 4 "$OUT/build/app-unaligned.apk" "$OUT/build/app-aligned.apk"

PASS="$(cat "$KS_PASS_FILE")"
apksigner sign --ks "$KS" --ks-key-alias rishuwidget \
  --ks-pass "pass:$PASS" --key-pass "pass:$PASS" \
  --out "$APK" "$OUT/build/app-aligned.apk"
apksigner verify --verbose "$APK"
aapt dump badging "$APK" | head -5
echo "Built: $APK"
