# Library-selection spikes (M0, throwaway)

Three measured experiments for the Web v2 engine: text layout, SVG rasterisation, PDF
writing. Code here is throwaway; the numbers below are the deliverable. Nothing outside
`engine/spikes/` is touched.

All commands run from the repo root (`/home/adam/rnote`). Rust runs in Docker through the
engine toolchain image (`rnote-engine-toolchain:local`, Rust 1.95, wasm32 and
aarch64-linux-android targets). This workspace has its own Cargo home
(`engine/spikes/.cargo-home`), target dir (`engine/spikes/target`) and lockfile so it
never touches `engine/.cargo-home` or `engine/target`.

```sh
# Text layout (parley 0.13, cosmic-text 0.19, Pango 1.56 with isolated fontconfig)
engine/spikes/text/run.sh          # builds and runs; writes text/out/results.json + PNGs

# SVG rasterisation (resvg 0.47 + hayro-svg at the pinned rev)
engine/spikes/svg/run.sh --pdf-page out/example.pdf 0 out/example_p0.svg
engine/spikes/svg/run.sh inputs/text_grad_clip.svg out/text_grad_clip
engine/spikes/svg/run.sh inputs/v060_svg1.svg out/v060_svg1
engine/spikes/svg/run.sh inputs/v060_svg2.svg out/v060_svg2
engine/spikes/svg/run.sh out/example_p0.svg out/example_p0

# PDF writing (krilla 0.8; pdf-writer 0.12 + svg2pdf 0.13)
engine/spikes/pdf/run.sh pdf-krilla out/krilla.pdf
engine/spikes/pdf/run.sh pdf-svg2pdf out/svg2pdf.pdf
engine/spikes/pdf/run.sh svg2pdf-standalone ../svg/inputs/text_grad_clip.svg out/svg2pdf_standalone.pdf

# WASM size and target checks
tools/engine/run.sh bash -c 'cd spikes && cargo build --release --target wasm32-unknown-unknown -p wasm-min -p wasm-min-parley -p wasm-min-cosmic -p wasm-min-resvg -p wasm-min-usvg -p wasm-min-krilla -p wasm-min-pdfwriter -p wasm-min-svg2pdf'
tools/engine/run.sh bash -c 'cd spikes && for c in wasm-min-parley wasm-min-cosmic wasm-min-resvg wasm-min-usvg wasm-min-krilla wasm-min-pdfwriter wasm-min-svg2pdf; do for t in wasm32-unknown-unknown aarch64-linux-android; do cargo check --target $t -p $c; done; done'
```

Reference exports (rnote-cli) and images to compare against are in `svg/out/`.
The four fonts are copied to `text/fonts/` from `crates/rnote-engine/data/fonts/`.
