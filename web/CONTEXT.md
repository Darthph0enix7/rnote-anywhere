# Rnote Web Client — Complete Documentation (v2.2 Shaper)

## Overview

This is a zero-server, browser-only port of the Rnote vector drawing application. It renders `.rnote` files in a `<canvas>` element. The app has four tools: **Select** (manipulate), **Brush** (freehand drawing), **Eraser** (delete strokes), and **Shaper** (geometric shapes). All rendering is Canvas2D. The original Rust desktop app uses GTK4 + Cairo/Piet; this web port reimplements everything in TypeScript with Svelte for the UI shell.

**Architecture:**
```
src/
├── types/rnote.ts           # All data types mirroring Rust's JSON schema
├── types/engine.ts          # Document, Snapshot, SlotMap
├── types/strokes.ts         # Stroke data with style options
├── engine/                  # Core logic (no rendering)
│   ├── camera.ts            # Pan/zoom/clamp
│   ├── strokes.ts           # Merge, sort, bounds, culling
│   ├── transform.ts         # Translate/scale/rotate per stroke type
│   ├── eraser.ts            # Trash + split eraser modes
│   ├── constraints.ts       # Ratio snapping (H/V/1:1/3:2/Golden)
│   ├── hitTest.ts           # Screen→doc, top→bottom point-in-AABB
│   └── builders/
│       ├── common.ts        # PathBuilder, Element, PressureCurve
│       ├── SimpleBuilder.ts # Line segment builder
│       ├── CurvedBuilder.ts # Catmull-Rom→cubic bezier
│       ├── ModeledBuilder.ts# EMA smoothing + prediction
│       └── ShaperBuilders.ts# All 7 shape builders
├── store/                   # Zustand vanilla stores
│   ├── documentStore.ts     # Load/parse, CRUD, undo/redo, eraser apply
│   ├── cameraStore.ts       # Pan/zoom/resize
│   ├── selectionStore.ts    # Selected keys, union bounds, preview
│   ├── historyStore.ts      # 100-entry undo/redo with smart clone
│   ├── toolStore.ts         # Current tool (select|eraser|brush|shaper)
│   ├── eraserStore.ts       # Eraser width + style
│   ├── brushStore.ts        # 3 styles, builder, width, color, pressure
│   ├── shaperStore.ts       # Builder, style, colors, constraints
│   └── imageStore.ts        # Shared bitmap/vector registry
├── renderers/               # Canvas2D rendering per stroke type
│   ├── Renderer.ts          # Orchestrator
│   ├── BackgroundRenderer.ts# 6 patterns + borders
│   ├── StrokeRenderer.ts    # Cull→camera→dispatch
│   ├── BrushStrokeRenderer.ts# Smooth/Rough/Textured
│   ├── ShapeStrokeRenderer.ts# Smooth + rough shapes, dot fill, cache
│   ├── TextStrokeRenderer.ts# Word wrap + affine draw
│   ├── BitmapImageRenderer.ts# Async ImageBitmap + affine
│   ├── VectorImageRenderer.ts# Async SVG Image + affine
│   └── SelectionRenderer.ts # Dashed rect + handles + lasso
└── components/
    ├── App.svelte           # Toolbar + key shortcuts
    ├── CanvasStage.svelte   # Canvas, gestures, previews (1200+ lines)
    ├── ConfigPanel.svelte   # Document settings sidebar
    ├── EraserBar.svelte     # Width input, presets, style toggles
    ├── BrushBar.svelte      # Style, config, width, color, alpha
    └── ShaperBar.svelte     # Builder picker, style, config, colors
```

---

## 1. Select Tool

### Non-technical behavior
- Click a stroke to select it (shows dashed blue box with 4 corner handles and a rotate handle).
- Shift+click to toggle selection (add/remove from multi-selection).
- Drag inside the selection box to translate selected strokes.
- Drag corner handles to resize (scale around opposite corner).
- Drag the circle handle on the right midpoint to rotate.
- Lasso modes: hold and drag to draw a rectangle or polygon; everything inside gets selected.

### Technical implementation
- **Selection store** (`selectionStore.ts`): holds `Set<number>` of selected stroke indices and their union `Aabb` bounds. Supports `select`, `deselect`, `toggle`, `selectMultiple`, `clear`, `setBounds`, `recomputeBounds`.
- **Hit testing** (`hitTest.ts`): iterates strokes top-to-bottom (highest z-order first), tests if screen point falls within expanded AABB (minimum 8px radius for thin strokes).
- **Bounds** (`strokes.ts`): `computeBounds()` unions the AABBs of all selected strokes. Each stroke type computes its own bounds (see Section 7). Text strokes fall back to hardcoded 200×40 if no affine exists.
- **Manipulation** (`CanvasStage.svelte`): three modes (`translate`, `resize`, `rotate`). Each tracks `startDocPos`, `startBounds`, and `lastApplied` (cumulative delta). On pointermove, applies relative delta transform to all selected strokes via `documentStore; on pointerup, records history.
- **Rotation direction**: column-vector matrix convention matching Canvas2D's internal transform. Positive angle = counterclockwise. Affine-based shapes compose rotation into their 3×3 matrix via `composeRotationAffine()`; point-based shapes rotate each point individually.
- **Known issue**: scaling uses `setBounds` dynamically during drag but relies on `recomputeBounds()` on release, which reads the stroke data. If stroke data's bounds haven't been updated (e.g., image rotation not composed into affine), the selection box reverts. Fixed for rect, grid, images, and text.

---

## 2. Brush Tool (Freehand Drawing)

### Non-technical behavior
- Click and drag to draw. Release to finalize.
- Three styles: **Marker** (translucent highlighter, drawn beneath other strokes), **Solid** (normal pen), **Textured** (scattered dot pattern).
- Three builders: **Simple** (straight line segments), **Curved** (smoothed curves), **Modeled** (EMA smoothing with velocity prediction — default).
- Supports pen pressure (untested with real stylus). Configurable sensitivity.

### Technical implementation

**Drawing flow:**
1. Pointerdown: create builder, record start element, `brushActive = true`
2. Pointermove: `builder.addElement()` → segments → push to local `brushPath`. Build `brushPreviewStroke` for live preview. Stroke NOT inserted into store yet.
3. Pointerup: finalize path, insert as `{ brushstroke: { path, style } }`, record history.

**Preview rendering (static cache):**
- Two offscreen canvases: `staticBgCanvas` (background pattern + borders) and `staticStrokeCanvas` (all committed strokes with `showSelection: false`).
- Main canvas composites: clear → background fill → staticBgCanvas → [marker preview] → staticStrokeCanvas → [solid preview] → [eraser preview].
- Caches are rebuilt only on document/camera/resize changes (`staticDirty`).
- After clearing, main canvas is filled with `#f6f5f4` (document background color) to prevent transparent areas flashing white.

**Brush styles:**
- **Marker**: `{ smooth: { stroke_width, stroke_color, fill_color, pressure_curve: 'const', line_cap: 'straight' } }`. Layer = `'highlighter'` (z-order priority 2 — beneath normal strokes).
- **Solid**: `{ smooth: { stroke_width, stroke_color, fill_color, pressure_curve, line_cap: 'rounded' } }`. Layer = `{ user_layer: 0 }`.
- **Textured**: `{ textured: { stroke_width, stroke_color, seed, density, distribution, pressure_curve } }`. Uses mulberry32 PRNG with `seedAdvance()` for deterministic dots. Supports distribution types: Uniform, Normal, Exponential, ReverseExponential.

**Path builders** (`common.ts`):
- `SimpleBuilder`: `lineto` segments, direct point-to-point.
- `CurvedBuilder`: Catmull-Rom interpolation → cubic bezier. Preview produces smoothed cubic segments matching final output.
- `ModeledBuilder`: EMA smoothing (alpha=0.3) with optional velocity prediction (max 6 points ahead). Default builder.

**Smooth rendering** (`BrushStrokeRenderer.ts`):
- **Constant-width fast path**: if `pressure_curve === 'const'` and all pressures ≈ 1.0, uses simple `strokePenPath()` with `ctx.stroke()`. Avoids contour-building math.
- **Variable-width path**: `flattenPenPath()` subdivides beziers into 2-7 subsegments (max 10px between samples). `drawVariableWidthPath()` builds left+right contour polygon with rounded caps → `ctx.fill()`. Pressure curves: `const`, `linear`, `sqrt`, `cbrt`, `pow2`, `pow3`.

**Rough rendering**:
- Flattens path, feeds points to rough.js `gen.curve()`, strokes resulting SVG paths. Uses `disableMultiStroke: true`.

**Textured rendering** (`texturedPrototypes.ts` / `BrushStrokeRenderer.ts`):
- High-contrast artistic media prototypes selectable via BrushBar ⚙ popover:
  1. **Heavy Oil Bristles (`roughbristle`) — Default Flagship**: 14 bold wavy vector ribbons with a continuous parabolic opacity gradient (Core 0.95 -> Mid 0.86 -> Outer 0.78), user-configurable line caps (Rounded vs Straight/Butt), organic edge fray skips, and zero-jitter arc-length sampling. Batched into 3 Path2D vector stroke calls (<0.12ms).
  2. **Artistic Dry Rake (`dryrake`)**: 14 chunky bristle tufts clustered in 5 organic bundles with convex filbert profile and dynamic dry-brush chatter skips.
  3. **Chunky Charcoal (`charcoal`)**: 128×128 procedural tip stamp with 14 bold irregular bristle clumps (3.5–9px) and crisp paper tooth voids stamped along path tangent.
  4. **Sumi / Manga Split-Nib (`sumirake`)**: 6 chisel bands with dynamic gap expansion on tight curves and speed bursts.
  5. **Noise Hull (`hull`)**: Contour displacement.
  6. **Legacy Sprite Dots (`sprite`)**: Dot sprite accumulator.
- All prototypes use uniform absolute arc-length resampling (`prepareSamples`) making texture frequency independent of drawing speed. Deterministic integer hash/PRNG seeding ensures 100% reproducibility.

**Color sync with shaper**: switching to shaper copies brush's current color. Changing shaper stroke color syncs back to brush.

---

## 3. Eraser Tool

### Non-technical behavior
- A red square follows the cursor. Click and drag to erase.
- **Trash mode**: deletes entire strokes that the eraser touches (stroke outline touched → whole stroke gone).
- **Split mode**: cuts brush strokes into segments where the eraser passes. Shape strokes are trashed whole (cannot be split into fragments).

### Technical implementation
- `eraserAabb(cx, cy, width)` → square AABB centered at cursor.
- **Trash mode** (`trashCollidingStrokes`): for each stroke whose AABB intersects eraser, sets slot to null. Brush strokes also require per-segment intersection (avoids erasing a stroke whose AABB barely touches the eraser while the actual path doesn't). Lazy array copy — only creates new arrays on first actual deletion.
- **Split mode** (`splitCollidingStrokes`): `hittestPathSegments()` returns sorted indices of path segments intersected by eraser. Brush stroke is deep-cloned, cut at hit boundaries, pre-first-hit fragment replaces original slot, middle/after fragments get new slots with incremented `chrono_counter`. Shape strokes are trashed whole (cannot split rectangles/lines).
- **Viewport awareness**: skips strokes outside visible viewport + 100px margin.
- **Undo support**: `recordHistory()` is called before applying eraser changes.

---

## 4. Shaper Tool (Geometric Shapes)

### Non-technical behavior
- Select a shape from the builder picker (Line, Arrow, Rectangle, Grid, 2D/3D/Quadrant Coord Systems).
- Choose style: **Smooth** (clean vectors with line caps and dash styles) or **Rough** (sketchy hand-drawn look).
- Click and drag to place the shape. Release to commit.
- **Grid**: click-drag to define the first cell, then move cursor to expand rows/columns, click again to commit.
- **Coord systems**: single click-drag from origin to axis tip. Multiple line strokes are emitted (4 for 2D, 6 for 3D, 2 for quadrant).
- Ctrl/Meta inverts constraint snapping.
- Fill styles apply to rectangles and grids (hachure, crosshatch, dots, dashed, solid, zigzag). Lines and coord systems have no fills.
- All shapes support translation, rotation, and scaling after placement.

### ShaperBuilders reference

| Builder | Phase | `move()` | `build()` | `buildAll()` | Notes |
|---------|-------|----------|-----------|-------------|-------|
| **LineBuilder** | 1 | constrain delta from start | `{ line: { start, end } }` | — | |
| **ArrowBuilder** | 1 | constrain delta from start | `{ arrow: { start, tip } }` | — | |
| **RectangleBuilder** | 1 | constrain delta from start | `{ rect: { cuboid: { half_extents }, transform } }` | — | |
| **GridBuilder** | 2 | phase 1: constrain from start; phase 2: constrain from cellOrigin | phase 1: rect; phase 2: grid | — | `wantsCommit=false` in phase 1 |
| **CoordSystem2D** | 1 | constrain delta from tipY | preview line (right axis) | 4 lines (up/down/right/left) | origin = click, center = (tipY.x, tipX.y) |
| **CoordSystem3D** | 1 | constrain delta from tipZ | preview line (Y axis) | 6 lines (Z/Y/X + mirrored) | X axis is isometric diagonal |
| **QuadrantCoordSystem2D** | 1 | constrain delta from tipY | preview line (right axis) | 2 lines (+Y, +X only) | single quadrant only |

### Shape types and coordinate systems

| Shape | Type | World-space coordinates | Affine usage |
|-------|------|------------------------|-------------|
| Line | `{ line: { start, end } }` | Absolute `[x,y]` pairs | No affine — point-based |
| Arrow | `{ arrow: { start, tip } }` | Absolute `[x,y]` pairs | No affine — point-based |
| Rectangle | `{ rect: { cuboid: { half_extents }, transform: { affine: [9 numbers] } } }` | Center at `affine[6],[7]`; local rect at `(-hx,-hy, 2hx, 2hy)` | `ctx.transform(aff)` applies full 3×3 |
| Grid | `{ grid: { cell_half_extents, rows, cols, col_sign, row_sign, transform } }` | Cell (0,0) center at `affine[6],[7]`; cell (c,r) at `(c*sign*w-hx, r*sign*h-hy)` in local space | `ctx.transform(aff)` applies to whole grid |
| Ellipse | `{ ellipse: { radii, transform } }` | Same pattern as rectangle | Same |
| QuadBez/CubBez | `{ quadbez/cubbez: { start, cp/cp1, cp2, end } }` | Absolute points | No affine |

### Smooth style rendering (dispatched from `renderShapeStroke`)

| Shape | Render function | Line style | Fill |
|-------|----------------|------------|------|
| Line | `drawLine()` | solid/dotted/dashed_narrow/dashed_equidistant/dashed_wide | No |
| Arrow | `drawArrowHead()` — shaft + two arm lines forming `<` | Same as parent line style | No |
| Rectangle | `drawSmoothRect()` — fillRect + strokeRect with lineStyle | Same | Solid fill with color alpha |
| Grid | `drawSmoothRectCell()` per cell inside `ctx.transform()` | Same | Solid fill per cell |

**Arrow head geometry**: arm angle = π/5.5 (~33°), arm length = `max(strokeWidth * 8, 24)` (ensures 4+ dots visible on dotted style). Arms drawn as styled lines from tip outward.

**Line caps**: `'straight'` → butt, `'rounded'` → round. Dotted style always forces `round` (so individual dots render as circles).

**Dash patterns** (`getDashPattern`): solid `[]`, dotted `[0, w*3]`, dashed_narrow `[w*2, w*1.5]`, dashed_equidistant `[w*3, w*3]`, dashed_wide `[w*6, w*3]`.

### Rough style rendering (dispatched from `renderShapeStrokeRough`)

Only `rect`, `grid`, and `line` shapes have rough rendering. Arrow, ellipse, beziers, polylines are silently skipped.

**Rectangle/grid rough rendering (`drawRoughRect` / `drawRoughRectCell`):**
1. Clip to rectangle bounds.
2. Cache lookup (SVG path cache with LRU 300 entries): key = `{seed|x|y|w|h|fillStyle|hachureAngle|strokeWidth|strokeColorRGBA|fillColorRGBA}`. Preview uses coordinates rounded to 0.5px for cache stability.
3. Cache miss → generate via rough.js `rc.rectangle()` → `rc.toPaths()` returns `Array<{ d: string, stroke?: string, fill?: string }>`.
4. Draw fills first → dots fill (if applicable) → strokes last (dots under outline).
5. Stroke width compensated: `ctx.lineWidth = opts.strokeWidth * 1.8` to visually match smooth stroke thickness.
6. `disableMultiStroke: true, disableMultiStrokeFill: true` on rough.js generator.

**Fill styles** (mapped to rough.js via `roughFillStyle()`):
- `solid` → `'solid'`, `hachure` → `'hachure'`, `zig_zag` → `'zigzag'`, `zig_zag_line` → `'zigzag-line'`, `crosshatch` → `'cross-hatch'`, `dashed` → `'dashed'`, `dots` → custom (not rough.js).

**Dot fill algorithm** (`drawDotsFill`):
- Custom jittered grid — does NOT use rough.js. Avoids alpha accumulation (each dot is a single `ctx.arc()` fill, no self-overlap).
- Positions are **frozen to the shape** — grid is relative to shape origin `(x, y)`, so dots move and scale with the shape (like an image texture).
- `gap = max(4, strokeWidth * 4)`, spacing = `gap * 1.1`.
- Radius = `strokeWidth * 0.55 ± 10%`. Jitter radius = `(spacing - 2*maxRadius) * 0.35` (ensures no overlap).
- Deterministic per-cell via `hash2d(seed, col, row)` → `mulberry32` PRNG. Same seed + same cell = same dot across all renders.
- Tuning knobs: spacing multiplier (1.1), jitter multiplier (0.35), radius base (0.55), radius variance (0.10). Modify these in `drawDotsFill()` to adjust density/randomness.

**⚠️ Alpha accumulation caveat in rough fills:** rough.js generates fills as individual SVG path elements. Canvas2D source-over blending means overlapping hachure/crosshatch lines accumulate alpha (intersections appear darker than non-crossing areas). This is a fundamental Canvas2D limitation. `disableMultiStrokeFill: true` reduces some overlap but doesn't eliminate self-intersecting patterns. The dots fill avoids this entirely by not using rough.js for the fill. **A potential fix** (not implemented): render fill paths at full opacity to an offscreen canvas, then blit with `globalAlpha`.

### Constraints system

Ratios: Horizontal (Y=0), Vertical (X=0), 1:1 (square), 3:2, Golden (φ=1.618). 

`constrainDelta(delta, cfg)` generates candidate deltas for each enabled ratio and picks the closest to the original delta. Horizontal and vertical are always active regardless of `enabled` setting. Ctrl/Meta inverts `constraintsEnabled`: `enabled = cfg.constraintsEnabled !== ctrlHeld`.

### Stroke data format

Stored as `{ shapestroke: { shape: Shape, style: StyleData } }`:

```ts
// Smooth style
style = {
  smooth: {
    stroke_width: number, stroke_color: Color, fill_color: Color,
    pressure_curve: 'const', line_style: LineStyle, line_cap: LineCap
  }
}

// Rough style
style = {
  rough: {
    stroke_width: number, stroke_color: Color, fill_color: Color,
    fill_style: FillStyle, hachure_angle: number, seed: number
  }
}
```

For smooth style, `pressure_curve` is hardcoded to `'const'` (shaper strokes are uniform width). Seed in rough style comes from `shaperPreviewSeed` (generated at pointerdown) so the preview and stored shape have identical dots/patterns.

### Color sync between Brush and Shaper

- Switching to shaper: copies `currentColor` from brushStore → both `smoothStrokeColor` and `roughStrokeColor` in shaperStore.
- Changing shaper stroke color in ShaperBar: syncs back to brushStore's `currentColor`.
- Fill color is independent (shaper-only, not synced).

### How to add a new shape builder

1. **Type**: Add shape interface to `types/rnote.ts` and union member to `Shape`.
2. **Builder**: Create class in `builders/ShaperBuilders.ts` implementing `ShaperBuilder`. If it emits multiple strokes, implement `buildAll()`. For two-phase builders, use `wantsCommit = false`.
3. **Wiring**: Add case to `startShaper()` switch in `CanvasStage.svelte`.
4. **Renderer**: Add `drawSmoothXxx()` and/or `drawRoughXxx()` in `ShapeStrokeRenderer.ts`. Wire into `renderShapeStroke()` and `renderShapeStrokeRough()`.
5. **Transform**: Add translate/scale/rotate cases in `transform.ts`. If affine-based, use `composeRotationAffine()`. If point-based, use `rotatePoint()`.
6. **Bounds**: Add bounds case in `strokeBounds()` and `shapeBounds()` in `strokes.ts` and `eraser.ts`.
7. **UI**: Add to `BUILDER_LABELS` in `shaperStore.ts` and the builder list in `ShaperBar.svelte`.

---

## 5. Rendering Pipeline

### Main pass (normal mode)
`renderDocument()` → clear → fill `#f6f5f4` → `drawBackground()` → `drawDocumentBorders()` → `renderStrokes()`.

### Brush-active mode (static cache)
Two offscreen canvases:
- `staticBgCanvas`: background pattern + document borders
- `staticStrokeCanvas`: all committed strokes (no selection overlays)

Main canvas composites each frame: clear → fill `#f6f5f4` → `staticBgCanvas` → [marker preview if applicable] → `staticStrokeCanvas` → [solid/textured preview] → [eraser preview].

Fast-path for constant-width brush: `ctx.stroke()` directly instead of contour fill.

### Stroke rendering (`renderStrokes`)
1. Cull strokes to viewport (50px margin).
2. Apply camera transform: `ctx.translate(-offset)`, `ctx.scale(zoom)`.
3. Iterate visible strokes (z-ordered) → dispatch to per-type renderer.
4. Draw selection overlay (dashed rect + handles) on top.

### Background (`drawBackground`)
1. Apply camera transform.
2. Solid fill color over entire document rect.
3. If `pattern !== 'none'` and `cameraZoom >= 0.15`: dispatch to pattern drawer.
4. Six patterns: none, lines (horizontal), grid (H+V), dots (grid of circles), isometric_grid (triangular), isometric_dots (staggered).
5. Dots draw at a **fixed 0.75 doc-unit radius** (Rust `DOTS_WIDTH = 1.5` diameter) — no
   zoom compensation, so the pattern scales with the document and never merges into a
   solid fill when zooming out. Iso grid tessellation matches Rust exactly (verticals
   every `colW/2` + two continuous ±1/√3 diagonal families, no horizontal lines).
6. **Web extension `pattern_width`** (optional `Background` field, default `1.0`):
   multiplies pattern line thickness (`lineW = pw/zoom`) and dot radius (`0.75 * pw`).
   Rust files lack the field → treated as `1.0`; set via ConfigPanel "Pattern Width"
   slider (0.25×–4×).

### Borders (`drawDocumentBorders`)
In document space: outer rect + page separators (every formatHeight/formatWidth) + origin crosshair at (0,0).

---

## 6. Document & File Formats

### File loading
`pako.ungzip()` → `JSON.parse()` → handle three format versions:
- **Wrapper format** (current): `{ rnotefile_wrapper: { version, data: { engine_snapshot } } }`
- **Flat format**: `{ engine_snapshot: { ... } }` (legacy)
- **Other formats**: fallback extraction

### Engine snapshot structure
```ts
{
  format: { width, height, orientation, show_borders, show_origin, border_color, layout },
  background: { color, pattern, pattern_size, pattern_color },
  stroke_components: Array<{ key: number, value: StrokeData | null }>,
  chrono_components: Array<ChronoComponent>
}
```

### Image extraction
`imageStore` holds all bitmap (base64 PNG/JPEG) and vector (SVG) data in a shared `Map`. Stroke components carry only short `_imgRef` stubs. This reduces live state memory by 50-90% and prevents deep-cloning image data in undo/redo.

### Performance optimizations
- **Smart history clone**: immutable image references shared across history entries.
- **Memoized getMergedStrokes**: cached by array identity + chrono identity.
- **Lazy array copy** in eraser: only creates new arrays on first modification.
- **Viewport-aware eraser**: skips strokes entirely outside visible viewport + 100px.
- **Static canvas cache**: background + strokes cached offscreen during brush draw.
- **Deferred stroke insertion**: brush strokes only inserted on pointerup, not during drag.
- **Rough SVG path cache**: LRU 300 entries, avoids per-frame rough.js regeneration.
- **Dot fill cache stability**: preview rounds coordinates to 0.5px for cache hits.
- **Constant-width fast path**: bypasses contour math for uniform-width brush strokes.

---

## 7. Key Differences from Original Rust App

| Feature | Original Rust | Web port |
|---------|--------------|----------|
| **Grid builder** | 3-phase: cell → click indicators → drag extents. Emits individual Line shapes. | 2-phase: first drag defines cell, cursor auto-expands grid, second click commits. Stored as single Grid shape with full fill support. |
| **Coord systems** | Emit individual Line strokes. Each axis separately selectable. | Same (multiple Line strokes per gesture). Preview shows all axes during drag. |
| **Rough rendering** | Uses Piet/Cairo with native compositing. | Uses rough.js + Canvas2D. Known alpha accumulation issue in fill patterns. |
| **Dot fill** | rough.js built-in dots. | Custom jittered grid algorithm — deterministic, stable during resize, avoids alpha issues. |
| **Arrow head** | Filled triangle arrowhead. | Angle-bracket `<` arms (two styled lines). |
| **Rotation** | Full nalgebra affine composition. | Same logic reimplemented — `composeRotationAffine()` for column-vector matrix multiplication. |
| **Constraints** | Snap to document grid + pattern grid. | Simple ratio snapping only (H/V/1:1/3:2/Golden). |
| **Pen pressure** | Platform-native via GDK. | `PointerEvent.pressure` (untested with stylus). |
| **Multi-stroke undo** | Per-stroke undo in shaping. | Single undo entry per gesture. |

---

## 8. Known Issues & Limitations

### Critical
- **Save (.rnote download) is broken**: `pako.gzip` vs `flate2` gzip compatibility (CRC32, ISIZE footer mismatch). The `rnotefile_wrapper` outer key was added but format issues remain unverified.
- **Large document loading crashes**: `JSON.parse` peak memory ~3× file size. Web Worker or streaming parser needed.

### Rendering
- **Alpha accumulation in rough fills**: overlapping hachure/crosshatch lines accumulate alpha at intersections. Canvas2D source-over compositing is additive per path. The dots fill (custom algorithm) doesn't have this issue. A potential fix: render fill paths at full opacity to an offscreen canvas, then blit with `globalAlpha`.
- **Rough rendering limited to rect/grid/line**: arrow, ellipse, beziers, polygons silently skipped in rough mode.
- **Smooth rendering limited to rect/grid/line/arrow**: ellipse, beziers, polygons not rendered in smooth mode.
- **Text stroke bounds**: uses hardcoded 200×40 or 100×20 fallback — not accurate for rendered text width.

### Interactivity
- **No rotation handle for single lines**: rotate handle position at right midpoint; for very narrow selections, it overlaps corner handles.
- **No tool history**: switching to brush/shaper and back to select doesn't restore previous selection.
- **No selection memory**: `toolStore` has no previous-tool concept.
- **No anti-aliasing controls**: Canvas2D defaults used everywhere.

### Data
- **Grid rotation**: works through affine matrix, but after rotation, the selection box AABB may be slightly off due to the `affineRectBounds` helper computing bounds from 4 corners (correct for rectangles, approximate for grids with direction signs).
- **Coord system stroke separation**: each axis is independently selectable. Rotating one axis doesn't rotate the others. Users may expect them to move as a group.
- **Eraser split mode clones via `structuredClone`**: doesn't use the smart image-aware cloner from history store, so for image strokes this is wasteful.

### UI
- **No numeric input for shaper sizes**: stroke width uses +/- buttons or slider; no direct text entry.
- **ShaperBar popovers lack proper focus management**: keyboard navigation incomplete.
- **No dark mode**: hardcoded `#f6f5f4` background color.

---

## 9. How To Run

### Dev server (recommended — runs permanently as a systemd user service)

The Vite dev server runs all the time as systemd user service `rnote-web-dev`
(binds `0.0.0.0:5173`), so **no manual start is needed**:

- Source edits hot-reload via Vite HMR (no restart).
- `vite.config.ts` changes auto-restart Vite itself.
- `package.json` / `package-lock.json` changes (e.g. `npm install`) auto-restart
  via `rnote-web-dev.path` → one-shot `rnote-web-dev-restart.service`.
- Survives reboots (user lingering enabled) and crashes (`Restart=always`).

```bash
journalctl --user -u rnote-web-dev -f    # live logs
systemctl --user status rnote-web-dev    # health
systemctl --user restart rnote-web-dev   # manual restart if ever needed
```

Reachable locally at `http://localhost:5173`, remotely over Tailscale at
`http://serverlocal:5173` or `http://100.122.163.25:5173` (allowedHosts covers
both). `web/start.sh` is redundant now.

### Manual / one-off

```bash
export PATH="$HOME/.nvm/versions/node/v22.22.3/bin:$PATH"
cd /home/adam/rnote/web
npm install && npm run dev
```

### Working method

After every implementation milestone (or risky WIP checkpoint), commit and push
to GitHub (`origin/main`) so work can be reverted/backtracked:
`git add -A && git commit -m "..." && git push`.

## 10. Bundle Size
~198 KB (gzipped ~64 KB)
