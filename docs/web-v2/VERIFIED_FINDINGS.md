# Web v2: verified findings

Corrections to the existing docs, checked by the lead in the Rust source (0.14.2), the pinned crate sources, or the fixtures. Where this file and another doc disagree, this file wins. Where this file and `crates/` disagree, `crates/` wins.

Paths are relative to `crates/` unless noted.

## File format

| Topic | Correct behaviour | Evidence |
|---|---|---|
| Wrapper | Top level is `{"version": "0.14.2", "data": {"engine_snapshot": ...}}`. There is no `rnotefile_wrapper` key. | All 5 fixtures |
| Slot arrays | `stroke_components` and `chrono_components` are arrays of `{value, version}`. Array index is the key index. Slot 0 is `{value: null, version: 0}`. | All 5 fixtures |
| Slot parity | Occupied slots have an odd `version`, empty slots an even one. | 0 violations in all fixtures |
| Orphan chrono | Saving removes trashed strokes but keeps their chrono entries. A loader must accept this. | `rnote-engine/src/engine/mod.rs:319-340`; `example.rnote` has 572 strokes and 608 chrono entries |
| Affine | Column-major `[m00, m10, 0, m01, m11, 0, tx, ty, 1]`. Canvas `(a,b,c,d,e,f)` is indices `0,1,3,4,6,7`. | `rnote-compose/src/transform/mod.rs`; 24 fixture affines |
| Scaling an affine about the origin | `a0*sx, a1*sy, a3*sx, a4*sy, tx*sx, ty*sy`. The starter brief 4.1 has indices 1 and 3 swapped. | Derived from `append_scale_mut` |
| Seeds | `seed` is a u64. `JSON.parse` corrupts values above 2^53. | The one seed in each of the 0.5.13, 0.6.0 and 0.9.0 fixtures is unsafe in JS |

### Why v1 saves did not open

Two independent faults in `archive/web-v1`, neither related to gzip:

1. `web/src/formats/rnote/save.ts` nests everything under `rnotefile_wrapper`, so the required top-level `version` and `data` are missing.
2. `web/src/store/documentStore.ts:499-500` gives new occupied slots `version: 0`. Occupied slots must be odd.

v1 validated its output with its own tolerant parser, which hid both.

Reproduced on 2026-12-24 with the real loader (`tools/rnote-cli/rnote-cli.sh test`), using variants of `example.rnote` rewritten from JavaScript:

| Variant | Result |
|---|---|
| Control: parsed and re-serialized in JS, otherwise unchanged | Loads |
| Extra `rnotefile_wrapper` layer only | Fails: ``missing field `version` `` |
| One occupied stroke slot with `version: 0` | Fails: `inconsistent occupation in Slot` |
| One occupied chrono slot with `version: 0` | Fails: `inconsistent occupation in Slot` |
| Extra `background.pattern_width` field | Loads |

These variants imitate v1's faults; no file saved by v1 itself was available to test. `rnote-cli test` only checks that a file deserializes. It does not load it into the engine or render it, so passing is necessary but not sufficient.

## Drawing

- **Brush caps:** freehand strokes always get rounded Bezier caps. `line_cap` is ignored for them. A flat brush cap is our extension (`rnote-compose/src/style/smooth/mod.rs:401-492`).
- **Cap field trap:** all 564 brush strokes in `example.rnote` store `line_cap: "straight"`, and older files omit the field, which defaults to straight. Desktop still draws them rounded. Honouring the field for brush strokes would change how existing notes look.
- **One fill per stroke:** a smooth pen path is a single filled path, so a translucent stroke does not darken where it crosses itself.
- **Curved builder:** drops the final Up point and emits a zero-length first segment (`builders/penpathcurvedbuilder.rs`).
- **Modeled builder:** the pinned `ink-stroke-modeler-rs` 0.1.0 is plain Rust source. Rnote overrides five parameters of `ModelerParams::suggested()`. Input that is too far apart restarts the modeler and clears its buffer.
- **Grid:** emits `cols + rows + 2*cols*rows` separate lines.
- **Constraints:** ties are resolved in `HashSet` order, so Rust is not deterministic. We need a fixed order.
- **Textured:** treats every segment as a straight line, ignoring Bezier control points.

### Rough shapes: rough.js does not match Rust

The brief says `roughjs` with the same seed matches Rust. The sources say otherwise:

| | `roughr` 0.12.0 (Rust) | `roughjs` 4.6.6 |
|---|---|---|
| Random generator | `StdRng::seed_from_u64` | `Math.imul(48271, seed)` |
| Default bowing | 2 | 1 |
| Dots fill | Uses the seeded generator | Uses `Math.random()` |

Equal seeds therefore give different jitter. Rust also keeps multi-stroke on and applies no 1.8x width factor; v1 turned multi-stroke off and added 1.8x by eye.

## Tools and input

- **Eraser:** erases continuously, on every Down event and on Up. It records one history entry on Up (`pens/eraser.rs:61-135`). Text and images are ignored.
- **Shift+click** in the selector only adds strokes; it never removes them.
- **Resize:** pivot is the opposite corner, scale is relative to the current bounds, minimum extent is `2 / total_zoom`. Ctrl locks the aspect ratio, and locking disables snapping (`pens/selector/penevents.rs:285-396`).
- **Typewriter:** Ctrl+BackSpace and Ctrl+Delete remove a word. The width handle changes both the pen config and the stroke's `max_width`.
- **Stylus:** a barrel-button press triggers its shortcut but does not itself put the pen down. Contact is read from the primary button state (`rnote-ui/src/canvas/input.rs:47-92`).
- **Touch:** all touch input is rejected for drawing unless touch drawing is on.
- **History** covers strokes, trash and ordering only. Page size and layout are not undoable, and undo clears the selection.

## Import and export

- **Xournal++ export:** brush strokes become pen strokes. Shapes, text, SVGs and bitmaps all become PNG images (`strokes/stroke.rs:456-715`).
- **Page file names:** the desktop app writes `{stem} - Page 01`; the CLI writes `{stem} - page {n}`.

## Rejected worker claims

Recorded so they are not reintroduced: the eraser only acting on pen-up; the text width handle not changing the stroke; Ctrl word deletion missing; a gap in camera edge nudging; `roughr` output being identical to `roughjs`; private file storage needing Chrome Android 159 and being absent from Safari.

## Still open

- No fixture contains a rotated affine, a rough shape with a known reference image, or a Rust-made file with every stroke type.
- Chrome for Android, from a research worker and not tested on a device: `desynchronized` is accepted from version 75, but the real latency gain is undocumented. `pointerrawupdate` needs HTTPS from version 142; coalesced and predicted events do not. Pen hover works. Bug reports say the barrel button is reported as the left button while hovering and dropped on contact. Reports conflict on whether the Ink API works.
