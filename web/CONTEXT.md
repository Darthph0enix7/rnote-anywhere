# Rnote Web Client — v2.0a (Eraser)

## Current Status

| System | Status |
|---|---|
| File loader (gzip + JSON, ?file=, file picker) | ✅ |
| Camera (pan/zoom/center/clamp, 4 layouts) | ✅ |
| Background (6 patterns, borders, origin) | ✅ |
| High-DPI canvas | ✅ |
| Config panel | ✅ |
| All 5 stroke types rendered | ✅ |
| All 3 brush styles (Smooth/Textured/Rough) | ✅ |
| Z-order + viewport culling | ✅ |
| Hit-testing + 5 selection modes | ✅ |
| Translate/Resize/Rotate/Delete | ✅ |
| Undo/Redo (Ctrl+Z/Shift+Z, 100 entries) | ✅ |
| Eraser — Trash mode (whole stroke deletion) | ✅ |
| Eraser — Split mode (cut brush strokes) | ✅ |
| Eraser UI (toggles, width, presets) | ✅ |
| Eraser preview (red rect) | ✅ |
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
The Rust source code confirms this is the expected format. However, the user reports "opening file failed" when loading saved files in the desktop app. Possible causes:
- pako.gzip vs flate2 gzip compatibility (CRC32, ISIZE footer mismatch)
- Some edge case in the eraser-modified stroke data that serde rejects
- Version string format difference
- The `data` field content structure (ijson serialization nuance)

**Diagnostic added**: Save now verifies its output by re-decompressing and re-parsing before download. If the output is internally inconsistent, an error is shown instead of downloading a broken file.

### 2. Large document loading crashes
Documents with many pages/images crash the tab during load. Root cause is peak memory — holding the raw file bytes, decompressed JSON string, AND parsed objects simultaneously (~3x the file size in memory). The image extraction system (see below) helps by removing multi-MB base64 strings from `stroke_components`, but doesn't address the `JSON.parse` peak memory.

Potential fixes (not yet implemented):
- Web Worker for decompression + parsing (frees main thread)
- Streaming/chunked JSON parse
- Progressive stroke loading (only parse visible pages first)

### 3. SVG hitbox mismatch
Some SVG files have bounds that don't match visible size. Data-dependent — needs sample files.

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
│   └── eraser.ts             # eraserAabb, hittestPathSegments, trash, split
├── store/
│   ├── documentStore.ts      # Load/parse, config CRUD, transform/remove/undo/redo, applyEraser
│   ├── cameraStore.ts        # panBy, zoomTo, centerOnDocument, resizeTo
│   ├── selectionStore.ts     # Selected keys, union bounds, selectionMode, preview
│   ├── historyStore.ts       # Undo/redo: smart clone, max 100 entries
│   ├── toolStore.ts          # Current tool: 'select' | 'eraser'
│   ├── eraserStore.ts        # Eraser config: width (1-500, default 12), style enum
│   └── imageStore.ts         # Shared registry for bitmap/vector image data
├── renderers/
│   ├── Renderer.ts           # Orchestrator: chrome→background→borders→strokes
│   ├── BackgroundRenderer.ts # 6 patterns + solid + borders + origin
│   ├── StrokeRenderer.ts     # Cull → camera transform → dispatch → selection visuals
│   ├── BrushStrokeRenderer.ts  # Smooth/Textured/Rough (rough.js)
│   ├── ShapeStrokeRenderer.ts  # 8 shapes, Canvas2D + rough.js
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
    ├── App.svelte             # Toolbar (Open/Save/Undo/Redo/Eraser/Reset/Default/JSON),
    │                          # EraserBar vs selection mode bar, loading banner, error banner
    ├── CanvasStage.svelte     # High-DPI canvas, pan/zoom, selection/manipulation,
    │                          # eraser gestures + preview + viewport-aware erasing
    ├── ConfigPanel.svelte     # Document settings sidebar
    └── EraserBar.svelte       # Eraser UI: style toggles, width input ±, preset buttons
```

## Performance Optimizations (implemented)

### Smart history clone
`historyStore.ts` uses a custom cloner that shares immutable image references across history entries. Image data (base64, SVG) is never deep-cloned — only mutable parts (`rectangle.transform.affine`, brush paths) are copied. Reduces history entry size from potentially 20MB+ to ~2KB for image-heavy documents.

### Image extraction
`imageStore.ts` holds all bitmap/vector data in a shared Map. `stroke_components` entries carry only short `_imgRef: "bmp_0"` stubs instead of multi-MB base64 strings. Images reconstructed on save via `reconstructImageStrokes()`. Reduces live state memory by 50-90% for image-heavy docs.

### Cached getMergedStrokes
Memoized by array identity — skips full O(n) bounds recomputation when `stroke_components` hasn't changed. During eraser drag, bounds only recompute when something is actually erased.

### Lazy array copy in eraser
`trashCollidingStrokes` and `splitCollidingStrokes` only create new arrays on first modification. No copy overhead when erasing over empty space.

### Viewport-aware eraser
Eraser skips strokes whose bounds don't intersect the visible viewport + 100px margin. Matches Rust behavior — O(visible_strokes) instead of O(all_strokes).

## Eraser Pen — Detailed Design

### EraserStyle
- `trash_colliding_strokes` — delete entire BrushStroke/ShapeStroke that touch eraser AABB
- `split_colliding_strokes` — cut BrushStroke path into fragments at hit segments

### Unaffected stroke types (ignored)
TextStroke, VectorImage, BitmapImage — eraser never touches these (matches Rust).

### Segment hit-testing
Per-segment AABB check, loosened by `stroke_width * 0.5`. Returns sorted indices of intersected segments.

### Split logic (matches Rust)
Given hits `[2, 5]` on segments `[s0, s1, s2, s3, s4, s5, s6]`:
- `segments[0..2]` stays as original stroke (or trashed if empty)
- `segments[2..5]` → new stroke (start = s2.end, segments = [s3, s4])
- `segments[5..]` → new stroke (start = s5.end, segments = [s6])
- Chunks with ≤1 segment are discarded

### UI Controls
- Trash/Split linked toggle buttons
- Width: −/+ buttons, text input, range 1–500, default 12
- Preset buttons: 4, 12, 24
- E key toggles Select ↔ Eraser

### Visual Feedback
- Proximity: faint red (20% opacity) + red outline
- Down: bold red (63% opacity) + red outline  
- Outline width: `2 / zoom` (zoom-invariant)
- Cursor hidden when eraser active (preview rect replaces it)

## How To Run

```bash
export PATH="$HOME/.nvm/versions/node/v22.22.3/bin:$PATH"
cd /home/adam/rnote/web
npm install && npm run dev
```

## Bundle
~198 KB (gzipped ~64 KB)
