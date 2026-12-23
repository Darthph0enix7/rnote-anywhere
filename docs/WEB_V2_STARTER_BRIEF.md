# Rnote Web v2 — Starter Brief & Handoff for `enpoi harness`

> **Purpose:** Complete greenfield onboarding brief for building **Rnote Web v2** from scratch.
> **Previous prototype:** Archived intact at git tag **`archive/web-v1`** (`e0be0e45`). The legacy `web/` runtime code has been removed from the working tree so you start with a clean workspace while retaining all specifications, technical docs, test fixtures, and hard-won lessons.

---

## 1. Mission & Non-Negotiable Constraints

Build a **zero-server, pure client-side web application** (and eventual Android WebView / Capacitor target) that views, edits, creates, imports, and saves `.rnote` files with high fidelity to the upstream Rust desktop app (`crates/`).

1. **Zero-server rendering:** Never render strokes, pages, or thumbnails on a backend. Everything (`.rnote` gzip/JSON, camera, pens, shapes, selection, export) runs in the browser.
2. **Exact `.rnote` schema compatibility:** Read `docs/RNOTE_FEATURE_SPEC.md`, `docs/schema-reference.md`, and `docs/file-format.md` before designing data structures. Any `.rnote` file saved by the web app **must** pass `rnote-cli test <file>` (or open cleanly in the Rust desktop app).
3. **Host Environment (`serverlocal`):** Linux Ubuntu 24.04, Node.js `v22.22.3` (`~/.nvm/versions/node/v22.22.3/bin`), Tailscale IP `100.122.163.25`, LAN `192.168.188.95`, hostname `serverlocal`. Bind dev servers to `0.0.0.0` (e.g., port `5173`) and allow Tailscale/LAN hostnames in Vite.
4. **Keep `crates/` untouched:** The Rust workspace is the authoritative upstream reference and provides `rnote-cli` for round-trip `.rnote` verification.

---

## 2. Essential Reading Order (Your Knowledge Base)

Start by reading these files in order — do not guess behavior that is already documented:

| Order | File | Why it matters |
|---|---|---|
| **1** | `docs/RNOTE_FEATURE_SPEC.md` | **Master feature & behavior spec** covering every format, layout, pattern, brush, shape, fill, constraint, snap mode, selection rule, tool, setting, shortcut, audio cue, and import/export pipeline. |
| **2** | `docs/schema-reference.md` | Concrete JSON examples for every `.rnote` serialized type (`rnotefile_wrapper`, `document`, `camera`, `stroke_components`, `chrono_components`). |
| **3** | `docs/file-format.md` & `docs/engine.md` | `.rnote` gzip container, version migration chain (`0.5.0 → 0.14.2`), `f64_dp3` float rounding, snapshots, and `Engine` lifecycle. |
| **4** | `docs/legacy-web/TESTING_PLAN.md` | Adam's 10-phase manual verification plan + 9 cross-feature combination matrices (`C1–C9`) + historical phase sign-offs (`Phases 1–3` passed in v1; `4–10` never reached). |
| **5** | `docs/legacy-web/notes/05-rough-rendering.md` & `08-lessons-learned.md` | Deep rendering pitfalls (rough.js SVG path extraction, optical stroke weight `1.8×`, custom frozen dot fills, alpha accumulation, affine math). |
| **6** | `docs/legacy-web/CAMERA.md` & `CONTEXT.md` | Exact web UX refinements Adam signed off on in v1 (centering rules, `pattern_width` extension, `Heavy Oil Bristles` textured brush). |
| **7** | **Test Fixtures:** | `docs/legacy-web/examples/example.rnote` (1.3 MB real complex file) + `misc/file-tests/*.rnote` (4 legacy migration files: `v0-5-5`, `v0-5-13`, `v0-6-0`, `v0-9-0`). |

> If you ever want to inspect how legacy v1 solved something (e.g. `Heavy Oil Bristles` in `texturedPrototypes.ts`, or `camera.ts` / `transform.ts` / `parse.ts`), run:
> `git show archive/web-v1:web/src/...`

---

## 3. Recommended Architecture for v2 (Fixing v1's Structural Mistakes)

Legacy v1 accumulated serious structural debt because UI, gestures, caches, and geometry lived inside a single `1,437`-line `CanvasStage.svelte` file. Avoid repeating this:

1. **Strict Headless Core vs. Renderer vs. UI Separation:**
   - **`core/` (pure TypeScript, zero DOM/Canvas/framework imports):** ECS `StrokeStore` (`SlotMap`-style IDs, layers, chrono counter, R-tree/spatial grid, 100-entry structural-sharing undo/redo), `Document`/`Camera` math, `PenEvent` state machines (`Brush`, `Shaper`, `Eraser`, `Selector`, `Typewriter`, `Tools`), path builders, `Constraints`/`Snap`, and `.rnote` serializer/migrator. Must be 100% testable under Vitest in milliseconds.
   - **`worker/` (Web Worker):** Offload gzip compress/decompress, JSON parse/stringify, `.rnote` migrations, and large base64 image extraction off the main UI thread. *(v1 crashed tabs on image-heavy files due to 3× synchronous `JSON.parse` memory spikes.)*
   - **`render/` (Canvas2D / OffscreenCanvas):** Static background & committed-stroke tile/layer cache, live preview layer, `roughjs` SVG-path generator (`rc.generator().toPaths()` with LRU cache), custom frozen-grid dots fill, and crisp vector/image rendering.
   - **`ui/` (thin reactive shell):** Toolbars, floating config popovers, color/width pickers, document settings, tab/file bar. Keep pointer/stylus/touch event normalization thin and pass `PenEvent`s directly into `core/`.

2. **Asset & Library Rules:**
   - **Use `roughjs` directly** (never port `roughr` from Rust; `roughr` is itself a Rust port of `rough.js`, so `roughjs` with the same `seed` matches Rust visually).
   - **Do NOT install `konva`** (v1 declared it in `package.json` and never used it).
   - **Verify `.rnote` Save from Milestone 1:** v1's `save.ts` failed to open in the Rust desktop app (`opening file failed` — suspected `pako.gzip` header/footer or wrapper/rounding mismatch). Build automated round-trip tests early (save in TS → decompress & inspect against `EngineSnapshot` schema / `rnote-cli test`).

---

## 4. Hard-Won Invariants & Traps (Do Not Rediscover These!)

Every item below cost hours of debugging in v1. Treat them as mandatory design invariants:

### 4.1 Geometry, Affine & Resize Math (Critical)
- **Affine scaling (`Rectangle`, `Ellipse`, `VectorImage`, `BitmapImage`, `TextStroke`):** Store column-vector 2D affine transforms (`[a0, a1, tx; a3, a4, ty; 0, 0, 1]`). On interactive resize, scale **only** the linear part `[a0*sx, a1*sx, a3*sy, a4*sy]` and translation `pivot + (t - pivot) * s` around the **opposite corner pivot** using **per-frame relative ratios** `targetExtents / currentBoundsExtents` (clamped to min `2 / total_zoom` doc units). **Never** scale local `half_extents`/`radii` directly and **never** use "closest-corner pivot" or mouseup correction passes — they invert and collapse rotated shapes.
- **Rotation composition:** Pre-multiply column-vector matrices (`M_new = R_full * M_old`), never post-multiply. Compute selection AABB by transforming all 4 local corners (`affineRectBounds`), never by scaling old AABB.
- **Hitboxes & bounds:** Shapes/strokes rotated by 30° must use rotation-aware bounds (`affineRectBounds` / per-segment hitboxes) for **both** selection and eraser Trash/Split!

### 4.2 Camera, Layouts & Background Patterns
- **Dots pattern at low zoom:** Draw dots at **fixed `0.75` doc-unit radius** (`DOTS_WIDTH = 1.5` diameter). Never clamp radius with `max(..., 1/zoom)` — zooming out will turn the entire page solid blue.
- **Isometric grid tessellation:** Has **zero horizontal lines** — only vertical lines every `colW / 2` (`colW = spacing * √3`) and two continuous diagonal families at slopes `±1/√3` clipped via viewport-projection bounds.
- **Layout clamping & auto-centering:**
  - `fixed_size` & `continuous_vertical`: auto-center when doc fits viewport (pan disabled); clamp with `OVERSHOOT = 96px` on all 4 sides when overflowing. Never re-center when pages are added/removed!
  - `semi_infinite`: `OVERSHOOT = 96px` on top/left only; hard wall at right/bottom doc bounds.
  - `infinite`: free pan within doc bounds (`OVERSHOOT = 0`), auto-expanding doc bounds in all 4 directions.
- **Zoom-to-cursor formula:** Compute `scale = newZoom / oldZoom`; `offset = offset * scale + cursorScreen * (scale - 1)`. Use **oldZoom** to decide fit vs overflow threshold so zoom doesn't snap pivots mid-wheel.

### 4.3 Canvas2D Rendering & Perf Traps
- **Never assign `canvas.width = w` unconditionally every frame:** In HTML5 Canvas, assigning `.width` or `.height` (even to the exact same value) clears the entire bitmap.
- **Never chain `ctx.ellipse()` without `ctx.moveTo()`:** Consecutive `ellipse()` calls in one path without `moveTo()` draw connecting chords between them and fill a giant lasso blob.
- **No alpha accumulation on `roughjs` fills & dots:** Overlapping `roughjs` hachure/crosshatch lines darken on Canvas2D unless drawn at `alpha = 1.0` onto an opaque scratch surface and blitted once with `globalAlpha` (or custom-drawn with disjoint geometry). For `Dots` fill, use a frozen document-space grid + `hash2d(seed, col, row)` so dots never swim when resizing/panning.
- **`roughjs` optical stroke compensation & closing lines:** Match Rust `roughr` weight using `strokeWidth * 1.8`, `disableMultiStroke: true`, `disableMultiStrokeFill: true`. For closed shapes with open-stroke rendering quirks, fill closed path and stroke open path without trailing `Z`.
- **Smart memory & undo cloning:** Extract large base64 bitmap/SVG blobs into a content-addressed/ref-counted `imageStore` referenced by lightweight stubs, and clone history entries by sharing immutable stroke/image references (`Arc`-style) instead of `structuredClone` over megabytes of base64.

### 4.4 Brush, Textured Brush & Shaper UX Refinements (User Preferences)
- **Line Caps:** Default to **Rounded** for Solid, Marker, and Textured brushes (Adam explicitly confirmed rounded default + requested a **Line Cap (Rounded / Straight)** UI toggle in Brush settings).
- **Modeled Path Builder:** Must snap `alpha = 1.0` on `pointerup` so the stroke end lands cleanly at the cursor without backward snapping/truncation on release.
- **Textured Brush (`Heavy Oil Bristles`):** Rust's dot-scatter algorithm lags catastrophically in Canvas2D and looks noisy. Adam approved diverging to **Heavy Oil Bristles** (`roughbristle` in `archive/web-v1:web/src/renderers/texturedPrototypes.ts`):
  - **Absolute arc-length resampling** (`s = 0, step, 2*step...`) — *mandatory* so historical segments never swim/jitter while drawing.
  - 14 organic vector bristle ribbons in 3 batched `Path2D` gradient tiers (`0.95 / 0.86 / 0.78` alpha) + **Filbert Round Dome** vs **Flat Chisel Straight** end profiles.
- **Multi-phase Shaper builders:** Pointer `pointermove` handlers must **not** early-return on `!isDragging` during multi-phase shapes (`Grid` phases 2–3, `FociEllipse`, `QuadBez`, `CubBez`, `Polyline`, `Polygon`). Support multi-stroke live previews (e.g., `CoordSystem2D/3D` showing all 4/6 lines live before release).
- **User's requested web-only additions worth preserving:**
  - `Background.pattern_width` slider (`0.25×..4.0×`, default `1.0×`) scaling pattern line thickness & dot size without breaking `.rnote` schema compatibility.
  - `Grid` as a fillable single shape (2-phase) or faithful Rust `Line` emission — clarify in spec/UI if kept as a web extension.

---

## 5. Suggested Phased Roadmap for v2

Validate every phase against `docs/legacy-web/TESTING_PLAN.md` (and verify `.rnote` save/load with `rnote-cli test` early):

1. **Phase 0 — Headless Core & `.rnote` Worker Round-Trip:** Schema types, gzip/JSON Worker, all migrations, `f64_dp3` save verified via `rnote-cli test`, `StrokeStore` + `History` + `Camera`/`Document` unit tests.
2. **Phase 1 — Canvas Viewport, Background Patterns & Navigation:** All 4 layouts, 8 formats + custom units, 6 patterns + `pattern_width`, borders, origin indicator, pan/zoom/clamp/centering.
3. **Phase 2 — Read-Only Rendering & Media:** `BrushStroke`, `ShapeStroke` (all 8 shapes, smooth + all 7 rough fills without alpha bugs), `TextStroke` (with bundled fonts & `RangedTextAttribute` spans), `VectorImage` (SVG), `BitmapImage`.
4. **Phase 3 — Brush & Eraser Pens:** `Marker`/`Solid`/`Heavy Oil Bristles`, `Simple`/`Curved`/`Modeled` builders, all 6 pressure curves + stylus pressure, Line Caps, Trash & Split Eraser (rotation-aware).
5. **Phase 4 — Shaper & Typewriter Pens:** All 13 shape builders (including `FociEllipse`, `Polyline`, `Polygon`, `QuadBez`, `CubBez`, `Grid`, CoordSystems), Highlight mode, Constraints, `snap_positions`, and interactive `Typewriter` text editing + width handle.
6. **Phase 5 — Selection, Utility Tools & Clipboard:** All 4 selector styles, Shift multi-select, Translate/Rotate/Resize (affine-only + snap), `Ctrl+D`/Copy/Cut/Paste, `VerticalSpace`, `OffsetCamera`, `Zoom`, `Laser`, and Export (`PDF`/`SVG`/`PNG`/`JPEG`/`XOPP`).
7. **Phase 6 — Stress Testing & Hardening:** Large image-heavy `.rnote` files, multi-tab memory budget, mobile/touch & stylus E2E verification, full `C1–C9` combination matrix pass.
