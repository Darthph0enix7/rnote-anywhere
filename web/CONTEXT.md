# Rnote Web Client - Project Context

**Single source of truth.** Read this first when starting a new session.

## What Is This Project?

A **client-side web viewer** for `.rnote` note-taking files. No server needed.
Decompresses gzip'd JSON, parses the Rnote engine snapshot, and renders
all strokes/backgrounds on an HTML5 canvas.

**Future path**: Viewer → Editor (Phase 2) → Android native app (Phase 3).

## Where Is This Project?

```
/home/adam/rnote/web/     ← you are here
/home/adam/rnote/         ← upstream Rnote Rust source (reference for formats)
/home/adam/rnote/docs/    ← schema reference and architecture docs
```

## Current Status — Phase 0 + 1 COMPLETE

Full file loader + viewer with all stroke types rendered.

### Feature Matrix

| Feature | Status |
|---|---|
| File loader (gzip + JSON, URL param, file picker) | ✅ |
| Camera (pan/zoom/center/clamp, 4 layouts) | ✅ |
| Background (6 patterns, doc borders, origin indicator) | ✅ |
| Config panel (layout, format, DPI, pattern, colors, pages) | ✅ |
| BrushStroke — Smooth (variable-width + pressure + round caps) | ✅ |
| BrushStroke — Textured (seeded PRNG dots, 4 distributions) | ✅ |
| BrushStroke — Rough (smooth fallback) | ✅ |
| ShapeStroke (all 8 shapes, all 3 styles) | ✅ |
| TextStroke (font, wrap, alignment, ranged decorations) | ✅ |
| BitmapImage (base64 → ImageBitmap, affine) | ✅ |
| VectorImage | ⬜ |
| Z-order + viewport culling | ✅ |

### Architecture

```
src/
├── types/rnote.ts + engine.ts     # TypeScript types matching JSON schema
├── engine/camera.ts + strokes.ts  # Camera math + stroke merge/sort/cull/bounds
├── store/documentStore + cameraStore  # Zustand vanilla stores
├── renderers/
│   ├── Renderer.ts                # Orchestrator
│   ├── BackgroundRenderer.ts      # Patterns + borders
│   ├── StrokeRenderer.ts          # Dispatch + culling + camera transform
│   ├── BrushStrokeRenderer.ts     # Smooth/Textured/Rough
│   ├── ShapeStrokeRenderer.ts     # 8 shapes
│   ├── TextStrokeRenderer.ts      # Canvas text
│   └── BitmapImageRenderer.ts     # Base64 images
├── formats/rnote/                 # decompress + parse
├── components/                    # App.svelte, CanvasStage.svelte, ConfigPanel.svelte
└── utils/                         # color.ts, geometry.ts
```

### Rendering Pipeline

```
CanvasStage.draw() @ ~60fps
  → renderDocument(ctx, doc, offset, zoom, cw, ch)
      1. Clear canvas + chrome fill
      2. BackgroundRenderer — pattern + solid fill
      3. BackgroundRenderer — borders + separators + origin
      4. StrokeRenderer
           a. getMergedStrokes() — merge stroke+chrono, sort, compute bounds
           b. filterVisibleStrokes() — AABB intersection with viewport
           c. ctx.translate(-offset).scale(zoom)
           d. Dispatch each visible stroke to per-type renderer
```

## Key Design Decisions

- **Zustand vanilla** (`createStore`) — no React peer dep
- **Canvas2D direct draw** — no createPattern artifacts
- **Per-layout clamping** matches Rust `Camera::surface_mins_maxs()` + `set_offset()`
- **DPI is metadata only** — no visual effect on pixel dimensions
- **Stroke widths in document space** — zoom-invariant
- **Textured PRNG**: Mulberry32 (fast, deterministic per-file seed)
- **ImageBitmaps cached lazily** — decoded once, drawn from cache

## How To Run

```bash
export PATH="$HOME/.nvm/versions/node/v22.22.3/bin:$PATH"
cd /home/adam/rnote/web
npm install && npm run dev
```

**Test**: `http://serverlocal:5173/?file=/examples/example.rnote`

## Known Limitations

- VectorImage not rendered
- Rough style uses smooth fallback (rough.js not integrated)
- Textured brush may lag with many very large strokes (per-dot draw calls)
- Canvas resolution is 1× (no devicePixelRatio scaling)
- No undo/redo, no editing, no save-back

## Future Phases

### Phase 2 — Editor
- Konva layer for hit-testing and transform handles
- Brush/Shaper/Eraser/Selector pens (match Rust `Pen` enum)
- Real-time stroke creation on canvas
- Selection + manipulation (move, resize, delete)
- Undo/redo via history snapshots
- Save-back to `.rnote` (JSON → gzip)

### Phase 3 — Android Native App
- Capacitor / WebView wrapper
- Native filesystem for open/save
- Pen pressure via Android MotionEvent
- Offline support (service worker)

## Upstream Reference (Rust)

| What | Where |
|---|---|
| Stroke types | `crates/rnote-engine/src/strokes/` |
| Style options | `crates/rnote-compose/src/style/` |
| Shape types | `crates/rnote-compose/src/shapes/` |
| Pen path | `crates/rnote-compose/src/penpath/` |
| Camera + clamping | `crates/rnote-engine/src/camera.rs` |
| Textured compose | `crates/rnote-compose/src/style/textured/mod.rs` |
| Smooth compose | `crates/rnote-compose/src/style/smooth/mod.rs` |
| File format | `crates/rnote-engine/src/fileformats/` |
| Schema reference | `docs/schema-reference.md` |
