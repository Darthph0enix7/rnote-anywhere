#!/usr/bin/env bash
# Run a command in the engine toolchain image with this spike workspace's own
# Cargo home and target dir. Usage (from repo root): engine/spikes/run.sh cargo fetch
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${HERE}/../.." && pwd)"
IMAGE="${RNOTE_ENGINE_IMAGE:-rnote-engine-toolchain:local}"
mkdir -p "${HERE}/.cargo-home" "${HERE}/target"
exec docker run --rm \
    --user "$(id -u):$(id -g)" \
    -e HOME=/tmp \
    -e CARGO_HOME=/repo/engine/spikes/.cargo-home \
    -e CARGO_TERM_COLOR=never \
    -v "${REPO_ROOT}:/repo:ro" \
    -v "${REPO_ROOT}/engine:/repo/engine" \
    -w /repo/engine/spikes \
    "${IMAGE}" "$@"
