#!/usr/bin/env bash
# Build and run the text layout spike inside the engine toolchain image, with Pango
# restricted to the four Rnote fonts via fontconfig. Run from repo root:
#   engine/spikes/text/run.sh
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${HERE}/../../.." && pwd)"
IMAGE="${RNOTE_ENGINE_IMAGE:-rnote-engine-toolchain:local}"
mkdir -p "${HERE}/../.cargo-home" "${HERE}/../target" "${HERE}/out"
exec docker run --rm \
    --user "$(id -u):$(id -g)" \
    -e HOME=/tmp \
    -e CARGO_HOME=/repo/engine/spikes/.cargo-home \
    -e CARGO_TERM_COLOR=never \
    -e FONTCONFIG_FILE=/repo/engine/spikes/pango/fonts.conf \
    -v "${REPO_ROOT}:/repo:ro" \
    -v "${REPO_ROOT}/engine:/repo/engine" \
    -w /repo/engine/spikes/text \
    "${IMAGE}" \
    bash -c 'cargo build --release -p spike-text >&2 && /repo/engine/spikes/target/release/text-spike cases.json out/results.json out'
