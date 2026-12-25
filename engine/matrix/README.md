# Combinations compared with upstream

Runs about 1,200 scripted cases through our engine and through upstream `rnote-engine`, with the same
pen events and settings, and compares the resulting documents. Then draws all of them on pages with
both renderers and compares the pictures. Covers brushes, shapes, fills, line styles, constraints,
snapping, highlighting, erasing, selecting, text, vertical space and undo.

```sh
tools/engine/run.sh cargo test --manifest-path matrix/Cargo.toml --test engine_matrix -- --nocapture
tools/engine/run.sh cargo test --manifest-path matrix/Cargo.toml --test page_matrix
tools/engine/run.sh cargo test --manifest-path matrix/Cargo.toml --test our_pages
tools/rnote-cli/rnote-cli.sh export doc-pages --on-conflict overwrite -o engine/matrix/output/ref -f png engine/matrix/output/matrix-pages.rnote
node tools/matrix/compare.mjs
```

Results are written to `output/`, which is not committed. The build needs about 11 GB in `target/`.

## Limits

- `output/matrix-pages.rnote` holds our strokes, so the pictures test drawing, not the tools.
- Upstream's modelled brush reads the real clock. Those strokes are compared with a tolerance: same
  start and style, the end within 1 unit, and at most 2 segments more or less. They get up to 5
  attempts, because a busy machine changes upstream's result. `engine/parity`
  compares that builder exactly.
- Random seeds differ and are set to the same value before comparing.
- Intended differences are marked as known in `src/cases.rs`. A known case is not checked further, so
  use the mark only for the smallest possible case.
- Text pictures differ because the two sides use different fonts.
- Dotted lines with a straight cap can not be compared: upstream panics on them.
