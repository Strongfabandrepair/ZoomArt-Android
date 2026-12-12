#!/usr/bin/env bash
# Builds a signed release APK + AAB with -PrequireReleaseSigning=true and verifies the APK signature.
# Credentials come from keystore.properties or the ZOOMART_UPLOAD_* environment variables.
set -euo pipefail
bash ./gradlew assembleRelease bundleRelease -PrequireReleaseSigning=true --console=plain
APK="$(ls app/build/outputs/apk/release/*.apk | head -n1)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
APKSIGNER="$(ls -1 "$SDK"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -n1)"
[ -n "$APKSIGNER" ] || { echo "apksigner not found under $SDK/build-tools" >&2; exit 1; }
"$APKSIGNER" verify --verbose --print-certs "$APK"
echo "Signed release verified: $APK"
