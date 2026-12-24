# Web v2: architecture and plan (proposal)

Status: reviewed and revised, awaiting Adam's approval. No application code exists yet.
Evidence for format and behaviour claims: [VERIFIED_FINDINGS.md](VERIFIED_FINDINGS.md).

## 1. Recommendation

| Part | Choice |
|---|---|
| Engine | New Rust library, compiled to WASM for the web and to a native library for Android |
| Web app | TypeScript and Vite. Svelte 5 for panels and menus only; no drawing or document logic in components |
| Drawing | Canvas2D behind a replaceable renderer interface |
| Threads | Main thread: the one authoritative document, all tools, live ink. Workers: tile drawing, loading, saving, import, export |
| Storage | Origin private file system for autosave and recovery; file pickers where available, otherwise upload and download |
| Android | Same Rust engine, with either a WebView or a Kotlin app around it (decided after M3) |

`crates/` stays untouched. The engine gets its own Cargo workspace in `engine/`; the web app goes in `web/`. Rust builds run in Docker, as `rnote-cli` already does, so nothing is installed on the host.

## 2. Why a Rust engine

1. **Closer match to desktop.** `roughjs` gives different output from the `roughr` crate Rnote uses, even with equal seeds. A Rust engine can use `roughr` itself, plus the same pen modeler, slot map and PDF importer.
2. **Safe files.** Seeds are 64-bit integers that `JSON.parse` corrupts. Rust reads them natively.
3. **Android reuse.** Document, tools, geometry and file code carry over.
4. **Direct testing.** Native tests can run our code and upstream `rnote-compose` on the same input.

`cargo check` with Rust 1.95 and Rnote's lockfile passes for both `wasm32-unknown-unknown` and `aarch64-linux-android` on every group tested: geometry, `roughr`, the pen modeler, storage and format, `usvg`, `hayro` and `image`. This is a type check only. It says nothing about speed, download size or run-time behaviour. Upstream `rnote-compose` itself does not compile for the browser unmodified and depends on Cairo, so we reuse its dependencies, not the crate.

**Cost:** a slower build, a second language, and a JavaScript-to-WASM boundary. Pointer samples cross it as one typed array per event.

**Alternative:** a pure TypeScript engine. It is simpler to build, but needs hand ports of `roughr`, the modeler and PDF import, and a second rewrite for native Android.

## 3. Ownership and drawing

**One document, one owner.** The main-thread engine owns strokes, selection, history, ordering, camera and document settings. Every tool therefore has the data it needs in the same frame. An earlier draft put the document in a worker; review showed that the eraser, selector, snapping and highlighter would all have needed a round trip.

**Workers hold copies for drawing.** Finished strokes are immutable and carry an ID and a revision. Workers receive changed strokes, draw tiles and return bitmaps. They never change the document.

**Live stroke.** Coalesced samples feed the pen builder. The result is drawn on a canvas that requests `desynchronized` mode. Predicted points are drawn but never stored.

**Hand-off.**

1. On pen-up the engine commits the stroke as one path and assigns its key, order, layer and seed.
2. The stroke stays on the live canvas while workers redraw the affected tiles.
3. When every visible affected tile has reached that revision, tiles are swapped and the live copy is removed in the same frame. Translucent strokes are never drawn twice.
4. New strokes can start at once. Several finished strokes may be waiting; each is removed on its own.
5. Undo removes a waiting stroke from the live canvas immediately. Tiles with an outdated revision are discarded.
6. Saving uses a separate worker, so it cannot delay tiles.

**Highlighter.** Highlighter strokes sit below ink. While the marker is active, tiles are drawn in two groups, below and above it, with the live canvas in between. M0 must check whether this loses the low-latency path.

**Eraser and selection.** Small changed areas are redrawn on the main thread in the same frame; larger ones go to workers first in the queue. Selected strokes are lifted to an overlay while they move.

**Why Canvas2D.** Good antialiasing, no download cost, and simple to operate. The research report's "41x faster GPU" figure compared Skia's own modes, not Chrome's Canvas2D. The renderer decision is made at the end of M0, before tiles are built: if Canvas2D misses the targets, WebGL2 draws the tiles to the screen instead. Lost canvases are redrawn from the document.

## 4. Memory

`example.rnote` is 1.3 MB on disk and 95 MB of JSON. Three 2021x2859 images account for 92 MB; 564 brush strokes take 2.3 MB.

**Tiles** are 512x512 device pixels, so 1 MiB each at any zoom. A 2560x1600 screen needs at most 30 tiles per group, about 30 MiB.

| Budget (starting values, tuned in M0) | Limit |
|---|---|
| Tiles | 128 MiB |
| Decoded images | 96 MiB. One full-page image from the example is 22 MiB |

Least recently used items are dropped first. Zooming shows scaled old tiles until sharp ones are ready.

**Loading.** A worker reads the file as a stream and handles one image at a time. It passes strokes to the engine in compact binary form, then ends, because WASM memory does not shrink. Files older than 0.13 are migrated through a generic tree and use more memory.

**Saving.** Image pixels are kept as the original bytes, compressed without loss, and never read back from a canvas. Saving streams them through base64 and gzip in chunks. It works from a consistent snapshot, so drawing can continue.

## 5. Input

| Need | Approach | Known limit |
|---|---|---|
| Pressure, tilt, coalesced and predicted points | Pointer Events | Tilt is our extension; desktop Rnote never reads it |
| Pen versus touch | Pen draws; touch pans and zooms unless touch drawing is on | Ignoring touch during and just after pen contact is our addition |
| Hover | `pointermove` with `buttons: 0` | Reported working; confirm on the tablet |
| Barrel button | Press while hovering to switch tool | Bug reports say Chrome on Android reports it as the left button and drops it on contact |
| Ink API | Not used | Reports conflict on whether it works on Android |

**HTTPS is needed** for `pointerrawupdate` (Chrome 142 and later), private storage, file pickers and the clipboard API. M0 adds a Tailscale HTTPS address on a free port, as this host already does for other apps. Plain LAN access will work, but without autosave and crash recovery.

## 6. Compatibility decisions

| Topic | Decision |
|---|---|
| Brush caps | Drawn rounded, as desktop does. The stored `line_cap` must not change this, because desktop files say `straight` for strokes drawn rounded. The flat cap uses a separate extra field |
| Extra fields (flat cap, `pattern_width`) | Desktop loads them but drops them when it saves |
| Heavy Oil Bristles | Saved as Rnote's `textured` style. Desktop opens it but draws its own dot texture |
| Rough shapes | Use `roughr`, replacing v1's 1.8x width and single-stroke tuning. **Needs Adam's decision** |
| Eraser on text and images | Ignored, as on desktop. The v1 test plan expected deletion. **Needs Adam's decision** |
| Curved brush | Keep the final point, which desktop drops |
| Constraint ties | Fixed order; desktop's order is unpredictable |
| Removing a page | Desktop can undo the deleted strokes but not the page height. We undo both together |

## 7. Text

Desktop uses Pango, which is not available in the browser. Files store the text, font name and width, not the line breaks, so each program computes its own.

Every text stroke in the fixtures uses the generic name `serif`. Its look already depends on the fonts installed on each machine, including inside our `rnote-cli` image. Exact parity is therefore only testable when both sides use the same font file.

Plan: lay out text in the Rust engine with fonts we ship: Rnote's four plus a serif, a sans and a monospace. An unavailable font keeps its name in the file and is shown with a fallback. M0 compares Rust text libraries with `rnote-cli` using identical fonts, because M2 already has to draw text.

## 8. Milestones

Each milestone ends with automated checks and something to try on the tablet. The next one does not start until the gate passes.

| # | Delivers | Gate |
|---|---|---|
| M0 | Build setup, HTTPS address, tablet test page, spikes for text, SVG and PDF writing | Measured on the tablet: ink latency, hover, barrel button, tile drawing time, download size. Renderer, text library and PDF writer chosen |
| M1 | Load, migrate and save `.rnote`, for every stroke type and style | All 5 fixtures: strokes, seeds and settings match after a round trip, apart from Rnote's own rounding and migration; image bytes are identical; `rnote-cli` opens and exports the results |
| M2 | Viewer: formats, layouts, backgrounds, borders, camera, all stroke types | Page images match `rnote-cli` within a set tolerance, with text checked separately; memory stays within budget on `example.rnote` |
| M3 | All brushes, line styles, bristles, both eraser modes, colours, undo, touch gestures, autosave | Adam judges the writing feel on the tablet; no lost work after a forced reload over HTTPS |
| | **Android check** | A small test app runs the engine on the tablet. WebView or native is decided from measurements |
| M4 | 13 shape tools, 7 fills, highlight mode, 5 constraint ratios, snapping, vertical space | Geometry matches upstream in native tests; approved differences listed |
| M5 | 4 selection modes, move, rotate, resize, colour inversion, clipboard in all three desktop formats | Rotated shapes survive repeated resizing and a round trip through `rnote-cli` |
| M6 | Text tool: editing, on-screen keyboard and IME, 7 text attributes | Attribute ranges survive a round trip, including emoji and non-Latin text |
| M7 | Import: PDF (vector and bitmap), Xournal++, SVG, images, text. Export: PDF, Xournal++, SVG, PNG, JPEG | Sample files per format, including an encrypted and a large PDF |
| M8 | Remaining tools, tabs, file browser, settings, shortcuts, sounds, offline install | v1 test plan and matrices C1 to C9, updated for the decisions above |
| M9 | Android app | Planned separately after the Android check |

Targets, confirmed in M0: pan, zoom and live ink keep up with the tablet's refresh rate, and no main-thread task exceeds 50 ms while writing.

## 9. Verification

- **Real loader:** every saved file goes through `rnote-cli test` and then `rnote-cli export`. `test` alone only checks that a file deserializes.
- **Reference images:** our page exports are compared with `rnote-cli` PNGs. Approved differences are listed and masked.
- **Upstream comparison:** native tests feed the same input to our engine and to `rnote-compose`.
- **WASM against native:** the same seeds must give the same rough shapes in both builds. This is not guaranteed, since WASM is 32-bit.
- **New fixtures:** a rotated affine, every stroke type in one file, all rough fills, translucent images, large seeds.
- **Input replay:** pen traces recorded on the tablet are replayed in Playwright. Headless Chromium checks correctness, not latency.
- **Tablet:** Adam checks latency, palm rejection and feel on real hardware.

## 10. Main risks

| Risk | Response |
|---|---|
| Chrome on Android cannot reach good pen latency | Measured in M0, before anything depends on it. It would strengthen the case for a native app, and the engine carries over |
| Canvas2D in workers is slow on the tablet | WebGL2 decision at the end of M0 |
| `usvg` parses SVG but does not draw it, and imported PDF pages are stored as SVG | M0 spike with `resvg`; the browser's own image decoder is the fallback |
| Large selections or undo steps block the main thread | Measured on `example.rnote` and a larger synthetic file; long work is split across frames |
| Download size | PDF import and the 21 MB of sounds load only when used; sounds are compressed |

## 11. Who does what

The lead owns the engine interfaces, file format, input path, hand-off and final review. Subagents get bounded modules with tests written first: single shape tools, background patterns, dialogs, importers. Their work is merged only after the lead has read the diff and run the checks. Worker reports in this phase contained several wrong claims, so reports alone are not accepted as evidence.

## Appendix: feature spec coverage

| Spec section | Milestone |
|---|---|
| 1 Formats and layouts, 2 Backgrounds, 3 Camera | M2; touch gestures M3; page add and remove M3 |
| 4 Colours and palettes | M3; inversion of selections M5 |
| 5 Brushes, builders, pressure, line styles | M3 |
| 6 Shapes, constraints, snapping | M4 |
| 7 Eraser | M3 |
| 8 Selection and transforms | M5 |
| 9.1 Text | Display M2, editing M6 |
| 9.2 Utility tools | Vertical space M4, the rest M8 |
| 9.3 Images and SVG | Display M2, import M7 |
| 10.1 Settings, tabs, file browser; 10.2 Shortcuts; 10.3 Sounds | M8; autosave M3 |
| 10.4 Files, import, export | `.rnote` M1, everything else M7 |
