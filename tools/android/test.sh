#!/usr/bin/env bash
# Build the app and run its tests on the virtual tablet.
#
#   tools/android/test.sh [package]     for example: canvas
#
# Screenshots the tests make are copied to engine/target/check/android-<package>.

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
export ANDROID_HOME="${ANDROID_HOME:-${HOME}/android-sdk}"
APP=com.rnote.android
CHECK="${REPO_ROOT}/engine/target/check"
OUT="${CHECK}/android-${1:-all}"
APK="${REPO_ROOT}/android/app/build/outputs/apk"
adb() { "${REPO_ROOT}/tools/android/emulator.sh" adb "$@"; }

mkdir -p "${OUT}"
if ! (cd "${REPO_ROOT}/android" && ./gradlew --console=plain :app:assembleDebug :app:assembleDebugAndroidTest) > "${CHECK}/gradle.log" 2>&1; then
    grep -E '^(e|w): |What went wrong' -A2 "${CHECK}/gradle.log" | cut -c1-260 | head -60
    exit 1
fi
adb install -r "${APK}/debug/app-debug.apk" | tail -1
adb install -r "${APK}/androidTest/debug/app-debug-androidTest.apk" | tail -1
adb logcat -c
adb shell am instrument -w -e package "${APP}${1:+.$1}" "${APP}.test/androidx.test.runner.AndroidJUnitRunner" > "${OUT}/test.log" 2>&1 || true
grep -vE '^\s+at (org\.junit|java|androidx|android\.|dalvik|com\.android)' "${OUT}/test.log" | cut -c1-400 | head -60
adb logcat -d -s CanvasTest:I EngineTest:I Renderer:E AndroidRuntime:E | cut -c1-200 | tail -20
files="/sdcard/Android/data/${APP}/files"
for name in $(adb shell "ls ${files} 2>/dev/null" | tr -d '\r' | grep '\.png$'); do
    adb exec-out cat "${files}/${name}" > "${OUT}/${name}"
done
grep -qE '^OK \(' "${OUT}/test.log"
