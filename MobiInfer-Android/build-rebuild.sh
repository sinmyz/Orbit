#!/usr/bin/env bash
set -euo pipefail

OFFICIAL_APK="${1:?usage: build-rebuild.sh /path/to/MobiInfer-Android-v0.5.16.1.apk [output.apk]}"
ROOT="$(cd "$(dirname "$0")" && pwd)"
APP="$ROOT/app"
OUT="${2:-$ROOT/../MobiInfer-Autopilot-v0.5.16.1.apk}"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
NDK_VERSION="${MOBI_NDK_VERSION:-28.2.13676358}"

test -f "$OFFICIAL_APK"
test -n "$SDK"
test -x "$ROOT/gradlew"
test -d "$SDK/platforms/android-36"

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/lib" "$TMP/assets"
unzip -q "$OFFICIAL_APK" 'lib/arm64-v8a/*' -d "$TMP/lib"
unzip -q "$OFFICIAL_APK" 'assets/linux-shell/*' -d "$TMP/assets"
mkdir -p "$ROOT/prebuilt-jni/arm64-v8a" "$APP/src/main/assets"
cp "$TMP/lib/lib/arm64-v8a/"*.so "$ROOT/prebuilt-jni/arm64-v8a/"
cp -a "$TMP/assets/assets/linux-shell" "$APP/src/main/assets/"

cd "$ROOT"
export ANDROID_HOME="$SDK" ANDROID_SDK_ROOT="$SDK" CI=true
./gradlew -PmobiPrebuiltJniDir="$ROOT/prebuilt-jni" \
  -PmobiNdkVersion="$NDK_VERSION" :app:assembleRelease \
  -x lintVitalAnalyzeRelease -x lintVitalReportRelease -x lintVitalRelease
UNSIGNED="$ROOT/app/build/outputs/apk/release/app-release-unsigned.apk"
mkdir -p "$(dirname "$OUT")"
KEYSTORE="$ROOT/signing/mobiinfer-autopilot.keystore"
"$SDK/build-tools/36.0.0/apksigner" sign \
  --ks "$KEYSTORE" --ks-pass pass:mobiinfer-autopilot \
  --key-pass pass:mobiinfer-autopilot --ks-key-alias mobiinfer-autopilot \
  --out "$OUT" "$UNSIGNED"
echo "signed APK: $OUT"
