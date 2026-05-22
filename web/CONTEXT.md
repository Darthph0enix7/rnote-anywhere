# Rnote Web Client — v1.0 Document Viewer

**Single source of truth. Read first when starting a new session.**

## What Is This?
A **client-side web viewer** for `.rnote` files. Load, decompress, parse, render — all in the browser. No server needed.

**v1.0** = Read-only viewer ✅
**v2.0** = Editor (planned)
**v3.0** = Android native app (planned)

## Where?
```
/home/adam/rnote/web/     ← web viewer
/home/adam/rnote/         ← upstream Rust source (format reference)
/home/adam/rnote/docs/    ← schema reference docs
```

## Feature Matrix (v1.0)

| Feature | ✅ |
|---|---|
| File loader (gzip + JSON, ?file=, file picker) | ✅ |
| Camera (pan/zoom/center/clamp, 4 layouts) | ✅ |
| Background (6 patterns, borders, origin) | ✅ |
| High-DPI canvas (devicePixelRatio) | ✅ |
| Config panel (layout, format, DPI, pattern, colors, pages) | ✅ |
| BrushStroke — Smooth (variable-width, 6 pressure curves, round caps) | ✅ |
| BrushStroke — Textured (seeded PRNG dots, 4 distributions) | ✅ |
| BrushStroke — Rough (rough.js sketchy paths) | ✅ |
| ShapeStroke — Smooth (8 shapes, stroke/fill, line style/cap) | ✅ |
| ShapeStroke — Rough (rough.js sketchy) | ✅ |
| TextStroke (font, wrap, alignment, underline/strikethrough) | ✅ |
| BitmapImage (base64 → ImageBitmap, affine) | ✅ |
| VectorImage (SVG → Image, affine) | ✅ |
| Z-order + viewport culling | ✅ |
| Error handling (banner on load failure) | ✅ |

## Architecture

```
src/
├── types/rnote.ts + engine.ts     # TS types matching JSON schema
├── engine/camera.ts + strokes.ts  # Math: camera, bounds, sort, cull
├── store/documentStore + cameraStore  # Zustand vanilla
├── renderers/
│   ├── Renderer.ts            # Chrome fill → background → borders → strokes
│   ├── BackgroundRenderer.ts  # 6 patterns + borders + origin
│   ├── StrokeRenderer.ts      # Dispatch + camera transform + culling
│   ├── BrushStrokeRenderer.ts # Smooth (variable-width+pressure+caps), Textured (PRNG), Rough (rough.js)
│   ├── ShapeStrokeRenderer.ts # 8 shapes, Smooth (Canvas2D), Rough (rough.js)
│   ├── TextStrokeRenderer.ts  # Canvas text + word wrap + decorations
│   ├── BitmapImageRenderer.ts # Base64 → ImageBitmap (async cached)
│   └── VectorImageRenderer.ts # SVG → Image (async cached)
├── formats/rnote/             # decompress + parse
├── components/                # App.svelte, CanvasStage.svelte, ConfigPanel.svelte
└── utils/                     # color.ts, geometry.ts
```

## Rendering Pipeline

```
CanvasStage.draw() @ 60fps
  → ctx.scale(dpr, dpr)                 ← high-DPI
  → renderDocument(ctx, doc, offset, zoom, cssW, cssH)
      1. clearRect + chrome fill
      2. BackgroundRenderer: solid + pattern (draw directly in doc space)
      3. BackgroundRenderer: borders + page separators + origin
      4. StrokeRenderer:
           a. getMergedStrokes() — sort by (layer, t), compute AABB
           b. filterVisibleStrokes() — AABB ↔ viewport intersection
           c. ctx.translate(-offset).scale(zoom)
           d. Per visible stroke → renderBrush/Shape/Text/Bitmap/Vector
```

## Key Design Decisions

- **Zustand vanilla** (`createStore`) — no React peer dep
- **Canvas2D direct draw** — no external rendering libs (except rough.js for sketchy)
- **Per-layout clamping** matches Rust `Camera::surface_mins_maxs()` + `set_offset()`
- **DPI is metadata only** — no visual effect
- **High-DPI via ctx.scale(dpr, dpr)** — background uses `translate+scale` not `setTransform` to preserve DPR
- **Stroke widths in document space** — zoom-invariant
- **Images lazy-cached async** — decoded once, drawn from cache each frame
- **Caches cleared on document load/reset** — BitmapImage, VectorImage

## How To Run

```bash
export PATH="$HOME/.nvm/versions/node/v22.22.3/bin:$PATH"
cd /home/adam/rnote/web
npm install && npm run dev
```

**Test**: `http://serverlocal:5173/?file=/examples/example.rnote`
**Or**: Click "Open .rnote" → select any `.rnote` file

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
