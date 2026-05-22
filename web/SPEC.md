# Rnote Web Client - SPEC

## 1. Concept & Vision

A **zero-server, client-side web application** that fetches `.rnote` files from any
CORS-accessible URL and renders them faithfully in the browser. Think "PDF viewer,
but for Rnote note-taking files."

**v1.0 — Document Viewer** ✅ COMPLETE
**v2.0 — Editor** (planned)
**v3.0 — Android Native App** (planned)

## 2. Version History

### ✅ v1.0 — Document Viewer (CURRENT)
Full read-only viewer. Load `.rnote` files via file picker or URL param, render
all content with pan/zoom navigation.

### 🔜 v2.0 — Editor
Stroke creation, selection, manipulation, save-back. Konva integration for
hit-testing and transform handles.

### 🔜 v3.0 — Android App
Capacitor WebView wrapper. Native filesystem, pen pressure, offline support.

## 3. User Stories

### v1.0 — Document Viewer (COMPLETE ✅)
- [x] Load `.rnote` files via file picker or `?file=` URL param
- [x] Gzip decompress + JSON parse (Rnote ≥0.14 and legacy ≤0.13 formats)
- [x] Mouse/touch pan + scroll zoom with per-layout clamping
- [x] All 4 document layouts: fixed_size, continuous_vertical, semi_infinite, infinite
- [x] Zoom-to-cursor with per-layout pivot
- [x] Background: solid color + 6 patterns (none/lines/grid/dots/isometric_grid/isometric_dots)
- [x] Document borders, page separators, origin indicator
- [x] Multi-page support with rows/columns controls
- [x] High-DPI canvas (devicePixelRatio) for sharp rendering
- [x] Config panel: layout, format, orientation, DPI, pattern, colors, rows/cols

- [x] **BrushStroke** — Smooth: variable-width + 6 pressure curves + round caps
- [x] **BrushStroke** — Textured: seeded Mulberry32 PRNG dots + 4 distributions
- [x] **BrushStroke** — Rough: rough.js hand-drawn sketchy paths
- [x] **ShapeStroke** — All 8 shapes (line, arrow, rect, ellipse, quadbez, cubbez, polyline, polygon)
- [x] **ShapeStroke** — Smooth: stroke/fill colors, line_style (dotted/dashed), line_cap
- [x] **ShapeStroke** — Rough: rough.js sketchy rendering
- [x] **TextStroke** — Font, size, weight, style, color, alignment, word wrap
- [x] **TextStroke** — Ranged attributes: underline, strikethrough
- [x] **BitmapImage** — Base64 RGBA → ImageBitmap, affine transform placement
- [x] **VectorImage** — SVG data → Blob → Image, affine transform placement

- [x] Z-order sorting (StrokeLayer priority + chronological counter)
- [x] Viewport culling (AABB intersection test)
- [x] Reactive Zustand vanilla stores (no React peer dep)
- [x] Error banner for load failures

### v2.0 — Editor (planned)
- [ ] Stroke selection via tap/click
- [ ] Selection handles (resize, rotate, move)
- [ ] Delete selected strokes
- [ ] Brush pen with pointer events + pressure
- [ ] Shape tool (line, rect, ellipse)
- [ ] Text tool with inline editing
- [ ] Eraser tool
- [ ] Undo / redo via history snapshots
- [ ] Save back to `.rnote` (EngineSnapshot → JSON → gzip)
- [ ] Konva layer for editable canvas
- [ ] Toolbar with pen/style/color pickers
- [ ] Layer management

### v3.0 — Android App (planned)
- [ ] Capacitor WebView wrapper
- [ ] Native filesystem for open/save
- [ ] Android MotionEvent → pen pressure
- [ ] Multi-touch gestures
- [ ] Offline support (service worker)
- [ ] Share intent for .rnote files

## 4. Visual Design

- **Background**: Solid color fill + pattern tile overlay (aligned to document origin)
- **Stroke colors**: sRGB `{r, g, b, a}` 0–1 floats, applied directly to Canvas2D
- **Smooth strokes**: Variable-width pen paths with pressure-based width + round caps
- **Textured strokes**: Seeded PRNG dots along path with configurable density/distribution
- **Rough strokes**: rough.js hand-drawn sketchy paths (seed-deterministic)
- **Text**: Canvas `fillText` with embedded font attributes + wrapping
- **Images**: Native `ImageBitmap`/`Image` with affine transform placement

## 5. Technical Constraints

- **No server** — everything runs in the browser
- **Files via `fetch()`** from any CORS-accessible URL, or file picker
- **Chrome, Firefox, Safari** desktop (v3.0 adds Android WebView)
- **Bundle**: ~158 KB gzipped (pako ~45 KB, rough.js ~31 KB)

## 6. File Format

### Top-level (Rnote ≥0.14)
```json
{
  "version": "0.14.2",
  "data": {
    "engine_snapshot": {
      "document": { "config": {...}, "x": 0, "y": 0, "width": ..., "height": ... },
      "camera": { "offset": [0,0], "size": [800,600], "zoom": 1.0 },
      "stroke_components": [{"value":null,"version":0},{"value":{...},"version":1},...],
      "chrono_components": [{"value":null,"version":0},{"value":{"t":5,"layer":{...}},"version":1},...],
      "chrono_counter": 663
    }
  }
}
```

### Key structures
- `stroke_components`: SlotMap array — `[i]` is stroke key `i`, `value: null` = deleted slot
- `chrono_components`: SecondaryMap — same indexing, `{t, layer}` per stroke
- `Transform.affine`: Flat 9-element array `[m11, m12, m13, m21, m22, m23, m31, m32, m33]`
- `Color`: `{r, g, b, a}` floats 0–1, sRGB
- All floats rounded to 3 dp

## 7. Dependencies

| Package | Purpose | Version |
|---|---|---|
| `pako` | Gzip decompress | v2.1 |
| `zustand` | State management (vanilla, no React) | v5 |
| `svelte` | UI components | v5 |
| `roughjs` | Sketchy shape/brush rendering | v4.6 |

## 8. Project Structure

```
web/
├── src/
│   ├── main.ts                  # Entry point
│   ├── types/
│   │   ├── rnote.ts             # Color, Transform, PenPath, Shape, Style, enums
│   │   └── engine.ts            # Document, Camera, EngineSnapshot, SlotMap, RnoteFile
│   ├── engine/
│   │   ├── camera.ts            # clampOffset, zoomCenter, viewport, formatSizePx
│   │   └── strokes.ts           # mergeAndSortStrokes, bounds, viewport culling
│   ├── store/
│   │   ├── documentStore.ts     # Load/parse/store, config CRUD, getMergedStrokes()
│   │   └── cameraStore.ts       # panBy, zoomTo, centerOnDocument, resizeTo
│   ├── renderers/
│   │   ├── Renderer.ts          # Orchestrator
│   │   ├── BackgroundRenderer.ts # 6 patterns, borders, origin indicator
│   │   ├── StrokeRenderer.ts    # Dispatch + camera transform + culling
│   │   ├── BrushStrokeRenderer.ts  # Smooth/Textured/Rough
│   │   ├── ShapeStrokeRenderer.ts  # 8 shapes, Smooth/Rough
│   │   ├── TextStrokeRenderer.ts   # Text + word wrap + decorations
│   │   ├── BitmapImageRenderer.ts  # Base64 → ImageBitmap
│   │   ├── VectorImageRenderer.ts  # SVG → Image
│   │   └── index.ts
│   ├── formats/rnote/
│   │   ├── decompress.ts        # pako.ungzip
│   │   └── parse.ts             # JSON.parse + version detection
│   ├── utils/
│   │   ├── color.ts             # Color → rgba/hex
│   │   └── geometry.ts          # Vec2, Aabb math
│   └── components/
│       ├── App.svelte            # Toolbar, file picker, ?file=, error banner
│       ├── CanvasStage.svelte    # High-DPI canvas, pan/zoom, store subscriptions
│       └── ConfigPanel.svelte    # Document settings sidebar
├── static/examples/              # Test .rnote files
└── {SPEC,CONTEXT,CODE_GUIDE,CAMERA}.md
```
