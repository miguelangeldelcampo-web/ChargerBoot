#!/usr/bin/env bash
# Build using Android SDK 35 and standard JDK (or ECJ if supplied).
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_JAR:?Set ANDROID_JAR to platforms/android-35/android.jar}"
: "${BUILD_TOOLS:?Set BUILD_TOOLS to build-tools/35.0.0}"
: "${KEYSTORE:?Set KEYSTORE to an existing private signing keystore}"
: "${KEY_ALIAS:?Set KEY_ALIAS to the signing alias}"
: "${KS_PASS:?Set KS_PASS (store password, passed via env to apksigner)}"
export KS_PASS
: "${KEY_PASS:=$KS_PASS}"
export KEY_PASS
OUT="${OUTPUT_DIR:-$PWD/build/standalone}"
mkdir -p "$OUT"
OUT="$(cd "$OUT" && pwd)"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/gen"
"$BUILD_TOOLS/aapt2" compile --dir app/src/main/res -o "$WORK/res.zip"
"$BUILD_TOOLS/aapt2" link -I "$ANDROID_JAR" --manifest app/src/main/AndroidManifest.xml --java "$WORK/gen" --min-sdk-version 26 --target-sdk-version 30 --version-code 110 --version-name 1.1.0 -A app/src/main/assets -o "$WORK/app.unsigned.apk" "$WORK/res.zip"
mapfile -t JAVA_SOURCES < <(find app/src/main/java "$WORK/gen" -name '*.java')
if [[ -n "${ECJ_JAR:-}" ]]; then
  java -jar "$ECJ_JAR" -source 1.8 -target 1.8 -proc:none -bootclasspath "$ANDROID_JAR:$BUILD_TOOLS/core-lambda-stubs.jar" -d "$WORK/classes" "${JAVA_SOURCES[@]}"
else
  javac -source 8 -target 8 -bootclasspath "$ANDROID_JAR:$BUILD_TOOLS/core-lambda-stubs.jar" -d "$WORK/classes" "${JAVA_SOURCES[@]}"
fi
mapfile -t CLASS_FILES < <(find "$WORK/classes" -name '*.class')
"$BUILD_TOOLS/d8" --min-api 26 --lib "$ANDROID_JAR" --output "$WORK/dex" "${CLASS_FILES[@]}"
(cd "$WORK/dex" && zip -q -0 "$WORK/app.unsigned.apk" classes.dex)
"$BUILD_TOOLS/zipalign" -f 4 "$WORK/app.unsigned.apk" "$WORK/aligned.apk"
"$BUILD_TOOLS/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass env:KS_PASS --key-pass env:KEY_PASS --out "$OUT/ChargerBoot_v1.1.0.apk" "$WORK/aligned.apk"
"$BUILD_TOOLS/apksigner" verify --verbose --print-certs "$OUT/ChargerBoot_v1.1.0.apk"
"$BUILD_TOOLS/zipalign" -c 4 "$OUT/ChargerBoot_v1.1.0.apk"
