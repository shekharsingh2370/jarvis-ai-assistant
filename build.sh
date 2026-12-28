#!/usr/bin/env bash
set -euo pipefail

SDK=/opt/android-sdk
BT="$SDK/build-tools/35.0.0"
PLATFORM="$SDK/platforms/android-35/android.jar"
ROOT="$(cd "$(dirname "$0")" && pwd)"
BUILD="$ROOT/build"
rm -rf "$BUILD"
mkdir -p "$BUILD/res" "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"

echo "1) Compiling resources with aapt2..."
"$BT/aapt2" compile --dir "$ROOT/res" -o "$BUILD/res/compiled.zip"

echo "2) Linking resources and generating R.java..."
"$BT/aapt2" link \
  -I "$PLATFORM" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  -o "$BUILD/base.apk" \
  "$BUILD/res/compiled.zip" \
  --auto-add-overlay

echo "3) Compiling Java sources..."
mapfile -t JAVA_FILES < <(find "$ROOT/src" "$BUILD/gen" -name "*.java")
javac --release 11 -cp "$PLATFORM" -d "$BUILD/classes" "${JAVA_FILES[@]}"

echo "4) Converting bytecode to DEX with d8..."
mapfile -t CLASS_FILES < <(find "$BUILD/classes" -name "*.class")
"$BT/d8" --lib "$PLATFORM" --min-api 26 --output "$BUILD/dex" "${CLASS_FILES[@]}"

echo "5) Adding classes.dex to APK..."
cp "$BUILD/base.apk" "$BUILD/unsigned.apk"
(cd "$BUILD/dex" && zip -q -j "$BUILD/unsigned.apk" classes.dex)

echo "6) Aligning APK with zipalign..."
"$BT/zipalign" -f 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"

echo "7) Signing APK with persistent debug keystore..."
KS_DIR="$HOME/.android"
mkdir -p "$KS_DIR"
KS="$KS_DIR/jarvis-debug.keystore"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -v -keystore "$KS" -storepass android -keypass android \
    -alias jarvis -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=JARVIS Assistant,O=Personal AI,C=IN" >/dev/null 2>&1
fi

OUT_APK="/home/antigravity/Jarvis-AI-Assistant.apk"
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --out "$OUT_APK" "$BUILD/aligned.apk"

echo "8) Verifying APK signature..."
"$BT/apksigner" verify --verbose "$OUT_APK"
ls -lh "$OUT_APK"
echo "BUILD SUCCESS: $OUT_APK"
