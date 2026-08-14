# Manual Testing Plan — Rnote Web Client

**Purpose:** Go through the ENTIRE app step by step, in dependency order (core → dependent),
and give feedback per item: ✅ works / ❌ broken / ⚠️ works but feels bad / 💡 idea. Then we
plan fixes, rebuilds, and only then continue implementation.

**How to use:**
1. Keep this open next to http://serverlocal:5173 (dev server).
2. Go phase by phase, item by item. Each line = one experiment.
3. For each item, copy the item ID and your verdict + notes (e.g. `3.4 — ⚠️ Solid brush feels
   thin at width 2, preview is wider than the committed stroke`).
4. Items marked **[KNOWN]** are known states — don't report them as new bugs, just confirm or
   tell us your preference.

**Test files:** `web/static/examples/*.rnote`, `misc/file-tests/*.rnote` (legacy versions),
and files you save from the real Rust app (use "Open .rnote" or `?file=` URL).

---

## Phase 1 — Document & Canvas Core (foundation)

- [ ] **1.1 Default document**: fresh page = A3 portrait 1123×1587 px @96 DPI, white
      background, dots pattern 32×32, infinite layout.
- [ ] **1.2 Layouts** (ConfigPanel → Layout):
  - `fixed_size`: exactly 1 page, auto-centered; pan disabled while it fits the screen.
  - `continuous_vertical`: pages stacked vertically, auto-centered horizontally.
  - `semi_infinite`: anchored top-left at origin; hard wall at origin; no overshoot
    right/bottom.
  - `infinite`: grid centered on origin; free panning.
- [ ] **1.3 Rows/Columns controls**:
  - Buttons disable at count 1 (can't go below one page).
  - Columns control hidden for `fixed_size` and `continuous_vertical`.
  - Adding/removing pages changes the doc bounds but the CAMERA must not move.
- [ ] **1.4 Format & orientation switch** (A6–UsLegal, portrait/landscape):
  - Page count preserved when switching (3-page doc stays 3 pages).
  - Auto-centers for fixed/continuous.
- [ ] **1.5 DPI**: change DPI — display value changes, visible rendering must NOT change.
- [ ] **1.6 Colors**: background color, pattern color, border color.
- [ ] **1.7 All 6 patterns**: none / lines / grid / dots / isometric_grid / isometric_dots —
      aligned to the document corner; zooming out below ~0.15 hides the pattern.
- [ ] **1.8 Custom pattern size** (W×H inputs): pattern scales with it.
- [ ] **1.9 Borders & origin**: "Show Borders" (outer rect + page separators),
      "Show Origin" (crosshair at 0,0) — toggle both.
- [ ] **1.10 Camera**:
  - Pan: left-drag in View mode, middle-drag (any mode), scroll wheel.
  - Zoom: Ctrl+scroll, clamped 0.2×–6.0×.
  - Zoom pivot: viewport center while the doc fits; mouse cursor when it overflows;
    semi_infinite pivots at top-left corner while it fits.
  - Overshoot clamp: ±96 px beyond the doc edge.
  - "Reset Camera" + "Center View" buttons.
- [ ] **1.11 High-DPI**: rendering stays crisp on a HiDPI/Retina display.

## Phase 2 — File Ingestion & Loaded Content (text + images)

- [ ] **2.1 Open .rnote** via the file picker (examples, legacy `misc/file-tests/*`, and a
      real file from the Rust app — ideally one containing text + images + shapes).
- [ ] **2.2 Load via URL**: `?file=<url>` query param.
- [ ] **2.3 Legacy layouts** (flat / old wrapper) load without error.
- [ ] **2.4 Corrupt file**: shows the red error banner, no crash, app still usable.
- [ ] **2.5 Document metadata restored**: page format, orientation, layout, background
      color/pattern, border settings all come back from the file.
- [ ] **2.6 Text strokes render**: font family/size/weight/italic; alignment
      (start/center/end/fill); word wrap with `max_width`; underline + strikethrough.
      **[KNOWN]** selection box on text uses an approximate fixed size (200×40) — may not
      hug the text tightly.
- [ ] **2.7 Bitmap images** (PNG/JPEG): render correctly, follow affine transform, can be
      selected.
- [ ] **2.8 Vector images (SVG)** ⭐: this was broken before — SVG strokes must render,
      select, translate, resize, rotate. **[KNOWN]** some SVG hitbox issues were reported
      previously — test thoroughly (small + large SVGs, rotated, in a multi-stroke doc).
- [ ] **2.9 Images without explicit size**: fall back to intrinsic dimensions cleanly.
- [ ] **2.10 Image first render**: no flicker or infinite repaint loop while SVG/blob
      decodes asynchronously.
- [ ] **2.11 Image-heavy file**: loads (note: very large files may still crash —
      **[KNOWN]** deferred Web Worker fix).

## Phase 3 — Brush Tool

- [ ] **3.1 Styles**:
  - Marker: translucent, straight caps, lives on the highlighter layer (under other
    strokes).
  - Solid: opaque, rounded caps.
  - Textured: scattered dots.
- [ ] **3.2 Path builders** (⚙ config): Simple (straight segments) / Curved (smoothed) /
      Modeled (EMA smoothing + velocity prediction — default). Judge the FEEL of each.
- [ ] **3.3 Width & color**: +/− buttons, presets (2/8/16), 8 color swatches, custom color
      picker, alpha slider.
- [ ] **3.4 Pressure curves** (const/linear/sqrt/cbrt/pow2/pow3) — with a stylus, width must
      vary mid-stroke (just fixed). With a mouse everything is constant 1.0 pressure.
- [ ] **3.5 Pressure input config**: sensitivity + min/max (⚙ popover).
- [ ] **3.6 Textured options**: density + 4 distributions (Uniform/Normal/Exponential/
      ReverseExponential) — redraw stability (same stroke = same dots, no jitter between
      frames).
- [ ] **3.7 Line cap** (solid): rounded vs straight.
- [ ] **3.8 Preview fidelity**: the live preview must look identical to the committed stroke
      (width, caps, texture).
- [ ] **3.9 Performance**: drawing stays smooth (static-cache path), no flicker.
- [ ] **3.10 Mouse-leaves-canvas mid-stroke**: stroke commits cleanly, no stuck drag state,
      no ghost preview.

## Phase 4 — Eraser Tool

- [ ] **4.1 Trash mode**: touching any part of a stroke deletes the whole stroke (brush,
      shapes, text, images).
- [ ] **4.2 Trash + rotated shapes**: rotated rect/ellipse/grid erased correctly (just
      fixed — previously missed).
- [ ] **4.3 Split mode**: slicing a brush stroke cuts it into separate strokes (also test on
      a Curved/Modeled stroke). Shapes are trashed whole in split mode.
- [ ] **4.4 Eraser UI**: red square matches the exact eraser size; native cursor hidden;
      width via +/−, presets (4/12/24), and direct typing.
- [ ] **4.5 Eraser history**: erasing on EMPTY canvas creates no undo step (just fixed);
      a real erase = exactly 1 undo step.

## Phase 5 — Shaper Tool (shapes & builders)

- [ ] **5.1 One-drag builders**: Line, Arrow (styled `<` head), Rectangle, Ellipse (drag
      from center, or click-click for center+radius).
- [ ] **5.2 Multi-phase builders**:
  - Grid: phase 1 drag = cell size → move cursor to expand rows/cols (no drag needed) →
    click commits. **[KNOWN]** Escape mid-grid cancels (just added).
  - FociEllipse: 3 clicks (f1, f2, circumference point) — ellipse must pass through all 3.
- [ ] **5.3 Coord systems**: 2D = 4 axes, 3D = 6 axes (isometric), Quadrant 2D = 2 axes —
      each axis is a separate stroke.
- [ ] **5.4 Beziers + edit mode**: QuadBez (3 clicks) and CubBez (4 clicks) — after commit,
      click a handle to drag it; click outside to finish editing.
- [ ] **5.5 Unimplemented builders** **[KNOWN]**: selecting Polyline or Polygon currently
      draws a LINE (builder + renderer not implemented yet — this is expected, not a bug).
      Note if you want them prioritized.
- [ ] **5.6 Constraints**: with "Enable by default" on, check H/V, 1:1, 3:2, Golden; Ctrl
      (or Cmd) inverts snapping on/off. Test on line/rect/ellipse/beziers.
- [ ] **5.7 Smooth style**: stroke width, stroke color + alpha, fill color + alpha; line
      caps straight/rounded; line styles solid/dotted/dashed_narrow/dashed_equidistant/
      dashed_wide. Check which shapes accept fills (rect/grid/ellipse/beziers yes;
      line/arrow/coord systems no) and that dashed styles apply to lines/arrows/beziers.
- [ ] **5.8 Rough style (rect/grid/ellipse)**: stroke width/color, fill color, 7 fill styles
      (solid/hachure/zig_zag/zig_zag_line/crosshatch/dots/dashed), hachure angle slider.
      **[KNOWN]** hachure/crosshatch lines darken at intersections (Canvas2D alpha
      limitation) — check if it bothers you.
- [ ] **5.9 Rough seed stability**: preview must look like the committed stroke (same dots/
      jitter); redraws (pan/zoom) must not change the stroke.
- [ ] **5.10 Rough missing shapes** **[KNOWN]**: rough style on quadbez/cubbez is silently
      skipped (renders nothing) — expected, not a bug.
- [ ] **5.11 Brush↔Shaper color sync**: change shaper stroke color → brush color follows;
      switch to shaper → it uses the brush color.

## Phase 6 — Selection & Manipulation ⭐ (heavy testing — candidate for rewrite)

- [ ] **6.1 Selection modes** (selector bar when Select tool active): View (pan; click
      selects), Single, Rect (marquee), Lasso (polygon), Intersect (freeform line
      crossing). Test each with Shift+click add/remove.
- [ ] **6.2 Selection visuals**: dashed blue box, 4 corner handles, rotate handle on right
      midpoint; thin strokes get an expanded clickable area.
- [ ] **6.3 Translate**: drag inside the box — strokes follow the cursor 1:1, bounds box
      tracks in real time, no drift after release.
- [ ] **6.4 Resize**: drag corner handles:
  - Opposite corner stays fixed (anchoring).
  - Shrink to the minimum then grow back — must not collapse (just rewritten).
  - Shift = uniform scale preserving aspect ratio.
  - Test on: axis-aligned rect, pre-rotated rect/ellipse, multi-selection, image, text.
  - Selection box must stay glued to the cursor, no jumps on release.
- [ ] **6.5 Rotate**: drag the circle handle around the box center; then resize the rotated
      shape — must not "randomly rotate" or drift (just rewritten).
- [ ] **6.6 Heterogeneous selection**: select brush + shape + image + text together and
      translate/resize/rotate as a group.
- [ ] **6.7 Handles at zoom extremes**: handles stay clickable at 0.2× and 6.0× zoom.
- [ ] **6.8 Keys**: Delete/Backspace deletes; Escape clears; clicking empty canvas clears.
- [ ] **6.9 Selection memory** **[KNOWN]**: switching tools clears the selection (no memory).
      Tell us if this bothers you.
- [ ] **6.10 Overall feel**: report anything that feels off — this area is a rewrite
      candidate, so raw feedback is the point.

## Phase 7 — Layer Ordering & Compositing

- [ ] **7.1 Z-stack**: document background < image strokes < marker/highlighter <
      solid brush/shapes/text (bottom→top). Draw marker, then solid over it, then check
      ordering with an image stroke from a file.
- [ ] **7.2 Translucency**: marker over image highlights it; solid over marker covers it
      cleanly.

## Phase 8 — History & Undo/Redo

- [ ] **8.1 Multi-tool chains**: draw → shape → erase → move → delete, then Ctrl+Z through
      everything and Ctrl+Shift+Z back — each step must be one logical action.
- [ ] **8.2 No-op prevention**: clicks that change nothing must not add undo steps (just
      fixed).
- [ ] **8.3 Branching**: undo twice, do a NEW action — redo must be disabled (history
      truncates).
- [ ] **8.4 Undo after load**: loading a file, then undo, must not crash and must restore
      the loaded state.
- [ ] **8.5 Images across undo**: undoing past actions on documents with images must not
      break image rendering (shared image refs).

## Phase 9 — UI Shell & Controls

- [ ] **9.1 Toolbar**: Undo, Redo, Eraser, Brush, Shaper, Open, Save, JSON, Default Doc,
      Reset — all work; active tool highlighted.
- [ ] **9.2 Shortcuts**: E / B / S toggle tools; Ctrl+Z undo; Ctrl+Shift+Z redo.
- [ ] **9.3 ConfigPanel**: collapse/expand (◀ Config / ▶) without disturbing the canvas or
      camera.
- [ ] **9.4 JSON debug download**: downloads readable snapshot JSON.
- [ ] **9.5 Save (.rnote)** **[KNOWN]**: download works but the file may not open in the
      Rust app yet (gzip/format compat deferred) — confirm current behavior, we'll fix
      later.
- [ ] **9.6 Error/loading banners**: appear and disappear correctly.

## Phase 10 — Robustness & Performance

- [ ] **10.1 Console**: zero errors/warnings during a full session (F12 → Console).
- [ ] **10.2 Big doc**: 100+ strokes — pan/zoom/draw stays smooth (viewport culling,
      rough-path cache).
- [ ] **10.3 Touch**: single-finger pan; tap clears selection.
- [ ] **10.4 Cursors**: crosshair (draw/shape), move (inside selection), nwse-resize
      (handles), grab (rotate), none (eraser).
- [ ] **10.5 Window resize**: canvas resizes; fixed/continuous re-center.

---

## Feedback sheet (copy per item)

```
<item> — <✅/❌/⚠️> <one-line note, or paste the details>
```

After you finish all phases (or as you go), I'll compile your feedback, we plan the fixes
with Oracle (including the selection rewrite if you want it), and only then implement.
