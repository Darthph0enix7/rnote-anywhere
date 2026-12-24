#!/usr/bin/env bash
# Wrapper around the Dockerized upstream `rnote-cli`.
#
# Usage:
#   tools/rnote-cli/rnote-cli.sh [rnote-cli arguments...]
#
# It runs the image with the current directory bind-mounted at /work, so
# relative file paths passed on the command line resolve against the caller's
# directory. The container runs as the calling user's uid/gid, so files it
# creates (exports, created .rnote files) are owned by the caller.
#
# The image is built automatically on first use. The build context is a
# minimal staging directory containing only the Rust workspace (Cargo.toml,
# Cargo.lock, crates/) so the daemon never receives .git, docs or misc.
#
# Override the image name with RNOTE_CLI_IMAGE.

set -euo pipefail

IMAGE="${RNOTE_CLI_IMAGE:-rnote-cli-tooling:local}"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${HERE}/../.." && pwd)"

build_image() {
    local stage
    stage="$(mktemp -d "${TMPDIR:-/tmp}/rnote-cli-context.XXXXXX")"
    trap 'rm -rf "${stage}"' RETURN

    cp "${REPO_ROOT}/Cargo.toml" "${REPO_ROOT}/Cargo.lock" "${stage}/"
    mkdir -p "${stage}/crates"
    cp -r "${REPO_ROOT}/crates/rnote-compose" \
          "${REPO_ROOT}/crates/rnote-engine" \
          "${REPO_ROOT}/crates/rnote-cli" \
          "${REPO_ROOT}/crates/rnote-ui" \
          "${stage}/crates/"
    # Drop per-crate build artifacts if any were ever left in-tree.
    find "${stage}/crates" -type d -name target -prune -exec rm -rf {} +

    echo "Building rnote-cli image '${IMAGE}'..." >&2
    DOCKER_BUILDKIT=0 docker build \
        -f "${HERE}/Dockerfile" \
        -t "${IMAGE}" \
        "${stage}" >&2
}

if ! docker image inspect "${IMAGE}" >/dev/null 2>&1; then
    build_image
fi

# Run as the calling user so output files are owned by them.
uid="$(id -u)"
gid="$(id -g)"

exec docker run --rm \
    --user "${uid}:${gid}" \
    -e HOME=/tmp \
    -v "$(pwd)":/work \
    -w /work \
    "${IMAGE}" "$@"
