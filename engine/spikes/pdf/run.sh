#!/usr/bin/env bash
# Run a PDF spike binary in the engine image. Usage: engine/spikes/pdf/run.sh <binary-name> <args...>
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${HERE}/../../.." && pwd)"
IMAGE="${RNOTE_ENGINE_IMAGE:-rnote-engine-toolchain:local}"
exec docker run --rm --user "$(id -u):$(id -g)" -e HOME=/tmp \
    -v "${REPO_ROOT}:/repo:ro" -v "${REPO_ROOT}/engine:/repo/engine" \
    -w /repo/engine/spikes/pdf "${IMAGE}" "/repo/engine/spikes/target/release/$1" "${@:2}"
