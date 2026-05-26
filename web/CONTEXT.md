# Rnote Web Client — v2.1a (Shaper)

## Current Status

| System | Status |
|---|---|
| File loader (gzip + JSON, ?file=, file picker) | ✅ |
| Camera (pan/zoom/center/clamp, 4 layouts) | ✅ |
| Background (6 patterns, borders, origin) | ✅ |
| High-DPI canvas | ✅ |
| Config panel | ✅ |
| All 5 stroke types rendered | ✅ |
| Z-order + viewport culling | ✅ |
| Hit-testing + 5 selection modes | ✅ |
| Translate/Resize/Rotate/Delete | ✅ |
| Undo/Redo (Ctrl+Z/Shift+Z, 100 entries) | ✅ |
| Eraser — Trash mode (whole stroke deletion) | ✅ |
| Eraser — Split mode (cut brush strokes) | ✅ |
| Eraser UI (toggles, width, presets) | ✅ |
| Eraser preview (red rect) | ✅ |
| **Brush pen** — 3 styles (Marker/Solid/Textured), 4 builders, pressure curves, alpha | ✅ |
| **Brush pen** — live preview, static canvas cache, constant-width fast path | ✅ |
| **Shaper pen** — Rectangle builder, smooth + rough fill, dot fill, rough cache | ✅ |
| **Shaper pen** — Line + Arrow builders, constraints, line styles | ✅ |
| **Shaper pen** — Smooth style rendering, dotted/dashed/solid, arrow head | ✅ |
| **Shaper pen** — UI (builder picker, style toggle, config popover, colors) | ✅ |
| **Shaper pen** — Brush color sync (two-way) | ✅ |
| Pressure input (PointerEvent.pressure, sensitivity config) | ✅ (untested) |
| Save (.rnote download) | ⚠️ Broken |
| Large document loading (100+ pages, many images) | ⚠️ Crashes |

## Known Issues

### 1. Save is broken (unverified)
The `rnotefile_wrapper` outer key was added to match the Rust `RnotefileWrapper` struct:
```json
{
  "rnotefile_wrapper": {
    "version": "0.14.2",
    "data": { "engine_snapshot": { ... } }
  }
}
```
Possible causes: pako.gzip vs flate2 gzip compatibility (CRC32, ISIZE footer mismatch), serde field name mismatch, version string format.

### 2. Large document loading crashes
Peak memory during JSON.parse (~3x file size). Potential fixes: Web Worker for parsing, streaming JSON, progressive stroke loading.

### 3. SVG hitbox mismatch
Some SVG files have bounds that don't match visible size. Data-dependent.

## Architecture

```
src/
├── types/
│   ├── rnote.ts              # Color, Transform, PenPath, Shape, Style, enums
│   └── engine.ts             # Document, Camera, EngineSnapshot, SlotMap, RnoteFile
├── engine/
│   ├── camera.ts             # clampOffset, zoomCenter, viewport, formatSizePx
│   ├── strokes.ts            # mergeAndSortStrokes, bounds, viewport culling
│   ├── hitTest.ts            # Screen→doc, top→bottom AABB point test + 8px expansion
│   ├── transform.ts          # translate/scale/rotate per stroke type
│   ├── eraser.ts             # eraserAabb, hittestPathSegments, trash, split
│   ├── constraints.ts        # constraint ratio snapping (H/V/1:1/3:2/Golden)
│   └── builders/
│       ├── common.ts         # PathBuilder, Element, PressureCurve
│       ├── SimpleBuilder.ts  # Line-to segment builder
│       ├── CurvedBuilder.ts  # Catmull-Rom → cubic bezier builder
│       ├── ModeledBuilder.ts # EMA smoothing + prediction builder
│       └── ShaperBuilders.ts # LineBuilder, ArrowBuilder (shape emitters)
├── store/
│   ├── documentStore.ts      # Load/parse, config CRUD, insertStroke, undo/redo, applyEraser
│   ├── cameraStore.ts        # panBy, zoomTo, centerOnDocument, resizeTo
│   ├── selectionStore.ts     # Selected keys, union bounds, selectionMode, preview
│   ├── historyStore.ts       # Undo/redo: smart clone, max 100 entries
│   ├── toolStore.ts          # Current tool: 'select' | 'eraser' | 'brush' | 'shaper'
│   ├── eraserStore.ts        # Eraser config: width (1-500, default 12), style enum
│   ├── brushStore.ts         # Brush config: style, builder, width, color, alpha, pressure
│   ├── shaperStore.ts        # Shaper config: builder, style, colors, constraints
│   └── imageStore.ts         # Shared registry for bitmap/vector image data
├── renderers/
│   ├── Renderer.ts           # Orchestrator: background→borders→strokes, opts for showSelection
│   ├── BackgroundRenderer.ts # 6 patterns + solid + borders + origin
│   ├── StrokeRenderer.ts     # Cull → camera transform → dispatch (brush/shape/text/image)
│   ├── BrushStrokeRenderer.ts  # Smooth (variable-width + constant fast-path), Textured, Rough
│   ├── ShapeStrokeRenderer.ts  # Line + Arrow rendering, line styles (dotted/dashed/solid)
│   ├── TextStrokeRenderer.ts   # Canvas text + word wrap + decorations
│   ├── BitmapImageRenderer.ts  # Async ImageBitmap cache + affine draw + imageStore lookup
│   ├── VectorImageRenderer.ts  # Async SVG Image cache + affine draw + imageStore lookup
│   └── SelectionRenderer.ts    # Dashed rect + handles + rotate node + lasso preview
├── formats/rnote/
│   ├── decompress.ts         # pako.ungzip
│   ├── parse.ts              # JSON.parse + handle flat/wrapper/legacy formats
│   └── save.ts               # reconstructImages → JSON → pako.gzip → verify → Blob download
├── utils/
│   ├── color.ts              # Color → rgba/hex
│   └── geometry.ts           # Vec2, Aabb math
└── components/
    ├── App.svelte             # Toolbar + tool-specific bars + keyboard shortcuts
    ├── CanvasStage.svelte     # High-DPI canvas, pan/zoom, all tool gestures + previews
    ├── ConfigPanel.svelte     # Document settings sidebar
    ├── EraserBar.svelte       # Eraser UI: style toggles, width input ±, preset buttons
    ├── BrushBar.svelte        # Brush UI: style toggle, config popover, width, color, alpha
    └── ShaperBar.svelte       # Shaper UI: builder picker, style toggle, config, width, colors
```

## Brush Pen — Detailed Design

### Brush Styles
- **Marker**: highlighter layer (drawn beneath other strokes). Uses SmoothOptions, default pressure_curve=const, width=12, alpha=0.5.
- **Solid**: normal layer (UserLayer 0). Uses SmoothOptions, default pressure_curve=const, width=2, line_cap=rounded.
- **Textured**: normal layer. Uses TexturedOptions with PRNG dot patterns, density/distribution config.

### Path Builders
- **Simple**: LineTo segments, direct point-to-point.
- **Curved**: Catmull-Rom interpolation → cubic Bezier segments. Preview produces smoothed cubic segments matching final output.
- **Modeled**: EMA smoothing (alpha=0.3) + velocity prediction (max 6 pts). Default builder.

### Drawing flow
1. Pointer down: record start, create builder, begin local path (NOT inserted into store yet)
2. Pointer move: add element to builder, push segments to local path, update preview stroke
3. Pointer up: finalize path, insert into store as {brushstroke: {path, style}}, record history

### Preview rendering
- Static canvas cache split into background + strokes layers
- Background + existing strokes cached offscreen, only rebuilt on doc/camera changes
- Live brush stroke drawn on top of cached layers
- Marker strokes: drawn beneath stroke cache, above background
- Constant-width strokes (const pressure curve, no real pressure): use fast Canvas2D stroke() path
- Variable-width strokes: use full fill-path renderer (contour + caps)

### Pressure system
- `PointerEvent.pressure` captured via onpointerdown/move/up
- Falls back to 1.0 for mouse input
- Configurable sensitivity (0.1-3.0), min/max range
- Toggleable enabled/disabled
- `brushHasPressure` flag disables fast-path when real pressure variation detected

### Performance optimizations for brush
- No store insertion during drag (only on mouseup)
- Static canvas cache (background + strokes) avoids full scene re-render per frame
- getMergedStrokes memoized by array identity + chrono identity
- Constant-width fast path uses simple stroke() calls

## Shaper Pen — Detailed Design

### Architecture overview

The shaper tool (`toolStore.current === 'shaper'`) lets users draw geometric shapes (line, arrow, rectangle, etc.) with two rendering styles: **smooth** (clean vector shapes) and **rough** (sketchy hand‑drawn look via rough.js). A single shape is stored as `{ shapestroke: { shape: Shape, style: Record<string, unknown> } }`.

Key files:
- `ShaperBuilders.ts` — per‑shape builder classes (move + build)
- `ShapeStrokeRenderer.ts` — all smooth & rough rendering + dot fill
- `shaperStore.ts` — config state (builder type, style, colors, constraints)
- `ShaperBar.svelte` — toolbar UI with builder picker, style toggle, config popover
- `CanvasStage.svelte` — gesture handling, preview, commit, seed management

### Shape types and coordinate systems

| Shape | Type | Coordinates |
|-------|------|-------------|
| Line | `{ line: { start, end } }` | Absolute [x,y] pairs |
| Arrow | `{ arrow: { start, tip } }` | Absolute [x,y] pairs |
| Rectangle | `{ rect: { cuboid: { half_extents }, transform: { affine } } }` | Center + half‑extents via 3×3 affine |

The Rectangle stores its center at `affine[6], affine[7]` and its half‑width/half‑height in `cuboid.half_extents[0], cuboid.half_extents[1]`. The affine is always identity for non‑rotated shapes: `[1, 0, 0, 0, 1, 0, cx, cy, 1]`.

### Shape build flow (CanvasStage.svelte)

```
pointerdown → startShaper(docPos, ctrlHeld)
  • snap initial position via constraints
  • create builder: new LineBuilder() | ArrowBuilder() | RectangleBuilder()
  • shaperPreviewSeed = random 32‑bit int (stable per shape)
  • shaperActive = true

pointermove → shaperBuilder.move(docPos, start, constraints)
  → shaperBuilder.build(start, current) → shaperShape (preview)
  → scheduleRedraw() draws preview on top

pointerup → shaperBuilder.build() → final shape
  → buildStyleData() → { smooth | rough } options (uses shaperPreviewSeed)
  → documentStore.insertStroke({ shapestroke: { shape, style } })
  → recordHistory()
  → reset shaper state
```

Preview seed (`shaperPreviewSeed`) is captured at pointerdown and reused in `buildStyleData()` so the stored shape has identical dots/hairstyle to the preview — no regeneration on release.

### ShaperBuilder interface

Every shape implements `ShaperBuilder` (`ShaperBuilders.ts`):

```ts
interface ShaperBuilder {
  move(current: Vec2, start: Vec2, constraints: ConstraintConfig): Vec2;
  build(start: Vec2, current: Vec2): Shape;
}
```

- `move()` applies constraint snapping (via `snapToConstraints()`) and returns the snapped position. Called every pointer‑move.
- `build()` produces the final `Shape` object. For Rectangle: computes center + half‑extents from the two drag points.

When adding a new shape, create a builder class implementing this interface, add a case to `startShaper()`, and wire the builder into `ShaperBar.svelte`.

### Constraints system

File: `engine/constraints.ts`. Ratios: Horizontal (Y=0), Vertical (X=0), 1:1 (square), 3:2, Golden (1.618). Snapping picks the nearest ratio‑satisfying delta. Ctrl/Meta inverts the `constraintsEnabled` toggle: `enabled = sc.constraintsEnabled !== ctrlHeld`.

### Smooth style rendering

**Top‑level dispatch** (`renderShapeStroke` in `ShapeStrokeRenderer.ts`):
- `'line'` → `drawLine()` — single line segment with lineCap/lineStyle
- `'arrow'` → `drawArrowHead()` — shaft + two angled arm lines
- `'rect'` → `drawSmoothRect()` — fillRect + strokeRect with lineStyle

**Line styles** (`getDashPattern`): solid (no dash), dotted ([0, w×3]), dashed_narrow ([w×2, w×1.5]), dashed_equidistant ([w×3, w×3]), dashed_wide ([w×6, w×3]). Applied via `ctx.setLineDash()`.

**Line caps**: `'straight'` → butt, `'rounded'` → round. For dotted style, lineCap is always round (so individual dots are rendered).

**Arrow head**: two arms forming `<` angle bracket at tip point. Arm length = `max(strokeWidth * 8, 24)`, arm angle = π/5.5 (~33°). Each arm uses the same `drawLine()` with the parent's lineStyle/lineCap.

### Rough style rendering

**Top‑level dispatch** (`renderShapeStrokeRough`):
- `'rect'` → `drawRoughRect()` — full rough.js integration
- `'line'` → `drawLine()` with solid style (lines/arrows have no rough option)

**`drawRoughRect()` flow** (the critical function):
1. Clip to rectangle bounds (`ctx.rect(x, y, w, h); ctx.clip()`)
2. Look up cache key (see below). If miss:
   - For `fillStyle === 'dots'`: generate rough.js rectangle with `stroke` only (no fill from rough.js — dots fill handled separately). `disableMultiStroke: true, disableMultiStrokeFill: true` prevents double‑stroke artifacts.
   - For other fill styles: generate rough.js rectangle with both `stroke` and `fill` options. Fill color includes alpha — **known limitation**: overlapping hachure/crosshatch lines accumulate alpha at intersections (Canvas2D source‑over compositing is additive per path).
3. Draw cached SVG paths: fills first, then dots fill (if applicable), then strokes last.
4. Stroke width compensated: `ctx.lineWidth = opts.strokeWidth * 1.8` to visually match smooth stroke thickness.

#### Rough SVG path cache

Goal: avoid re‑generating rough.js paths every frame (expensive). Cache key is a full‑precision string of all relevant parameters:

```
"{seed}|{x}|{y}|{w}|{h}|{fillStyle}|{hachureAngle}|{strokeWidth}|{strokeRGBA}|{fillRGBA}"
```

- Cache size: LRU with max 300 entries.
- During preview (drag): coordinates are rounded to nearest 0.5px (`Math.round(x * 2) / 2`) to increase cache hits and reduce jitter.
- During stored rendering: full precision coordinates used.

#### Rough fill styles

All fill styles (except dots) are delegated to rough.js, which generates hachure lines, zigzags, cross‑hatch, or dashed fills. The `roughFillStyle()` helper maps our `FillStyle` enum to rough.js fill names:

| Our style | rough.js style |
|-----------|---------------|
| `solid` | `solid` |
| `hachure` | `hachure` |
| `zig_zag` | `zigzag` |
| `zig_zag_line` | `zigzag-line` |
| `crosshatch` | `cross-hatch` |
| `dots` | N/A (custom) |
| `dashed` | `dashed` |

**⚠️ Alpha accumulation caveat**: rough.js generates fills as dozens of individual SVG path elements (hachure lines, cross‑hatch lines, etc.). Canvas2D `source‑over` compositing means overlapping paths accumulate alpha — crossing hachure lines appear darker than non‑crossing lines. `disableMultiStrokeFill: true` reduces some overlap but doesn't eliminate self‑intersecting fill patterns. This is a fundamental Canvas2D limitation. The `dots` fill bypasses rough.js entirely for this reason.

#### Dot fill (custom implementation)

The dots fill uses a **stable, deterministic, jittered grid** — it does NOT use rough.js. This ensures:
- No alpha accumulation (each dot is a single filled circle, no self‑overlap)
- Stable during resize (grid is anchored to global coordinates via seed hash)
- Dots render under the outline (drawn before stroke paths)

**Algorithm** (`drawDotsFill`):
1. Grid spacing: `gap = max(4, strokeWidth * 4)`, cell spacing = `gap * 1.1`.
2. Iterate over grid cells covering the rectangle.
3. Per cell: hash seed × cell coordinates via `hash2d()` → mulberry32 PRNG → deterministic random values.
4. Each dot: center = cell center + radial jitter (`jitterRadius = (spacing - 2*maxRadius) * 0.35`), radius = `baseRadius ± 10%` where `baseRadius = strokeWidth * 0.55`.
5. Draw `ctx.arc()` filled with `rgba(fillColor)` inside a `clip()` to rectangle bounds.

**Tuning knobs** (all in `drawDotsFill`):
- Density: change `spacing = gap * 1.1` — lower multiplier = denser
- Randomness: change `0.35` in jitterRadius formula — higher = wilder
- Size variation: change `0.1` in radiusJitter — higher = more varied
- Size: change `0.55` in baseRadius — higher = bigger dots

### Stroke data format

Stored as `{ shapestroke: { shape: Shape, style: StyleData } }`:

```ts
// Smooth style
style = {
  smooth: {
    stroke_width: number,        // 0.1–500
    stroke_color: Color,         // { r, g, b, a: 0–1 }
    fill_color: Color,
    pressure_curve: 'const',
    line_style: LineStyle,       // 'solid' | 'dotted' | 'dashed_*'
    line_cap: LineCap,           // 'straight' | 'rounded'
  }
}

// Rough style
style = {
  rough: {
    stroke_width: number,
    stroke_color: Color,
    fill_color: Color,
    fill_style: FillStyle,       // 'hachure' | 'crosshatch' | 'dots' | ...
    hachure_angle: number,       // degrees, default -41
    seed: number,                // same as shaperPreviewSeed
  }
}
```

### Color sync with brush

- Switching tool to `'shaper'`: copies `currentColor` from brushStore → `smoothStrokeColor` and `roughStrokeColor` in shaperStore.
- Changing shaper stroke color in ShaperBar: syncs back to brushStore's `currentColor`.
- Fill color is independent (shaper‑only).

### Default config (shaperStore.ts)

```
builderType: 'line'
style: 'smooth'
smoothStrokeWidth: 2, roughStrokeWidth: 3
strokeColor: black (#000, a=1), fillColor: white (a=0)
smoothLineStyle: 'solid', smoothLineCap: 'straight'
roughFillStyle: 'hachure', roughHachureAngle: -41
constraintsEnabled: false, oneToOne: true, threeToTwo: false, golden: false
```

### How to add a new shape

1. **Type**: Add shape interface to `types/rnote.ts` (e.g. `Ellipse { radii, transform }`) and union member to `Shape`.
2. **Builder**: Create class in `engine/builders/ShaperBuilders.ts` implementing `ShaperBuilder`. `build()` must produce a valid `Shape`.
3. **Builder wiring**: Add a case in `CanvasStage.svelte` → `startShaper()` switch statement.
4. **Renderer**: Add a `drawSmoothXxx()` or `drawRoughXxx()` function in `ShapeStrokeRenderer.ts`. Wire both into `renderShapeStroke()` and `renderShapeStrokeRough()` via `if ('ellipse' in shape)`.
5. **UI**: Add builder option to `ShaperBar.svelte` builders list. Add label to `BUILDER_LABELS` in `shaperStore.ts`.
6. **Stroke dispatch**: `StrokeRenderer.ts` already dispatches via `data.shapestroke` → `renderShapeStroke`/`renderShapeStrokeRough` — no changes needed.

### Important caveats

- **Alpha accumulation**: Overlapping rough.js fill paths (hachure/crosshatch) will show darker intersections due to Canvas2D source‑over blending. Not fixable without rendering fills to an offscreen canvas first, stripping alpha, then blitting with globalAlpha.
- **Rough cache precision**: Preview uses 0.5px rounding for cache stability; stored render uses full precision. Ensure same seed is used in both paths.
- **Dots render before outline**: `drawDotsFill()` is called between fill paths and stroke paths to keep dots under the outline.
- **Stroke width compensation**: Rough outline uses `strokeWidth * 1.8` to visually match smooth outlines. Adjust if changing rough.js roughness/bowing.
- **Z‑order**: Shaper strokes are drawn in the same pass as all other strokes via `StrokeRenderer.ts`. No special layer handling needed.
- **Undo/redo**: `documentStore.getState().recordHistory()` is called before `insertStroke()`. The inserted shape is captured in the undo stack.
- **Preview clipping**: Shaper preview is drawn in the `!brushActive` code path of `draw()`, after `renderDocument()`, with `ctx.save()` + camera transform + `ctx.restore()`. Shape previews are NOT drawn through the brush static‑cache system.

## Performance Optimizations (implemented)

### Smart history clone
`historyStore.ts` uses a custom cloner that shares immutable image references across history entries. Image data (base64, SVG) is never deep-cloned.

### Image extraction
`imageStore.ts` holds all bitmap/vector data in a shared Map. `stroke_components` entries carry only short `_imgRef` stubs. Reduces live state memory by 50-90%.

### Cached getMergedStrokes
Memoized by array identity + chrono identity. Skips full O(n) bounds recomputation when arrays haven't changed.

### Lazy array copy in eraser
Only creates new arrays on first modification. No copy overhead when erasing over empty space.

### Viewport-aware eraser
Skips strokes whose bounds don't intersect visible viewport + 100px margin.

### Static canvas cache (brush drawing)
Background cached in one offscreen canvas, strokes in another. During brush drawing, main canvas composites bg → [marker preview] → strokes → [solid preview]. Rebuilt only on doc/camera/resize changes.

### Deferred stroke insertion (brush)
Strokes only inserted on pointer up, not during drag. Eliminates per-frame bounds recomputation.

## How To Run

```bash
export PATH="$HOME/.nvm/versions/node/v22.22.3/bin:$PATH"
cd /home/adam/rnote/web
npm install && npm run dev
```

## Bundle
~198 KB (gzipped ~64 KB)
