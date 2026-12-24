#!/usr/bin/env bash
# Build the engine for the browser and write the package to web/src/engine-pkg.
#
# The output is generated and not committed. Run this after changing engine/
# and before building web/.

set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${HERE}/../.." && pwd)"
OUT="${REPO_ROOT}/web/src/engine-pkg"

"${HERE}/run.sh" cargo build --release -p ink-web --target wasm32-unknown-unknown
"${HERE}/run.sh" wasm-bindgen --target web --out-dir target/web-pkg \
    target/wasm32-unknown-unknown/release/ink_web.wasm

mkdir -p "${OUT}"
for file in ink_web.js ink_web.d.ts ink_web_bg.wasm ink_web_bg.wasm.d.ts; do
    cp "${REPO_ROOT}/engine/target/web-pkg/${file}" "${OUT}/${file}"
done
printf '*\n' > "${OUT}/.gitignore"

mkdir -p "${OUT}/fonts"
rm -f -- "${OUT}/fonts/"*.ttf
cp "${REPO_ROOT}/engine/crates/ink-text/fonts/"*.ttf "${OUT}/fonts/"

echo "engine-pkg: $(wc -c < "${OUT}/ink_web_bg.wasm") bytes, $(gzip -9c "${OUT}/ink_web_bg.wasm" | wc -c) gzipped"
