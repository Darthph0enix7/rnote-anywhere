#!/usr/bin/env bash
# A virtual tablet for tests, in a container because it needs /dev/kvm.
#
#   tools/android/emulator.sh start          boot it and wait until it is ready
#   tools/android/emulator.sh adb <args...>  run adb inside; the repo has the same path as outside
#   tools/android/emulator.sh stop
#
# It has its own adb server, so devices connected to this computer are not touched.

set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${HERE}/../.." && pwd)"
SDK="${ANDROID_HOME:-${HOME}/android-sdk}"
IMAGE="rnote-emulator:local"
NAME="rnote-emulator"
STATE="${REPO_ROOT}/engine/target/emulator"
SYSTEM="system-images/android-31/aosp_atd/x86_64/"

running() { [ "$(docker container inspect -f '{{.State.Running}}' "${NAME}" 2>/dev/null)" = true ]; }
in_container() { docker exec "${NAME}" "${SDK}/platform-tools/adb" "$@"; }

case "${1:-}" in
start)
    if running; then echo "It is already running."; exit 0; fi
    # A stopped one is kept until now for its log
    docker rm "${NAME}" >/dev/null 2>&1 || true
    docker image inspect "${IMAGE}" >/dev/null 2>&1 || docker build -q -t "${IMAGE}" "${HERE}" >&2
    mkdir -p "${STATE}/home" "${STATE}/avd/tablet.avd"
    printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-31\n' "${STATE}/avd/tablet.avd" > "${STATE}/avd/tablet.ini"
    cat > "${STATE}/avd/tablet.avd/config.ini" <<CONFIG
AvdId=tablet
abi.type=x86_64
disk.dataPartition.size=2G
hw.cpu.arch=x86_64
hw.cpu.ncore=4
hw.gpu.enabled=yes
hw.gpu.mode=swiftshader
hw.initialOrientation=landscape
hw.keyboard=yes
hw.lcd.density=320
hw.lcd.height=1600
hw.lcd.width=2560
hw.ramSize=3072
image.sysdir.1=${SYSTEM}
tag.id=aosp_atd
CONFIG
    # The emulator looks up ::1, which only works if there is another IPv6 address as well
    docker network inspect "${NAME}" >/dev/null 2>&1 \
        || docker network create --ipv6 --subnet fd5e:7a0e:1::/64 "${NAME}" >/dev/null
    docker run -d --name "${NAME}" --init \
        --network "${NAME}" \
        --user "$(id -u):$(id -g)" --device /dev/kvm --group-add "$(stat -c %g /dev/kvm)" --shm-size 1g \
        -e HOME="${STATE}/home" -e ANDROID_AVD_HOME="${STATE}/avd" -e ANDROID_SDK_ROOT="${SDK}" -e ANDROID_HOME="${SDK}" \
        -v "${SDK}:${SDK}:ro" -v "${REPO_ROOT}:${REPO_ROOT}:ro" -v "${STATE}:${STATE}" \
        "${IMAGE}" "${SDK}/emulator/emulator" -avd tablet -no-window -no-audio -no-boot-anim -no-snapshot \
        -no-metrics -gpu swiftshader -accel on >/dev/null
    for _ in $(seq 120); do
        running || { echo "The emulator ended. See: docker logs ${NAME}" >&2; exit 1; }
        if [ "$(in_container shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; then
            # Test images do not draw by default
            in_container root >/dev/null; in_container wait-for-device
            in_container shell setprop debug.hwui.drawing_enabled 1
            echo "ready"; exit 0
        fi
        sleep 2
    done
    echo "It did not boot in time. See: docker logs ${NAME}" >&2; exit 1 ;;
adb) shift; in_container "$@" ;;
stop) docker stop "${NAME}" >/dev/null ;;
*) sed -n '2,8p' "$0" >&2; exit 2 ;;
esac
