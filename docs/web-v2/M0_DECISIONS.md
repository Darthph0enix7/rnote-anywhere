# M0: decisions and what they rest on

The library measurements come from the experiments in `engine/spikes/` (see its README). They were made by a subagent on this server and not repeated by the lead. Nothing here was measured on a tablet yet.

| Topic | Decision | Reason | Main risk |
|---|---|---|---|
| Drawing | Canvas2D for now | Works for all fixtures; no tablet numbers yet | Speed on the tablet. The renderer has a small interface, so it can be replaced |
| Tiles | Drawn on the main thread in slices of about 8 ms, not in workers as proposed | Simpler, and no copies of strokes to keep in sync | Long tiles can still delay input. Workers are the next step if the tablet shows it |
| Text layout | `parley` 0.13.0 with `parlance` pinned to 0.1.1, for M6 | Fonts from memory, byte ranges, complete hit testing | Broke lines like Pango in 11 of 16 cases; over-long words and trailing spaces need settings. 0.14 needs Rust 1.96 |
| Text fonts | Bundled files, passed to the engine at start | The same layout on every device. Fonts named in a document but not bundled are replaced |  |
| SVG on the web | The browser's own image decoder | No download cost | Differs slightly between browsers |
| SVG elsewhere | `resvg` 0.47, for export and Android | Same parser version as upstream; can draw a part of an image | About 900 kB compressed; 386 MB peak for a large page at 4x |
| PDF writing | `krilla` 0.8.2, for M7 | Output passed an independent reader without errors | No SVG import, so we have to convert SVGs to paths ourselves |

`cosmic-text` was smaller and matched Pango in 13 of 16 cases, but its cursor mapping was incomplete in the experiment and line heights must be supplied by us. It remains the alternative.

## Checked by the lead

- Our geometry and builders give the same results as upstream: `tools/engine/run.sh cargo test --manifest-path parity/Cargo.toml`.
- All fixtures, resaved by our engine, open in upstream's loader. Differences in exported pages of the two oldest files come only from Rnote's own rounding to three decimals.
- Drawn pages against upstream exports: `tools/compare-pages/run.sh`. Without background patterns, the remaining differences are antialiasing, fonts, and bristle strokes, which upstream draws as dots.

## Still to be measured on the tablet

Pen latency, hover, side button, palm rejection, tile drawing time, and memory with large documents. The test page is `/probe.html`.

## To settle before the public release

- Font Virgil: its project states the OFL, but the font file says "Freeware for personal use". Adam keeps it for now and will probably replace it. Facts are in `engine/crates/ink-text/fonts/LICENSES.md`.
- Pen sound "Pencil, Writing, Close, A" by InspectorJ (CC BY 3.0) needs credit in the About dialog.
