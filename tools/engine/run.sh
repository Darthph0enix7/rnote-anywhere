#!/usr/bin/env bash
# Run a command inside the engine toolchain container (Rust, WASM, Android target).
#
# Usage, from anywhere in the repo:
#   tools/engine/run.sh cargo test
#   tools/engine/run.sh cargo check --target wasm32-unknown-unknown
#
# The command runs in engine/. The rest of the repo is mounted read-only, so a
# build can read crates/ and the fixtures but can never modify them. Downloads
# are cached in engine/.cargo-home and build output goes to engine/target.
#
# Override the image name with RNOTE_ENGINE_IMAGE.

set -euo pipefail

IMAGE="${RNOTE_ENGINE_IMAGE:-rnote-engine-toolchain:local}"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${HERE}/../.." && pwd)"
ENGINE="${REPO_ROOT}/engine"

if [ "$#" -eq 0 ]; then
    echo "usage: $0 <command> [arguments...]" >&2
    exit 2
fi

if ! docker image inspect "${IMAGE}" >/dev/null 2>&1; then
    echo "Building toolchain image '${IMAGE}'..." >&2
    docker build -t "${IMAGE}" "${HERE}" >&2
fi

mkdir -p "${ENGINE}/.cargo-home" "${ENGINE}/target"

exec docker run --rm \
    --user "$(id -u):$(id -g)" \
    -e HOME=/tmp \
    -e CARGO_HOME=/repo/engine/.cargo-home \
    -e CARGO_TERM_COLOR=never \
    -v "${REPO_ROOT}:/repo:ro" \
    -v "${ENGINE}:/repo/engine" \
    -w /repo/engine \
    "${IMAGE}" "$@"
