# Rnote Web Client - SPEC

## 1. Concept & Vision

A **zero-server, client-side web application** that fetches `.rnote` files from any
CORS-accessible URL and renders them faithfully in the browser. Think "PDF viewer,
but for Rnote note-taking files."

**Endgame**: The viewer becomes a **full editor**, packaged as both a web app and an
Android native application (via WebView or Capacitor). The Android app should feel
indistinguishable from the Rnote desktop experience — pen/touch input, stroke
creation, selection, and save-back to `.rnote` files.

## 2. Phases

### ✅ Phase 0 — Core Infrastructure (COMPLETE)
Canvas, camera, background rendering, config panel, file loader.

### ✅ Phase 1 — Stroke Rendering (COMPLETE)
All 5 stroke types rendered on Canvas2D. File loader, z-order, viewport culling.

### 🔜 Phase 2 — Editor
Stroke creation, selection, manipulation, and save-back. This is where we
transition from a viewer to an editor.

### 🔜 Phase 3 — Android Native App
Package the web app as an Android APK. Native pen/touch input. Offline `.rnote`
file management. File-system integration.

## 3. User Stories

### Phase 0 - Core Infrastructure (COMPLETE ✅)
- [x] Canvas stage with mouse/touch pan and scroll zoom
- [x] Camera math (doc↔screen transforms, per-layout clamping)
- [x] Background renders correctly (color + all 6 patterns)
- [x] Document borders, page separations, origin indicator
- [x] All 4 document layouts: fixed_size, continuous_vertical, semi_infinite, infinite
- [x] Per-layout navigation matching Rnote's Camera model
- [x] Multi-page support with rows/columns controls
- [x] Zoom-to-cursor with per-layout pivot
- [x] DPI metadata (no visual change)
- [x] Config panel with all document settings
- [x] Reactive Zustand vanilla stores (no React peer dep)
- [x] File loader: gzip decompress, JSON parse, URL param, file picker

### Phase 1 - Stroke Rendering (COMPLETE ✅)
- [x] File picker + URL param (`?file=`) support
- [x] BrushStroke (Smooth style: variable-width + pressure curves + round caps)
- [x] BrushStroke (Textured style: seeded PRNG dots, all 4 distributions)
- [x] BrushStroke (Rough style: smooth fallback)
- [x] ShapeStroke (all 8 shapes: line, arrow, rect, ellipse, quadbez, cubbez, polyline, polygon)
- [x] ShapeStroke (Smooth style: stroke_width, stroke_color, fill_color, line_style, line_cap)
- [x] TextStroke (font_family, font_size, font_weight, font_style, color, alignment, max_width)
- [x] TextStroke (ranged text attributes: underline, strikethrough)
- [x] BitmapImage (base64 RGBA → ImageBitmap, affine transform placement)
- [x] Z-order sorting (layer priority + chronological counter)
- [x] Viewport culling (AABB intersection test)

### Phase 2 - Editor (planned)
- [ ] Stroke selection: tap/click to pick topmost stroke
- [ ] Hit-testing via `in` operator or bounding-box check
- [ ] Selection handles: resize, rotate, move
- [ ] Delete selected strokes
- [ ] Brush pen: freehand drawing with pressure (pointer events)
- [ ] Shape tool: draw lines, rectangles, ellipses
- [ ] Text tool: click to place text, inline editing
- [ ] Eraser tool: delete strokes under cursor
- [ ] Undo / redo
- [ ] Save back to `.rnote` (gzip JSON serialized)
- [ ] Toolbar with pen/style picker
- [ ] Layer management (user layers)
- [ ] Konva integration for editable canvas (hit regions, transforms, events)

### Phase 3 - Android Native App (planned)
- [ ] Capacitor / WebView wrapper around the web app
- [ ] Native filesystem access for open/save
- [ ] Pen pressure via Android MotionEvent
- [ ] Multi-touch gestures (two-finger pan, pinch zoom)
- [ ] Offline .rnote file management
- [ ] Background service for auto-save
- [ ] Share intent integration (open .rnote from other apps)

## 4. Visual Design

- **Background**: Document background color fills the viewport, pattern tiles overlay it
- **Stroke colors**: Faithful to stored sRGB values (parsed from `{r, g, b, a}` floats 0-1)
- **Smooth strokes**: Variable-width pen paths with pressure-based width, round caps
- **Textured strokes**: Dotted patterns along the pen path using seeded Mulberry32 PRNG
- **Rough shapes**: rough.js integration (Phase 2)
- **Text**: Canvas text rendering matching embedded font_family, font_size, font_weight, font_style

## 5. Scope Boundaries

### In Scope (Phase 1 ✅)
- [x] Decompress `.rnote` gzip JSON (pako)
- [x] Parse all stroke types from EngineSnapshot
- [x] Render all strokes at correct z-order → dispatch to per-type renderer
- [x] Pan + zoom camera
- [x] Background patterns (all 6 variants)
- [x] Smooth style: BrushStroke + ShapeStroke
- [x] Textured style: BrushStroke
- [x] Rough style: BrushStroke + ShapeStroke (smooth fallback)
- [x] TextStroke rendering (base + ranged attributes)
- [x] BitmapImage rendering (base64 → ImageBitmap)
- [x] Viewport culling

### Out of Scope (Phase 1)
- VectorImage rendering (deferred to Phase 2)
- Rough.js integration (deferred to Phase 2)
- Stroke editing / creation / deletion
- Saving files
- XOPP / PDF import
- Pen pressure input for new strokes

## 6. Technical Constraints

- **No server-side processing** — everything runs in the browser
- **Files loaded via `fetch()`** from any CORS-accessible URL
- **Must work** in Chrome, Firefox, Safari (desktop) — Phase 3 adds Android WebView
- **Current bundle**: ~126 KB gzipped (pako ~45 KB of that)

## 7. File Format Reference

The `.rnote` file is gzip-compressed JSON. Top-level wrapper (Rnote ≥0.14):

```json
{
  "version": "0.14.2",
  "data": {
    "engine_snapshot": {
      "document": { "config": { "format": {...}, "background": {...}, "layout": "..." }, "x": 0, "y": 0, "width": ..., "height": ... },
      "camera": { "offset": [0, 0], "size": [800, 600], "zoom": 1.0 },
      "stroke_components": [ { "value": null, "version": 0 }, { "value": {"brushstroke": {...}}, "version": 1 }, ... ],
      "chrono_components": [ { "value": null, "version": 0 }, { "value": {"t": 5, "layer": {"user_layer":0}}, "version": 1 }, ... ],
      "chrono_counter": 663
    }
  }
}
```

Key structures:
- `stroke_components`: SlotMap array — `[i]` is stroke key `i`, `value: null` = deleted slot
- `chrono_components`: SecondaryMap array — same indexing, contains `{t, layer}` per stroke
- `Transform.affine`: Flat 9-element array `[m11, m12, m13, m21, m22, m23, m31, m32, m33]`
- `Color`: `{r, g, b, a}` floats 0–1, sRGB space
- All floats rounded to 3 decimal places

See `../docs/schema-reference.md` for the complete schema.

## 8. Dependencies

| Package | Purpose | When |
|---|---|---|
| `pako` | Gzip decompression | Phase 0+ |
| `zustand` | State management (document + camera) | Phase 0+ |
| `svelte` | UI component framework | Phase 0+ |
| `roughjs` | Rough/sketchy shape rendering | Phase 2 |
| `konva` | Canvas hit-testing + transform handles | Phase 2 |

## 9. Project Structure

```
web/
├── src/
│   ├── main.ts                  # Entry point, mounts Svelte app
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
│   │   ├── Renderer.ts          # Orchestrator: clear → background → borders → strokes
│   │   ├── BackgroundRenderer.ts # 6 patterns, doc borders, origin indicator
│   │   ├── StrokeRenderer.ts    # Stroke dispatch + camera transform + culling
│   │   ├── BrushStrokeRenderer.ts  # Smooth/Textured/Rough, Mulberry32 PRNG
│   │   ├── ShapeStrokeRenderer.ts  # All 8 shapes with Smooth/Rough/Textured
│   │   ├── TextStrokeRenderer.ts   # Rich text: wrap, alignment, decorations
│   │   ├── BitmapImageRenderer.ts  # base64 → ImageBitmap, affine draw
│   │   └── index.ts
│   ├── formats/rnote/
│   │   ├── decompress.ts        # pako.ungzip wrapper
│   │   └── parse.ts             # JSON.parse, version detection (legacy + ≥0.14)
│   ├── utils/
│   │   ├── color.ts             # Color → CSS rgba/hex
│   │   └── geometry.ts          # Vec2, Aabb helpers
│   └── components/
│       ├── App.svelte            # Toolbar, file picker, ?file=, error banner
│       ├── CanvasStage.svelte    # HTML5 canvas with mouse/touch pan + zoom
│       └── ConfigPanel.svelte    # Document settings sidebar
├── static/examples/              # Test .rnote files
├── docs/                          # Upstream rnote docs reference
└── {SPEC,CONTEXT,CODE_GUIDE,CAMERA,ARCHITECTURE}.md
```

## 10. Known Issues / Future Work

| Issue | Priority | Phase |
|---|---|---|
| VectorImage not rendered | Low | 2 |
| Rough.js not integrated (smooth fallback) | Medium | 2 |
| Textured brush performance with large strokes | Medium | 2/3 |
| No undo/redo | High | 2 |
| No save-back | High | 2 |
| TextStroke attributes (underline/strikethrough) approximate | Low | 2 |
| Isometric patterns simplified vs Rust | Low | — |
| Canvas resolution fixed (1×, no devicePixelRatio) | Medium | 3 |
