# Manual Testing Plan v2 — Rnote Web Client

**Purpose:** Verify the ENTIRE app — every feature, and crucially, every COMBINATION of
features where instabilities hide (selection on imported images, textured brushes,
rotated content, etc.). Adam tests each item personally and reports how it feels.

> **Status log (updated as we go):**
> - **2026-08-14 — Phase 1 round 1:** doc/canvas basics verified (layouts, rows/cols,
>   formats, DPI, colors, borders, camera). Two bugs found & fixed (commit `cb8883b7`):
>   1. *Dots pattern merged into a solid fill when zoomed out* — the dot radius grew
>      with `1/zoom` compensation; now fixed 0.75 doc-units (Rust parity), never merges.
>   2. *Isometric grid was completely broken* — rewritten to the exact Rust tessellation
>      (verticals every colW/2 + two ±1/√3 diagonal families, no horizontals).
>   New feature added: **Pattern Width** slider (right panel) — scales pattern line
>   thickness / dot size (1.0× = original look; web-only extension, absent from Rust
>   files → 1.0×).
> - **2026-08-16 — Phase 2 done ✅ (Adam sign-off).** Opening files (picker + URL),
>   legacy/current formats, corrupt-file error banner, metadata restore, text, bitmap
>   and vector images all display correctly with correct size/placement. NOT tested
>   here (belongs to later phases): selection/manipulation of images (Phase 6 + C1/C2
>   combos), eraser on images (Phase 4/C3). Deferred future todo: large/heavy
>   image-heavy files — stress/limit testing + streaming for very large files once
>   everything is stable (tracked as RWP-10.1 stress + RWP-11.2 streaming).
> - **2026-08-16 — Phase 3 round 1 (Brush):** Adam tested and reported. Fixes (commit `f6e9a52c`, Oracle SHIP IT ×2):
>   1. *Textured brush performance tanked* (lag on fast drawing + dead panning) — dots were
>      drawn with 7 canvas ops each; now batched into one path + one fill (Rust parity).
>      Re-verify drawing fast at density 5–10 + panning.
>   2. *Line cap setting was missing from the UI* — added (⚙ popover, Rounded/Straight).
>      Defaults are ROUNDED for marker + solid (plan text previously said marker=straight —
>      corrected). Marker pressure curve correctly locked to Constant (was inverted: solid
>      only had Constant).
>   3. *Simple vs Modeled felt identical + preview == committed* — the modeled builder's
>      prediction was dead code. Now: speed-adaptive smoothing (Modeled clearly different
>      from Simple), and the modeled PREVIEW shows a predicted tail that disappears on
>      release (that's Rust's behavior — intended). Simple/Curved preview == commit is
>      also intended (no prediction in Rust either).
>   ⚠️ Pressure sensitivity still needs a stylus test (user's tablet is unavailable —
>      deferred, not broken).
> - **2026-08-16 — Phase 3 round 2 (Textured brush REDO):** the batched-ellipse fix was
>   broken (Canvas2D chained subpaths → lasso-like filled region + worse perf). Complete
>   redo per user mandate (our own design, diverging from Rust): **sprite-stamp renderer**
>   (one drawImage per dot, cached soft dot sprites) + **incremental preview** (only new
>   segments stamped per frame — O(ΔN), fixes quadratic lag on fast drawing). Commit
>   `8585a36c`, Oracle SHIP IT ×2.
> - **2026-08-16 — Phase 3 round 3 (Textured brush refinement & line caps locked-in):**
>   - **Heavy Oil Bristles (`roughbristle`)** locked in as the winning flagship textured brush.
>   - Replaced harsh 2-tier color step with a **continuous parabolic opacity gradient**
>     ($\alpha(u) = \text{baseAlpha} \times (0.96 - 0.18u^2)$) across 14 organic bristle fibers.
>   - **Fixed Line Caps (Filbert Dome vs Straight Chisel):**
>     - `Rounded` (default): True filbert dome profile where outer fibers step back along
>       the stroke in a natural convex circular arc with rounded bristle tips.
>     - `Straight`: Clean flat chisel cut where all fibers terminate along the perpendicular cut.
>   - **Fixed Release Snapping:** Eliminated uncommitted preview extrapolation disconnect
>     and ensured $\alpha = 1.0$ on mouseup, eliminating any backward jump or tip truncation.
>   - Zero-jitter absolute arc-length sampling ($s_k = k \cdot \text{arcStep}$) guaranteed.
> - **Phase status:** 1.x ✅, 2.x ✅, 3.x ✅ (Heavy Oil Bristles locked in),
>   4.x–10.x pending. Combinations (Part 2) pending.

**How to use:**
1. Open http://serverlocal:5173 (dev server). Open this file beside it.
2. Work top-to-bottom. Phase 1 first — everything depends on it.
3. Every item lists the **exact UI location** (which bar/button/menu) so we verify the UI
   itself works, not just the engine.
4. Report per item: `ID — ✅/❌/⚠️/💡 — note`. `⚠️` = works but feels bad, `💡` = idea.
5. Items marked **[KNOWN]** are accepted limitations — confirm or veto, don't re-report.
6. At the end, Part 2 (Combinations) is the most important section. Instabilities appear
   there, not in single-feature tests.

**Setup / fixtures:** `docs/legacy-web/examples/example.rnote` and `misc/file-tests/*.rnote` (legacy)
are in the repo. For text/image tests, use files saved from the real Rust Rnote app
(one with text, one with a bitmap, one with an SVG).

---

# PART 0 — UI MAP (where everything is)

This app is "desktop-like": a canvas in the center, a top toolbar, and side panels.

## Top toolbar (App.svelte)
| Button | Location | Shortcut |
|---|---|---|
| ↩ Undo | leftmost | Ctrl+Z |
| ↪ Redo | next to Undo | Ctrl+Shift+Z |
| **Eraser** | toolbar center | **E** |
| **Brush** | next to Eraser | **B** |
| **Shaper** | next to Brush | **S** |
| Open .rnote | after Shaper | — (file dialog) |
| Save | after Open | — (downloads .rnote) |
| JSON | after Save | — (downloads raw JSON, debug) |
| Default Doc | after JSON | — (restores default A3 doc) |
| Reset | rightmost | — (resets everything) |

**There is no "Select" button.** The *select* tool is the default state. E/B/S toggle
between that tool and select (press B → brush; press B again → back to select).

## Left sidebar (switches with active tool)
- **Select active** → **Selector bar**: `View` `Single` `Rect` `Lasso` `Intersect` buttons.
- **Eraser active** → **EraserBar**: Trash/Split toggles, width controls.
- **Brush active** → **BrushBar**: Marker/Solid/Textured, ⚙ config popover, width, colors.
- **Shaper active** → **ShaperBar**: builder picker, Smooth/Rough, ⚙ config popover,
  stroke/fill colors + alpha, width.

## Right sidebar (always visible) — ConfigPanel: "Document Settings"
Layout, Format, Orientation, DPI, Pattern, Pattern Size (W×H), Background/Pattern/Border
Color, Show Borders, Show Origin, Rows, Cols, Center View, Reset Camera, and a live
size readout (`WxH px @ DPI`).

## Canvas
- Left-drag: draw / select / pan (depends on tool + mode).
- **Middle-drag: ALWAYS pans** (any tool).
- Scroll: pans. **Ctrl+Scroll: zooms** (0.2×–6×).
- Right-click: nothing (context menu suppressed).

---

# PART 1 — PHASE-BY-PHASE TESTS

## Phase 1 — Document & Canvas Core

### 1.1 Default document
- **Where:** fresh load (Default Doc button in toolbar if needed).
- **Check:** A3 portrait 1123×1587 px @ 96 DPI, white background, dots pattern 32×32,
  infinite layout.

### 1.2 Layouts
- **Where:** Right panel → **Layout** dropdown (fixed_size / continuous_vertical /
  semi_infinite / infinite).
- **Check each:**
  - `fixed_size`: exactly 1 page, auto-centered; pan is disabled while it fits the window.
  - `continuous_vertical`: pages stack vertically, auto-centered horizontally.
  - `semi_infinite`: anchored at top-left (0,0); hard wall at origin; NO overshoot to
    right/bottom.
  - `infinite`: grid centered on origin; free panning everywhere.

### 1.3 Rows & Columns
- **Where:** Right panel → **Rows** (always) and **Cols** (only semi_infinite/infinite).
- **Check:** − button disables at 1 (can't go below one page); + grows the page stack.
  **Camera must NOT move when pages are added/removed.**

### 1.4 Format & Orientation
- **Where:** Right panel → **Format** (A6–UsLegal) + **Orientation** (portrait/landscape).
- **Check:** switching format preserves page count (3-page doc stays 3 pages);
  fixed/continuous re-center. Orientation flips W/H correctly.

### 1.5 DPI
- **Where:** Right panel → **DPI** input.
- **Check:** change 96 → 300 → 5000: the size readout updates, **visible rendering must
  NOT change** (DPI is metadata only).

### 1.6 Colors
- **Where:** Right panel → **Background Color / Pattern Color / Border Color**.
- **Check:** each color picker updates the canvas live.

### 1.7 All 6 patterns
- **Where:** Right panel → **Pattern** dropdown (none/lines/grid/dots/isometric_grid/
  isometric_dots).
- **Check:** pattern aligns to the document corner (not the screen); spacing scales with
  zoom; zooming out below ~0.15× hides the pattern (perf guard).

### 1.8 Custom pattern size
- **Where:** Right panel → **Pattern Size** (W and H inputs).
- **Check:** e.g. dots 32→64 doubles the spacing; W and H work independently.
- **New — Pattern Width** (right panel, below Pattern Size): slider 0.25×–4× scales the
  pattern line thickness / dot size live (1.0× = original look). Try 0.5× (thin,
  subtle) and 2× (bold) on dots, grid, and isometric grid. Note: Rust files don't
  have this field — defaults to 1.0× (web-only extension).

### 1.9 Borders & Origin indicator
- **Where:** Right panel → **Show Borders** and **Show Origin** checkboxes.
- **Check:** borders draw the outer rect + page separators; origin draws a crosshair at
  (0,0); both toggle cleanly.

### 1.10 Camera navigation
- **Where:** canvas.
- **Check:**
  - Pan: left-drag in View/select mode; middle-drag in ANY mode; scroll wheel.
  - Zoom: Ctrl+scroll, clamped 0.2×–6× (can't zoom past).
  - **Zoom pivot rules:** fixed/continuous → viewport center while doc fits, cursor when
    overflowing; semi_infinite → top-left corner while fits; infinite → cursor always.
  - Overshoot clamp: panning past a doc edge stops ~96 px beyond it.
  - **Reset Camera** and **Center View** buttons (right panel) work.

### 1.11 High-DPI
- **Where:** any canvas.
- **Check:** on a HiDPI/Retina screen lines stay crisp (no blur). If you only have a
  1× screen, note "n/a".

---

## Phase 2 — File Ingestion & Loaded Content (text + images)

### 2.1 Open .rnote (file picker)
- **Where:** toolbar **Open .rnote** button.
- **Check:** loads `web/static/examples/*` and `misc/file-tests/*` (legacy) files without
  error. Try a file from the real Rust app containing text + images + shapes.

### 2.2 Load via URL
- **Where:** browser address bar — `http://serverlocal:5173/?file=<url-to-.rnote>`.
- **Check:** document loads on page load. (No local file → host one or use a raw GitHub
  URL.)

### 2.3 Corrupt file
- **Where:** Open .rnote → pick a renamed/truncated file (or type garbage into a `.txt`
  and rename to `.rnote`).
- **Check:** red error banner appears, app stays usable, no crash/freeze.

### 2.4 Metadata restore
- **Where:** after opening any real file.
- **Check:** format, orientation, layout, background color/pattern, border settings all
  come back from the file (right panel reflects the file's document).

### 2.5 Text strokes
- **Where:** open a file with text.
- **Check:** font family/size/weight/italic; alignment (start/center/end/fill); word wrap
  with `max_width`; underline + strikethrough.
  **[KNOWN]** the selection box around text uses an approximate fixed size (200×40) — may
  not hug the text. Confirm it doesn't bother you.

### 2.6 Bitmap images (PNG/JPEG)
- **Where:** open a file with a bitmap image.
- **Check:** renders correctly; follows affine (rotate/resize via selection); can be
  selected, moved, rotated, resized.

### 2.7 Vector images (SVG) ⭐
- **Where:** open a file with an SVG stroke.
- **Check (this was broken before):** renders; can be **selected** (does the selection
  box match the image?); translate; resize; rotate. Test small + large SVGs, and an SVG
  inside a doc with other strokes.

### 2.8 Image size fallback
- **Where:** open a file whose image has no explicit size in the JSON.
- **Check:** renders at intrinsic size without crashing.

### 2.9 Async image first render
- **Where:** open an image-heavy file, watch the first frames.
- **Check:** no flicker, no infinite repaint loop while the SVG/blob decodes.

### 2.10 Image-heavy file
- **Where:** open a file with many images.
- **Check:** loads (note: very large files can still crash — **[KNOWN]** deferred Web
  Worker fix). ✅ 2026-08-16: normal files fine; stress/limit testing + streaming for
  very large/heavy files deliberately postponed until everything else is stable
  (tracked as RWP-10.1 + RWP-11.2).

---

## Phase 3 — Brush Tool

### 3.1 Styles
- **Where:** left sidebar **BrushBar** → **Marker / Solid / Textured**.
- **Check:**
  - Marker: translucent, **rounded caps** (default — plan text previously said straight,
    corrected), lives on the highlighter layer (below other strokes).
  - Solid: opaque, rounded caps (default).
  - Textured: scattered dots.

### 3.2 Path builders (feel test)
- **Where:** BrushBar → **⚙** → Builder (Simple / Curved / Modeled).
- **Check each by drawing strokes SLOWLY and FAST:** Simple = straight segments; Curved =
  Catmull-Rom smoothing; Modeled = speed-adaptive smoothing (follows slowly, damps fast
  flicks) + a **predicted tail ahead of the cursor while drawing** that disappears on
  release (intended — matches Rust). Judge the FEEL of each.

### 3.3 Width & color
- **Where:** BrushBar → width **− / +** buttons, presets **2 / 8 / 16**; color swatches
  (8), custom color picker, alpha slider.
- **Check:** live width change between strokes; alpha visible on canvas.

### 3.4 Pressure curves
- **Where:** BrushBar → **⚙** → Pressure Curve (const/linear/sqrt/cbrt/pow2/pow3) —
  Solid shows all curves; Marker is correctly locked to Constant.
- **Check with a stylus (if available):** width varies along the stroke per curve. With a
  mouse everything is constant (no pressure) — that's expected.

### 3.5 Pressure input config
- **Where:** BrushBar → **⚙** → Pressure input: Enabled checkbox, Sensitivity (0.1–3),
  Min (0–1), Max (0–1).
- **Check (stylus):** sensitivity scales response; min/max clamp the width range.

### 3.6 Textured options
- **Where:** BrushBar → ⚙ (textured style) → Density (0.1–10), Distribution (Uniform /
  Normal / Exponential / ReverseExponential).
- **Check:** dot density changes; distribution changes the scatter pattern.
  **Redraw stability:** pan/zoom away and back — the stroke's dots must NOT change.
  **Performance (recently fixed):** draw FAST at density 5–10, then pan — must be smooth
  (was extremely laggy; dots now batched into a single canvas path).

### 3.7 Line cap (solid + marker)
- **Where:** BrushBar → **⚙** → Line Cap (Rounded / Straight) — shown for Solid and
  Marker. Default Rounded.
- **Check:** stroke ends rounded vs flat, on both marker and solid.

### 3.8 Preview fidelity
- **Where:** draw slowly, compare the live preview vs the committed stroke.
- **Check:** identical (width, caps, texture). No sudden change on release — EXCEPT the
  modeled builder, where the predicted tail disappears on release (intended).

### 3.9 Performance
- **Where:** draw quickly.
- **Check:** smooth, no flicker, no lag (static-cache path).

### 3.10 Mouse-leaves-canvas mid-stroke
- **Where:** start a stroke, drag the pointer out of the browser window, release.
- **Check:** stroke commits cleanly; no stuck drag state; no ghost preview; next stroke
  works normally.

---

## Phase 4 — Eraser Tool

### 4.1 Trash mode
- **Where:** press **E** (or toolbar Eraser) → **Trash** toggle.
- **Check:** touching any part of a stroke deletes the whole stroke — brush, shapes,
  text, bitmap image, SVG.

### 4.2 Trash + rotated shapes ⭐ (recently fixed)
- **Where:** shaper → create a rect/ellipse → select + rotate ~30° → switch to Eraser.
- **Check:** the eraser now catches rotated rect/ellipse/grid (it used to miss them).

### 4.3 Split mode
- **Where:** EraserBar → **Split**.
- **Check:** slicing a brush stroke cuts it into separate, independently selectable/
  movable sub-strokes. Test on Simple, Curved AND Modeled strokes.
  Slicing a SHAPE (rect/ellipse) trashes it whole (expected).

### 4.4 Eraser UI & cursor
- **Where:** canvas with Eraser active.
- **Check:** a red square shows the exact eraser footprint; the native cursor is hidden;
  square disappears when pointer leaves the canvas. Width via **− / +**, presets
  **4 / 12 / 24**, and **direct numeric typing** (click the number, type, Enter/blur).

### 4.5 Eraser history
- **Where:** canvas, then Ctrl+Z.
- **Check:** erasing on EMPTY canvas creates NO undo step (recently fixed). A real erase
  = exactly ONE undo step that restores the stroke.

---

## Phase 5 — Shaper Tool (shapes & builders)

### 5.1 One-drag builders
- **Where:** press **S** → ShaperBar → builder picker (top button shows current builder).
- **Check:**
  - **Line:** drag start→end.
  - **Arrow:** shaft + styled `<` head.
  - **Rectangle:** drag from center (first point = center).
  - **Ellipse:** drag from center, OR click-click (center then radius).

### 5.2 Grid (2-phase)
- **Where:** ShaperBar → Grid.
- **Check:** drag = cell size; then MOVE the cursor (no drag) to grow rows/cols; click to
  commit. **[KNOWN]** Escape mid-grid cancels (recently added) — verify it.

### 5.3 FociEllipse (3-click)
- **Where:** ShaperBar → FociEllipse.
- **Check:** 3 clicks (focus 1, focus 2, circumference point); ellipse must pass through
  all 3 points.

### 5.4 Coordinate systems
- **Where:** ShaperBar → CoordSystem2D / CoordSystem3D / QuadrantCoordSystem2D.
- **Check:** 2D emits 4 axes, 3D emits 6 (isometric), Quadrant 2D emits 2 — each axis is
  a SEPARATE stroke (selectable/movable individually).

### 5.5 Beziers + edit mode
- **Where:** ShaperBar → QuadBez (3 clicks: start, cp, end) / CubBez (4 clicks: start,
  cp1, cp2, end).
- **Check:** after commit, click a control point → drag it to reshape; click empty space
  → exits edit mode. All handles clickable.

### 5.6 Unimplemented builders **[KNOWN]**
- **Where:** ShaperBar → Polyline / Polygon.
- **Check:** selecting these currently draws a LINE (builder + renderer not implemented —
  expected, not a bug). Tell us if you want them prioritized.

### 5.7 Constraints
- **Where:** ShaperBar → ⚙ → Constraints: Enable by default, 1:1, 3:2, Golden.
- **Check:** with enabled: line/rect/ellipse/beziers snap to H/V, square/circle (1:1),
  3:2, and 1.618 ratios. Holding **Ctrl** (or Cmd) inverts snapping on/off mid-drag.

### 5.8 Smooth style — caps & line styles
- **Where:** ShaperBar → ⚙ (Smooth style) → Line Cap (straight/rounded), Line Style
  (solid/dotted/dashed_narrow/dashed_equidistant/dashed_wide).
- **Check:** dashed styles on line/arrow/quadbez/cubbez; caps on line/arrow. Which shapes
  accept a fill (rect/grid/ellipse/beziers yes; line/arrow/coord systems no).

### 5.9 Smooth style — fill + alpha
- **Where:** ShaperBar → Fill color + fill alpha slider (below stroke color).
- **Check:** independent stroke alpha and fill alpha on rect/grid/ellipse.

### 5.10 Rough style (rect/grid/ellipse)
- **Where:** ShaperBar → **Rough** toggle → ⚙ → Fill Style (solid/hachure/zig_zag/
  zig_zag_line/crosshatch/dots/dashed) + Hachure Angle (−180..180).
- **Check each fill style** on a rect, a grid, and an ellipse. Hachure angle changes the
  fill line direction.
  **[KNOWN]** hachure/crosshatch lines darken where they cross (Canvas2D alpha
  accumulation) — confirm whether it bothers you.

### 5.11 Rough seed stability ⭐
- **Where:** rough rect/ellipse → pan/zoom away and back; also commit vs preview.
- **Check:** the jitter/dots must be IDENTICAL every redraw and identical between the
  live preview and the committed stroke (stable seed).

### 5.12 Rough missing shapes **[KNOWN]**
- **Where:** ShaperBar → Rough + quadbez/cubbez.
- **Check:** renders nothing (silently skipped) — expected, not a bug.

### 5.13 Brush↔Shaper color sync
- **Where:** set brush color, switch to Shaper (S) — stroke color matches; set shaper
  color, switch to Brush (B) — matches. Check both directions.

---

## Phase 6 — Selection & Manipulation ⭐ (heavy testing — rewrite candidate)

### 6.1 Selection modes
- **Where:** select tool (default) → left sidebar Selector bar: **View / Single / Rect /
  Lasso / Intersect**.
- **Check each:**
  - **View:** pan-only on canvas; click still selects a stroke under the cursor.
  - **Single:** click selects one stroke.
  - **Rect:** drag a rectangle marquee — selects all strokes fully inside.
  - **Lasso:** drag a freeform polygon — selects strokes fully inside.
  - **Intersect:** drag a line through strokes — selects strokes the line crosses.
  - **Shift+click** adds/removes strokes from the selection in all modes.

### 6.2 Selection visuals
- **Where:** select a stroke.
- **Check:** dashed blue box, 4 corner resize handles, rotate handle on the right
  midpoint. Thin strokes get an expanded clickable area. Handles stay clickable at
  zoom 0.2× and 6×.

### 6.3 Translate
- **Where:** drag inside the selection box.
- **Check:** strokes follow the cursor 1:1; bounds box tracks in real time; NO drift
  after release.

### 6.4 Resize ⭐ (rewritten)
- **Where:** drag corner handles.
- **Check:**
  - Opposite corner stays fixed (anchoring).
  - Shrink to the minimum, then grow back — must NOT collapse (recently fixed).
  - **Shift** = uniform scale preserving aspect ratio.
  - Selection box stays glued to the cursor; no jump on release.
  - Test on: plain rect, PRE-ROTATED rect/ellipse, multi-selection, image, text.

### 6.5 Rotate
- **Where:** drag the circle handle on the right side of the box.
- **Check:** rotates around the box center. Then RESIZE the rotated shape — it must not
  "randomly rotate" or drift (recently rewritten).

### 6.6 Heterogeneous selection ⭐
- **Where:** select a brush stroke + a shape + an image + text together (Shift+click /
  Rect mode).
- **Check:** translate, resize (incl. Shift), rotate the whole group; bounds stay
  correct; nothing flips/inverts.

### 6.7 Keys
- **Where:** with selection.
- **Check:** Delete / Backspace deletes selected strokes; Escape clears selection;
  clicking empty canvas clears it.

### 6.8 Selection memory **[KNOWN]**
- **Where:** select a stroke, press B (brush).
- **Check:** selection is cleared on tool switch (no memory). Confirm if that bothers
  you — it's a candidate for change.

### 6.9 Overall feel
- **Report raw impressions:** does selection feel precise? Are handles easy to grab? Any
  jitter, lag, or wrong anchoring? This area may be rebuilt based on your feedback.

---

## Phase 7 — Layer Ordering & Compositing

### 7.1 Z-stack
- **Where:** canvas.
- **Check:** bottom→top = document background < image strokes < marker/highlighter <
  solid brush/shapes/text. Draw marker, then solid over it, add an image from a file.

### 7.2 Translucency
- **Where:** marker over an image; solid pen over marker.
- **Check:** marker highlights the image beneath; solid covers marker cleanly (no
  blending artifacts).

---

## Phase 8 — History & Undo/Redo

### 8.1 Multi-tool chains
- **Where:** draw → shape → erase → move → delete, then Ctrl+Z (all the way) and
  Ctrl+Shift+Z (all the way back).
- **Check:** each step is one logical action; order is correct; no state loss.

### 8.2 No-op prevention
- **Where:** click eraser on empty space; click a selection without moving.
- **Check:** Ctrl+Z does NOTHING after these (recently fixed — no duplicate entries).

### 8.3 Branching
- **Where:** undo twice, then do a NEW action.
- **Check:** redo is disabled (history truncates at the branch).

### 8.4 Undo after load
- **Where:** open a file, press Ctrl+Z immediately.
- **Check:** no crash; restores the loaded state (or does nothing if nothing changed).

### 8.5 Images across undo
- **Where:** file with images → manipulate → undo several steps.
- **Check:** images keep rendering (shared refs preserved, no broken images).

---

## Phase 9 — UI Shell & Controls

### 9.1 Toolbar
- **Where:** all toolbar buttons.
- **Check:** Undo/Redo/Eraser/Brush/Shaper/Open/Save/JSON/Default Doc/Reset each work;
  active tool highlighted; tool buttons toggle back to select on second press.

### 9.2 Shortcuts
- **Where:** keyboard.
- **Check:** E / B / S toggle tools; Ctrl+Z / Ctrl+Shift+Z undo/redo; Escape clears
  selection; Delete/Backspace deletes.

### 9.3 Sidebar collapse
- **Where:** the Config/◀ button in the top-right area.
- **Check:** collapse/expand does not disturb canvas or camera.

### 9.4 Error/loading banners
- **Where:** open a corrupt file (banner) / large file (loading banner).
- **Check:** banners appear and disappear correctly.

### 9.5 Save (.rnote) **[KNOWN]**
- **Where:** toolbar **Save**.
- **Check:** downloads a file. **Note:** it may not open in the Rust app yet (gzip/format
  compat deferred). JSON button downloads readable debug JSON (works).

---

## Phase 10 — Robustness & Performance

### 10.1 Console
- **Where:** F12 → Console.
- **Check:** zero errors/warnings during a full session.

### 10.2 Big document
- **Where:** open/import a doc with 100+ strokes (or draw many).
- **Check:** pan/zoom/draw stays smooth (viewport culling, rough-path cache).

### 10.3 Touch
- **Where:** touch screen or DevTools device mode.
- **Check:** single-finger pan; tap clears selection.

### 10.4 Cursors
- **Where:** canvas.
- **Check:** crosshair (brush/shaper), move (inside selection), nwse-resize (handles),
  grab (rotate), none (eraser).

### 10.5 Window resize
- **Where:** resize the browser window.
- **Check:** canvas resizes; fixed/continuous re-center.

---

# PART 2 — COMBINATION MATRIX ⭐⭐⭐

**This is the most important part.** Individual features can each work while their
combinations break. Test each row against each relevant column. Use the ID scheme
`RWP-Cn.m`. Report even small oddities — this is where we find real bugs.

## C1 — Selection × content type
*Select each content type, then check translate / resize / rotate / delete works.*

| # | Content | Notes |
|---|---------|-------|
| C1.1 | Solid brush stroke | baseline |
| C1.2 | **Textured brush stroke** | does the selection box fit the dot scatter? |
| C1.3 | Marker stroke | |
| C1.4 | Smooth rect / grid / ellipse (filled) | |
| C1.5 | **Rough filled shape** | rough jitter overflows the box? does resize keep seeds stable? |
| C1.6 | Line / arrow (thin) | expanded hit area grabs the line? |
| C1.7 | Quad/cubic bezier | |
| C1.8 | **Text stroke** | box is approximate ([KNOWN]); resize/rotate still fine? |
| C1.9 | **Bitmap image** | |
| C1.10 | **SVG image** ⭐ | selection box matches the SVG? |
| C1.11 | Grid / coord system | select ONE axis of a coord system; then all |
| C1.12 | Rotated rect/ellipse | select AFTER rotating |

## C2 — Resize/rotate × content
| # | Content | Check |
|---|---------|-------|
| C2.1 | Rough filled rect | shrink/grow keeps rough seed; stroke width changes with resize? |
| C2.2 | Textured brush | resize scales the dot density or the whole stroke? |
| C2.3 | SVG image | non-uniform resize (drag one axis more than other) |
| C2.4 | Bitmap image | as above |
| C2.5 | Text | resize changes font size or just the box? |
| C2.6 | Rotated rect | resize AFTER rotation (parallax/stability) |
| C2.7 | Rotated SVG | rotate then resize, both non-uniform |
| C2.8 | Multi-select: rough + image | |
| C2.9 | Shift-aspect resize on mixed group | |

## C3 — Eraser × content
| # | Content | Check |
|---|---------|-------|
| C3.1 | Textured brush (trash + split) | |
| C3.2 | Rough filled rect | trash whole (split trashes whole too) |
| C3.3 | SVG image | trash deletes; split trashes |
| C3.4 | Bitmap image | |
| C3.5 | Text stroke | |
| C3.6 | Rotated shapes (all) | eraser catches them now? |
| C3.7 | Curved/Modeled brush split | clean cut? sub-strokes independent? |
| C3.8 | Eraser at zoom 0.2× and 6× | footprint matches red square |

## C4 — Camera × gestures
| # | Gesture | Check |
|---|---------|-------|
| C4.1 | Middle-drag during brush stroke | pans, doesn't draw (fixed) |
| C4.2 | Middle-drag during eraser sweep | |
| C4.3 | Zoom (Ctrl+scroll) during Grid phase 2 | grid preview stays glued to cursor? |
| C4.4 | Zoom during bezier construction | |
| C4.5 | Zoom during selection drag | selection follows correctly |
| C4.6 | Scroll-pan during resize drag | no jump |
| C4.7 | Mouse leaves window during shaper phase | no stuck state |

## C5 — Undo/redo × content
| # | Content | Check |
|---|---------|-------|
| C5.1 | Textured brush stroke | undo restores exact dots |
| C5.2 | Rough shape | undo restores exact jitter (same seed) |
| C5.3 | SVG image manipulation | undo restores image |
| C5.4 | Multi-select transform | undo restores group |
| C5.5 | Erase then undo (all content types) | |
| C5.6 | Ctrl+Z DURING a drag | does it cancel the drag cleanly? |

## C6 — Tool switching × selection
| # | Action | Check |
|---|--------|-------|
| C6.1 | Select → press B mid-selection | selection cleared ([KNOWN]); draw works |
| C6.2 | B then S mid-stroke | no crash, no stuck tool |
| C6.3 | E then B immediately | eraser state doesn't leak into brush |
| C6.4 | Color sync: set shaper color → draw brush stroke | correct color |

## C7 — Layers/alpha × content
| # | Stack | Check |
|---|-------|-------|
| C7.1 | Rough hachure OVER image | darkening acceptable? |
| C7.2 | Marker OVER SVG | highlight effect works |
| C7.3 | Solid OVER rough hachure | no weird blend |
| C7.4 | Text OVER rough shape | readable? |

## C8 — Interruptions & edge sequences
| # | Sequence | Check |
|---|----------|-------|
| C8.1 | Grid phase 2 → Escape | cancels cleanly (no partial grid) |
| C8.2 | Bezier edit → Escape | exits edit cleanly |
| C8.3 | FociEllipse click 2 → Escape | cancels |
| C8.4 | Double-click quickly | no double strokes, no crash |
| C8.5 | Draw → Ctrl+Z → redo → draw | history stays sane |
| C8.6 | Rapid tool key spam (EBSESBE) | no crash, sensible state |
| C8.7 | Open file → immediately erase | works on loaded content |
| C8.8 | Open file → select all → rotate | mixed-content group rotate |

## C9 — Boundaries & zooms
| # | Check |
|---|-------|
| C9.1 | Shrink selection to min, release, resize again (collapse regression) |
| C9.2 | Zoom to 0.2×, select a stroke, resize | handles clickable, math correct |
| C9.3 | Zoom to 6×, rotate a large shape | pivot correct |
| C9.4 | Pan far right/bottom (semi_infinite) | wall holds |
| C9.5 | Pan infinitely (infinite layout) | no drift, no NaN |
| C9.6 | Overshoot clamp at 0.2× and 6× | sane |

---

# PART 3 — FEEDBACK SHEET

Copy this format for each item (works best in a list you paste back):

```
<ID> — ✅ works / ❌ broken / ⚠️ works-but-feels-bad / 💡 idea
<one or two lines: what you did, what happened, what you expected>
```

Example:
```
6.4 — ⚠️ Resizing a rotated rect feels ok but the box lags one frame behind the cursor.
C2.3 — ❌ Non-uniform resize of an SVG flips it horizontally when dragging left past the pivot.
```

Also note at the end:
- Anything that made you lose work or get stuck (top priority).
- The 3 things that feel best and the 3 that feel worst.
- Any feature you want added/removed/redesigned.

---

*After your feedback: we compile everything, plan fixes with Oracle (including the
selection rewrite if you want it), and only then continue implementation.*
