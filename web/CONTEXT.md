# Rnote Web Client — v1.1

## What It Does
Loads `.rnote` files, renders all strokes/backgrounds, allows selection + manipulation of strokes.

## Current Status

| Feature | Status | Notes |
|---|---|---|
| File loader (gzip+JSON, ?file=, file picker) | ✅ | |
| Camera (pan/zoom/center/clamp, 4 layouts) | ✅ | Matches Rust camera model |
| Background (6 patterns, borders, origin) | ✅ | |
| High-DPI canvas (devicePixelRatio) | ✅ | CSS-pixel math, compose not replace |
| Config panel (layout, format, DPI, pattern, colors, pages) | ✅ | |
| BrushStroke — Smooth | ✅ | Variable-width, 6 pressure curves, round caps |
| BrushStroke — Textured | ✅ | Mulberry32 PRNG dots, 4 distributions |
| BrushStroke — Rough | ✅ | rough.js sketchy paths |
| ShapeStroke (8 shapes, Smooth/Rough) | ✅ | |
| TextStroke (font, wrap, alignment, decorations) | ✅ | |
| BitmapImage (base64→ImageBitmap, affine) | ✅ | Async cached |
| VectorImage (SVG→Image, affine) | ✅ | Async cached, intrinsic_size fallback |
| Z-order + viewport culling | ✅ | 50px margin prevents edge flicker |

**Selection & Manipulation (v1.1):**

| Feature | Status | Notes |
|---|---|---|
| Hit-testing (click to select) | ✅ | 8px min click radius |
| Selection rect + corner handles + rotate handle | ✅ | Zoom-invariant sizing |
| Adaptive cursor (crosshair/grab/move/resize) | ✅ | Screen-space handle detection |
| 5 selection modes (View, Single, Rect, Lasso, Intersect) | ✅ | Shift=merge |
| Translate (drag inside bounds) | ✅ | |
| Resize (drag corner handle) | ✅ | Shift locks ratio, math bounds during drag, strokes at mouseup |
| Rotate (drag rotate handle) | ✅ | Mathematical bounds update during drag |
| Delete (Del/Backspace) | ✅ | |
| Multi-select (Shift+click, lasso/rect modes) | ✅ | |

## Architecture

```
src/
├── types/
│   ├── rnote.ts          # Color, Transform, PenPath, Shape, Style, enums
│   └── engine.ts         # Document, Camera, EngineSnapshot, SlotMap, RnoteFile
├── engine/
│   ├── camera.ts         # clampOffset, zoomCenter, viewport, formatSizePx
│   ├── strokes.ts        # mergeAndSortStrokes, bounds, viewport culling
│   ├── hitTest.ts        # Screen→doc, top→bottom AABB point test + stroke-width expansion
│   └── transform.ts      # translate/scale/rotate per stroke type (brush, shape, text, image)
├── store/
│   ├── documentStore.ts  # Load/parse/store, config CRUD, transform/remove strokes
│   ├── cameraStore.ts    # panBy, zoomTo, centerOnDocument, resizeTo
│   └── selectionStore.ts # Selected keys, union bounds, selectionMode, preview points
├── renderers/
│   ├── Renderer.ts           # Orchestrator: chrome→background→borders→strokes
│   ├── BackgroundRenderer.ts # 6 patterns + solid fill + borders + origin
│   ├── StrokeRenderer.ts     # Cull→camera transform→dispatch per-type + selection visual
│   ├── BrushStrokeRenderer.ts  # Smooth/Textured/Rough (rough.js)
│   ├── ShapeStrokeRenderer.ts  # 8 shapes, Smooth (Canvas2D), Rough (rough.js)
│   ├── TextStrokeRenderer.ts   # Canvas text + word wrap + decorations
│   ├── BitmapImageRenderer.ts  # Async cached ImageBitmap + affine draw
│   ├── VectorImageRenderer.ts  # Async cached SVG Image + affine draw
│   └── SelectionRenderer.ts    # Dashed rect + 4 handles + rotate node + lasso preview
├── formats/rnote/
│   ├── decompress.ts      # pako.ungzip
│   └── parse.ts           # JSON.parse + version detection
├── utils/
│   ├── color.ts           # Color → rgba/hex
│   └── geometry.ts        # Vec2, Aabb math
└── components/
    ├── App.svelte          # Toolbar, file picker, ?file=, error banner, selection mode bar
    ├── CanvasStage.svelte  # High-DPI canvas, pan/zoom/manipulation/selection gestures
    └── ConfigPanel.svelte  # Document settings sidebar
```

## Rendering Pipeline

```
CanvasStage.draw() @ 60fps
  → ctx.scale(dpr, dpr)
  → renderDocument(ctx, doc, offset, zoom, cssW, cssH)
      1. clearRect + chrome fill
      2. BackgroundRenderer — solid + pattern (translate+scale, compose not replace)
      3. BackgroundRenderer — borders + page separators + origin
      4. StrokeRenderer
          a. getMergedStrokes() — sort by (layer,t), compute AABBs
          b. filterVisibleStrokes() — AABB↔viewport with 50px margin
          c. ctx.translate(-offset).scale(zoom)
          d. drawLassoPreview() if selecting
          e. Per visible stroke — renderBrush/Shape/Text/Bitmap/Vector
          f. drawSelection() — rect + handles + hit-area indicator
```

## Selection System Architecture

### Stores
- `selectionStore.selectedKeys: Set<number>` — which strokes are selected
- `selectionStore.bounds: Aabb | null` — union of all selected stroke AABBs (geometric, no width expansion)
- `selectionStore.selectionMode` — `'none' | 'single' | 'rectangle' | 'polygon' | 'intersectingpath'`
- `selectionStore.previewPoints` — lasso/rect preview during drag

### Hit-testing
- `canvasScreenPos()` → CSS pixels
- `screenToDoc()` → document space via camera
- Iterate strokes top→bottom z-order
- Check `aabbContainsPoint` expanded by `max(strokeWidth*0.5, 8px)`
- Return first (topmost) hit

### Manipulation (translate/resize/rotate)
1. **mousedown**: `hitTestHandle()` in doc-space → detect corner/rotate handle or bounds interior
2. **mousemove (translate)**: per-frame delta applied to strokes via `documentStore.translateStrokes()`, bounds recomputed
3. **mousemove (resize)**: `absScale = (startExt + delta) / startExt`, `relScale = absScale / lastApplied`. Applied to strokes when >1.5% threshold. Selection bounds always updated mathematically from startBounds × absScale.
4. **mousemove (rotate)**: `angle = curAngle - startAngle`, `deltaAngle = angle - lastAngle`. Applied when >0.002 rad. Bounds rotated mathematically.
5. **mouseup**: final exact scale/rotation applied to correct any threshold accumulation.
6. **stroke transforms**: `engine/transform.ts` — per-type mutators for all 5 stroke types, each handled for translate/scale/rotate.

### Keybinds (matching Rust)

| Input | Action |
|---|---|
| Left click | Pen action (select) / drag to pan (empty space) |
| Left drag (empty space) | Pan viewport |
| Middle click drag | Always pan |
| Ctrl + scroll | Zoom at cursor |
| Plain scroll | Pan vertically/horizontally |
| Right click | Prevented |
| Escape | Clear selection |
| Delete/Backspace | Remove selected strokes |
| Shift + click/drag | Multi-select merge |

## Known Issues

### SVG hitboxes
Some SVG files have hitboxes that don't match the displayed image size. Both the renderer and bounds computation use `rectangle.cuboid.half_extents` with `intrinsic_size` fallback. Likely data-dependent — some SVG exports from Rnote may have incorrect `half_extents` values. Needs sample files to diagnose.

### Selection rect visible area
The selection rect shows GEOMETRIC bounds (without stroke-width expansion). Thick stroke outlines extend beyond the dashed rect. A light outer box indicates the hit-testable area for very thin strokes. This matches Rust's behavior — the selection rect is tight to geometry, stroke outlines extend past it.

### Scaling edge cases
- **Collapse to minimum**: clamped at 5% of original size to prevent geometry corruption. This creates a "dead zone" where dragging does nothing (same in Rust).
- **Post-collapse expansion**: works correctly via the relative-scale + threshold mechanism. May feel slightly laggy due to 1.5% threshold.
- **Multi-stroke resize**: all strokes scale around the same pivot (opposite corner of selection bounds). Strokes far from the pivot move proportionally more.

### Rotation
Mathematical bounds update continuously. Strokes updated only when angle change exceeds ~0.1°. The bounding box "shrinkwraps" to rotated content.

### Images (Bitmap/Vector)
Async loaded and cached. First frame may not show image (still loading). Hitbox is geometric bounds — images have no stroke-width expansion.

## How To Run

```bash
export PATH="$HOME/.nvm/versions/node/v22.22.3/bin:$PATH"
cd /home/adam/rnote/web
npm install && npm run dev
# http://serverlocal:5173/?file=/examples/example.rnote
```

## Upstream Reference

| What | Where |
|---|---|
| Stroke types | `crates/rnote-engine/src/strokes/` |
| Style options | `crates/rnote-compose/src/style/` |
| Shape types | `crates/rnote-compose/src/shapes/` |
| Pen path | `crates/rnote-compose/src/penpath/` |
| Camera + clamping | `crates/rnote-engine/src/camera.rs` |
| Textured compose | `crates/rnote-compose/src/style/textured/mod.rs` |
| Smooth compose | `crates/rnote-compose/src/style/smooth/mod.rs` |
| Selector pen | `crates/rnote-engine/src/pens/selector/` |
| Stroke store | `crates/rnote-engine/src/store/` |
| File format | `crates/rnote-engine/src/fileformats/` |
| Schema reference | `docs/schema-reference.md` |
