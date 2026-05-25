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

### Shape Builders (13 total, 2 implemented)
Implemented:
- **Line**: 2-point, constrained. Emits `{line: {start, end}}`.
- **Arrow**: 2-point, constrained. Emits `{arrow: {start, tip}}`. Arrow head = two styled arms forming angle bracket.

Planned:
- Rectangle, Ellipse, QuadBez, CubBez, Polyline, Polygon, Grid, CoordSystem2D, CoordSystem3D, QuadrantCoordSystem2D, FociEllipse

### Shaper Styles
- **Smooth**: standard stroke + optional fill using SmoothOptions
  - Line cap: straight (butt) / rounded
  - Line style: solid / dotted / dashed_narrow / dashed_equidistant / dashed_wide
- **Rough**: sketchy rendering using rough.js (not yet implemented in web)

### Constraints system
Ratios: Horizontal (X only), Vertical (Y only), 1:1 (squares), 3:2, Golden (1.618).
- When enabled: position snaps to nearest ratio-satisfying point
- When disabled: free placement
- **Ctrl/Meta inverts** the enabled state while held
- Default: constraints disabled

### Arrow head rendering
- Two styled lines forming `<` angle bracket at the tip
- Same line style (dotted/dashed/solid) as the shaft
- Arm length: `max(strokeWidth * 8, 24)` — enough for 4+ dots on dotted style
- Arm angle: ~33° from shaft direction
- Shaft goes to tip, arms drawn on top (zero gap)

### Drawing flow
1. Pointer down: record start position, create builder, snap initial position
2. Pointer move: constrain current position (with Ctrl toggle), update shape preview
3. Pointer up: finalize shape, build style data, insert as {shapestroke: {shape, style}}, record history

### Color sync
- Switching to shaper tool: copies brush's current stroke color to shaper's stroke color
- Changing shaper stroke color/alpha: syncs back to brush's current color
- Fill color is independent (shaper-only)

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
