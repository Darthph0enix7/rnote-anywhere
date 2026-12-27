#!/usr/bin/env bash
# Build the app and run its tests on the virtual tablet.
#
#   tools/android/test.sh [package or class]     for example: canvas, or ui.window.HeaderTest
#
# In another working copy, set APP_SUFFIX (for example .dialogs), so that the builds do not replace
# each other. Only one run uses the tablet at a time; others wait.
#
# Pictures the tests write to getExternalFilesDir(null) are copied to
# engine/target/check/android-<package> of this working copy.

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
export ANDROID_HOME="${ANDROID_HOME:-${HOME}/android-sdk}"
CODE=com.rnote.android
ID="${CODE}${APP_SUFFIX:-}"
CHECK="${REPO_ROOT}/engine/target/check"
OUT="${CHECK}/android-${1:-all}"
APK="${REPO_ROOT}/android/app/build/outputs/apk"
adb() { "${REPO_ROOT}/tools/android/emulator.sh" adb "$@"; }

mkdir -p "${OUT}"
if ! (cd "${REPO_ROOT}/android" && ./gradlew --console=plain :app:assembleDebug :app:assembleDebugAndroidTest \
    ${APP_SUFFIX:+-PappSuffix="${APP_SUFFIX}"}) > "${CHECK}/gradle.log" 2>&1; then
    grep -E '^(e|w): |What went wrong' -A2 "${CHECK}/gradle.log" | cut -c1-260 | head -60
    exit 1
fi

exec 9> "${HOME}/.cache/rnote-emulator.lock"
flock 9

adb install -r "${APK}/debug/app-debug.apk" | tail -1
adb install -r "${APK}/androidTest/debug/app-debug-androidTest.apk" | tail -1
files="/sdcard/Android/data/${ID}/files"
adb shell "rm -f ${files}/*.png"
adb logcat -c
# Classes start with a capital letter, packages do not
filter=package
case "${1:-}" in *[A-Z]*) filter=class ;; esac
adb shell am instrument -w -e "${filter}" "${CODE}${1:+.$1}" "${ID}.test/androidx.test.runner.AndroidJUnitRunner" > "${OUT}/test.log" 2>&1 || true
grep -vE '^\s+at (org\.junit|java|androidx|android\.|dalvik|com\.android)' "${OUT}/test.log" | cut -c1-400 | head -60
adb logcat -d -s CanvasTest:I EngineTest:I Renderer:E AndroidRuntime:E | cut -c1-200 | tail -20
for name in $(adb shell "ls ${files} 2>/dev/null" | tr -d '\r' | grep '\.png$' || true); do
    adb exec-out cat "${files}/${name}" > "${OUT}/${name}"
done
grep -qE '^OK \(' "${OUT}/test.log"
