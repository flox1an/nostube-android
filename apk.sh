#!/bin/sh
# Builds the NosTube Android APK.
#
# Debug build (for USB testing via `adb install`):
#   ./apk.sh 0.1.0
#   -> dist/nostube-debug.apk
#
# Release build (signed for Zapstore):
#   KEYSTORE_PASSWORD=… ./apk.sh 0.1.0 /path/to/nostube-release.jks
#   (optional: KEY_ALIAS=nostube KEY_PASSWORD=…)
#   -> dist/nostube.apk
set -eu
cd "$(dirname "$0")"

name=${1:?version name, e.g. 0.1.0}
keystore=${2:-${KEYSTORE_FILE:-}}
code=$(git rev-list --count HEAD)
mkdir -p dist

if [ -z "${ANDROID_HOME:-}" ] && [ -d "$HOME/Library/Android/sdk" ]; then
  export ANDROID_HOME="$HOME/Library/Android/sdk"
fi

./gradlew :app:testDebugUnitTest -q

if [ -n "$keystore" ]; then
  case "$keystore" in
    /*) keystore_abs="$keystore" ;;
    *)  keystore_abs="$(pwd)/$keystore" ;;
  esac
  export KEYSTORE_FILE="$keystore_abs"
  ./gradlew :app:assembleRelease -PversionName="$name" -PversionCode="$code"
  cp app/build/outputs/apk/release/app-release.apk dist/nostube.apk
  echo "Built signed release APK: dist/nostube.apk (v$name, code $code)"
else
  ./gradlew :app:assembleDebug -PversionName="$name" -PversionCode="$code"
  cp app/build/outputs/apk/debug/app-debug.apk dist/nostube-debug.apk
  echo "Built debug APK: dist/nostube-debug.apk (v$name, code $code)"
fi
