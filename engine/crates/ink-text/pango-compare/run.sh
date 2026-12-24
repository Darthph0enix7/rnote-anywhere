#!/usr/bin/env bash
# Build and run the Pango reference for ink-text inside the engine toolchain image, with
# fontconfig restricted to engine/crates/ink-text/fonts. Run from the repo root:
#   engine/crates/ink-text/pango-compare/run.sh <cases.json> <out.json>
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CRATE="$(cd "${HERE}/.." && pwd)"
IMAGE="${RNOTE_ENGINE_IMAGE:-rnote-engine-toolchain:local}"
CASES_IN="${1:?cases.json}"
OUT="${2:?out.json}"
# Paths inside the container: /work/crate is the crate, /work/cases and /work/out are the files.
CASES_IN_ABS="$(cd "$(dirname "${CASES_IN}")" && pwd)/$(basename "${CASES_IN}")"
OUT_DIR="$(cd "$(dirname "${OUT}")" && pwd)"
OUT_NAME="$(basename "${OUT}")"
mkdir -p "${CRATE}/.cargo-home" "${HERE}/target"
exec docker run --rm \
    --user "$(id -u):$(id -g)" \
    -e HOME=/tmp \
    -e CARGO_HOME=/work/crate/.cargo-home \
    -e CARGO_TERM_COLOR=never \
    -e FONTCONFIG_FILE=/work/crate/pango-compare/fonts.conf \
    -v "${CRATE}:/work/crate" \
    -v "${CASES_IN_ABS}:/work/cases.json:ro" \
    -v "${OUT_DIR}:/work/out" \
    -w /work/crate/pango-compare \
    "${IMAGE}" \
    bash -c 'cargo build --release >&2 && /work/crate/pango-compare/target/release/ink-text-pango-compare /work/cases.json "/work/out/'"${OUT_NAME}"'"'
