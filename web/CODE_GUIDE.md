# Code Guide - Rnote Web Client

## Quick Start

```bash
export PATH="$HOME/.nvm/versions/node/v22.22.3/bin:$PATH"
cd /home/adam/rnote/web
npm install
npm run dev
# Open http://serverlocal:5173/
```

## Codebase Map

### Entry point: `src/main.ts`
Mounts the Svelte `App` component to the DOM.

### Type system: `src/types/`
All deserialized types mirror the field names exactly as in `../docs/schema-reference.md`.

- `rnote.ts` — Color, Transform, PenPath, Element, Segment, Shape variants, Style enums, Layout, PatternStyle
- `engine.ts` — Document, DocumentConfig, Format, Camera, EngineSnapshot, SlotMapEntry, RnoteFile

### File format: `src/formats/rnote/`
- `decompress.ts` — pako.ungzip → string
- `parse.ts` — JSON.parse + detect new (≥0.14) / legacy (≤0.13) format + extract EngineSnapshot

Flow: `fetch(url) → Uint8Array → decompress() → parse() → EngineSnapshot`

### State: `src/store/`
- `documentStore.ts` — Holds `document`, `camera`, `stroke_components`, `chrono_components`, `chrono_counter`. Exposes `getMergedStrokes()`, `loadFromFile/Url/Bytes`, `updateConfig`, `setRows/Cols`.
- `cameraStore.ts` — `panBy`, `zoomTo`, `centerOnDocument`, `resizeTo`, `reset`.

### Engine math: `src/engine/`
- `camera.ts` — `clampOffset` (per-layout, matches Rust `surface_mins_maxs + set_offset`), `zoomCenter` (per-layout pivot), `viewport`, `docToScreen`, `screenToDoc`, `formatSizePx`.
- `strokes.ts` — `mergeAndSortStrokes` (merge stroke+chrono, sort by layer+t), bounds computation per stroke type, `filterVisibleStrokes` (AABB vs viewport intersection).

### Rendering: `src/renderers/`
```
Renderer.renderDocument(ctx, doc, offset, zoom, canvasW, canvasH)
  → Clear canvas + fill chrome (#f6f5f4)
  → BackgroundRenderer.drawBackground() — solid fill + direct pattern drawing
  → BackgroundRenderer.drawDocumentBorders() — borders + page separators + origin
  → StrokeRenderer.renderStrokes()
      → getMergedStrokes() — merge, sort, compute bounds
      → filterVisibleStrokes() — skip off-screen
      → ctx.translate(-offset) + ctx.scale(zoom)
      → For each visible stroke:
          BrushStrokeRenderer  → flatten beziers → left/right offsets → round caps → fill
          ShapeStrokeRenderer  → Canvas2D shape path → fill + stroke
          TextStrokeRenderer   → ctx.font + fillText + word wrap + decorations
          BitmapImageRenderer  → cached ImageBitmap → ctx.drawImage
```

- `BackgroundRenderer.ts` — Direct pattern drawing (6 patterns), document borders, origin indicator, visible-area culling.
- `BrushStrokeRenderer.ts` — Smooth (variable-width contour + round caps), Textured (seeded Mulberry32 PRNG dots, 4 distributions), Rough (smooth fallback).
- `ShapeStrokeRenderer.ts` — All 8 shapes rendered via Canvas2D paths with fill/stroke/lineStyle/lineCap.
- `TextStrokeRenderer.ts` — Canvas fillText, word wrap, textAlign, ranged underline/strikethrough.
- `BitmapImageRenderer.ts` — Base64 RGBA decode → ImageData → createImageBitmap (cached), affine transform draw.

### Components: `src/components/`
- `App.svelte` — Toolbar (Open .rnote, Default Doc, Reset) + error banner. `onMount` reads `?file=` URL param and auto-loads.
- `CanvasStage.svelte` — HTML5 canvas with mouse/touch pan + scroll zoom. Subscribes to documentStore and cameraStore for redraws.
- `ConfigPanel.svelte` — Collapsible sidebar: layout, format, orientation, DPI, pattern, colors, size, borders, rows/cols, center/reset.

### Utilities: `src/utils/`
- `color.ts` — Color → CSS rgba string / hex conversion
- `geometry.ts` — Vec2 math, Aabb helpers (intersection, merge, extend)

## Common Patterns

### Adding a new stroke type
1. Add TypeScript type to `src/types/rnote.ts` (match JSON from schema ref)
2. Add `optional?: ...` to `StrokeData` in `engine.ts`
3. Add bounds computation in `strokes.ts::computeStrokeBounds()`
4. Create renderer in `src/renderers/NewTypeRenderer.ts`
5. Add dispatch case in `StrokeRenderer.ts`

### Store subscription pattern
```ts
import { onMount } from 'svelte';
import { documentStore } from '@/store/documentStore';

onMount(() => {
  const unsub = documentStore.subscribe((state) => {
    // react to state changes
  });
  return () => unsub();
});
```

### Coordinate spaces
1. **Document space**: Raw coords in `.rnote` file. Origin at top-left.
2. **Surface/screen space**: What the user sees. `screen = doc × zoom − offset`.
3. **Camera offset**: Surface-space vector. `offset > 0` shifts doc left on screen.

### How a new layout is added
1. `types/rnote.ts` → add to `Layout` union
2. `camera.ts::surfaceMinsMaxs()` → add clamping case
3. `camera.ts::clampOffset()` → handle if needed
4. `camera.ts::zoomCenter()` → add zoom pivot case
5. `documentStore.ts::computeDocBounds()` → add bounds case
6. `ConfigPanel.svelte` → add to dropdown

## Key Invariants

- Type field names in `src/types/` **must** match JSON keys in `docs/schema-reference.md`
- All renderers receive document-space coordinates; camera transform applied centrally in `StrokeRenderer`
- Document background always drawn first, then borders, then strokes
- `clampOffset` must match Rust `Camera::surface_mins_maxs()` + `set_offset()`
- Auto-centering fires only on layout/format/orientation/resize changes — NOT on page add/remove
- DPI is metadata only, does not affect visual pixel dimensions
- Stroke widths are in document space (zoom-invariant)

## Future: Phase 2 Editor

When adding editing capabilities:

| Area | What to add |
|---|---|
| Store | `toolStore.ts` — current tool (pen, eraser, selector), active style |
| Store | `selectionStore.ts` — selected stroke keys |
| Store | `historyStore.ts` — undo/redo snapshots |
| Canvas | Konva layer on top of Canvas2D for editable elements |
| Canvas | Pointer event → PenEvent translation (match Rust `penevent.rs`) |
| Pens | `Pen.ts` — Brush, Shaper, Typewriter, Eraser, Selector |
| Save | `serialize.ts` — reverse of parse: EngineSnapshot → JSON → gzip |
| UI | Toolbar with pen picker, style picker, color picker |

## Future: Phase 3 Android App

| Area | Approach |
|---|---|
| Packaging | Capacitor + WebView |
| File access | Capacitor Filesystem plugin for open/save |
| Pen input | Android MotionEvent → pointer events |
| Offline | Service worker + Cache API |
| Integration | Share intent filter for .rnote files |

## Testing

```bash
npm test           # vitest
npm run test:watch # Watch mode
npx svelte-check   # Type-check Svelte + TypeScript
npm run build      # Production build
```
