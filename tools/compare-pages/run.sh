#!/usr/bin/env bash
# Compare pages drawn by the web app with pages exported by upstream rnote-cli.
#
# Usage, from anywhere in the repo:
#   tools/compare-pages/run.sh [file.rnote...]     paths relative to the repo root
#
# Without arguments, all fixtures are compared. Needs an engine package built with
# tools/engine/build-web.sh. Our pages and the references are left in
# engine/target/compare for looking at them.
#
# NO_PATTERN=1 leaves out the background pattern on both sides. Upstream exports place
# pattern lines on whole pixels, which hides differences in the content.

set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "${HERE}/../.." && pwd)"
PORT=8235
OUT="${ROOT}/engine/target/compare"
NODE="$(command -v node || echo "${HOME}/.nvm/versions/node/v22.22.3/bin/node")"

cd "${ROOT}"
if [ "$#" -eq 0 ]; then
    set -- docs/legacy-web/examples/example.rnote misc/file-tests/*.rnote
fi

mkdir -p "${OUT}/reference" "${OUT}/ours"
OPTIONS=()
if [ "${NO_PATTERN:-0}" = 1 ]; then OPTIONS+=(--no-pattern); fi
tools/rnote-cli/rnote-cli.sh export doc-pages --on-conflict overwrite \
    "${OPTIONS[@]}" -o engine/target/compare/reference -f png "$@" > "${OUT}/export.log" 2>&1 \
    || { cat "${OUT}/export.log" >&2; exit 1; }

(cd web && exec "${NODE}" node_modules/vite/bin/vite.js --port "${PORT}" --strictPort) \
    > "${OUT}/server.log" 2>&1 &
SERVER=$!
trap 'kill "${SERVER}" 2>/dev/null || true' EXIT
for _ in $(seq 40); do
    curl -fsS -o /dev/null "http://127.0.0.1:${PORT}/probe.html" 2>/dev/null && break
    sleep 0.25
done

"${NODE}" "${HERE}/compare.mjs" "http://127.0.0.1:${PORT}" "${ROOT}" "${OUT}/reference" "${OUT}/ours" "$@"
