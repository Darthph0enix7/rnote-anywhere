#!/usr/bin/env bash
# Build the engine for Android and copy the libraries to android/app/src/main/jniLibs.
#
# Usage: tools/engine/build-android.sh [arm64-v8a] [x86_64]   (default: both)
#
# arm64-v8a is for real devices, x86_64 for the emulator. The output is generated and not committed.

set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${HERE}/../.." && pwd)"
ENGINE="${REPO_ROOT}/engine"
NDK="${ANDROID_NDK:-${HOME}/android-sdk/ndk/28.2.13676358}"
IMAGE="rnote-engine-android:local"
# The minSdk of the app
API=29
OUT="${REPO_ROOT}/android/app/src/main/jniLibs"

[ -d "${NDK}/toolchains/llvm" ] || { echo "There is no NDK at ${NDK}. Set ANDROID_NDK." >&2; exit 1; }
if ! docker image inspect "${IMAGE}" >/dev/null 2>&1; then
    "${HERE}/run.sh" true
    docker build -t "${IMAGE}" -f "${HERE}/Dockerfile.android" "${HERE}" >&2
fi

[ "$#" -gt 0 ] || set -- arm64-v8a x86_64
for abi in "$@"; do
    case "${abi}" in
        arm64-v8a) target=aarch64-linux-android ;;
        x86_64) target=x86_64-linux-android ;;
        *) echo "unknown ABI: ${abi}" >&2; exit 2 ;;
    esac
    bin=/ndk/toolchains/llvm/prebuilt/linux-x86_64/bin
    upper="$(echo "${target}" | tr 'a-z-' 'A-Z_')"
    lower="${target//-/_}"
    docker run --rm \
        --user "$(id -u):$(id -g)" \
        -e HOME=/tmp \
        -e CARGO_HOME=/repo/engine/.cargo-home \
        -e CARGO_TERM_COLOR=never \
        -e "CARGO_TARGET_${upper}_LINKER=${bin}/${target}${API}-clang" \
        -e "CC_${lower}=${bin}/${target}${API}-clang" \
        -e "AR_${lower}=${bin}/llvm-ar" \
        -v "${REPO_ROOT}:/repo:ro" \
        -v "${ENGINE}:/repo/engine" \
        -v "${NDK}:/ndk:ro" \
        -w /repo/engine \
        "${IMAGE}" cargo build --profile android -p ink-android --target "${target}"
    mkdir -p "${OUT}/${abi}"
    cp "${ENGINE}/target/${target}/android/libink_android.so" "${OUT}/${abi}/libink_android.so"
    echo "${abi}: $(wc -c < "${OUT}/${abi}/libink_android.so") bytes"
done
