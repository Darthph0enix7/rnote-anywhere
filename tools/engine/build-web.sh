#!/usr/bin/env bash
# Build the engine for the browser and write the package to web/src/engine-pkg.
#
# The output is generated and not committed. Run this after changing engine/
# and before building web/.

set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${HERE}/../.." && pwd)"
OUT="${REPO_ROOT}/web/src/engine-pkg"

# SIMD is available since Chrome 91, Firefox 89 and Safari 16.4. It makes image work much faster.
"${HERE}/run.sh" env RUSTFLAGS="-C target-feature=+simd128" cargo build --release -p ink-web -p ink-web-transfer --target wasm32-unknown-unknown
for name in ink_web ink_web_transfer; do
    "${HERE}/run.sh" wasm-bindgen --target web --out-dir target/web-pkg \
        "target/wasm32-unknown-unknown/release/${name}.wasm"
done

mkdir -p "${OUT}"
for name in ink_web ink_web_transfer; do
    for file in "${name}.js" "${name}.d.ts" "${name}_bg.wasm" "${name}_bg.wasm.d.ts"; do
        cp "${REPO_ROOT}/engine/target/web-pkg/${file}" "${OUT}/${file}"
    done
done
printf '*\n' > "${OUT}/.gitignore"

python3 "${HERE}/make-sounds.py" "${REPO_ROOT}/crates/rnote-engine/data/sounds" "${OUT}/sounds"

mkdir -p "${OUT}/fonts"
rm -f -- "${OUT}/fonts/"*.ttf
cp "${REPO_ROOT}/engine/crates/ink-text/fonts/"*.ttf "${OUT}/fonts/"

for name in ink_web ink_web_transfer; do
    echo "${name}: $(wc -c < "${OUT}/${name}_bg.wasm") bytes, $(gzip -9c "${OUT}/${name}_bg.wasm" | wc -c) gzipped"
done
