# Code Guide - Rnote Web Client

## Quick Start

```bash
cd /home/adam/rnote/web
export PATH="$HOME/.nvm/versions/node/v22.22.3/bin:$PATH"
npm install
npm run dev
# Open http://serverlocal:5173/
```

## Codebase Map

### Entry point: `src/main.ts`
Mounts the Svelte `App` component to the DOM. Initializes the app shell.

### Type system: `src/types/`
All deserialized types mirror the field names exactly as documented in
`../docs/schema-reference.md`. When in doubt about a field name, check that doc.

- `rnote.ts` - Core primitives: Color, Transform, Element, Segment, Shape variants, all enums
- `engine.ts` - Top-level wrappers: RnoteFileWrapper, EngineSnapshot, Document, Camera, Background, Format

### File format: `src/formats/rnote/`
- `decompress.ts` - gzip inflate via pako (1 function)
- `parse.ts` - JSON.parse + version validation + EngineSnapshot extraction

Flow: `fetch(url) → Uint8Array → decompress() → jsonString → parse() → EngineSnapshot`

### State: `src/store/`
- `documentStore.ts` - Document + config CRUD, `computeDocBounds` (per-layout), `setRows`/`setCols`
- `cameraStore.ts` - `panBy`, `zoomTo`, `centerOnDocument`, `resizeTo`, `reset`

### Rendering: `src/renderers/`
```
Renderer.renderDocument(ctx, doc, offset, zoom, canvasW, canvasH)
  → Clear canvas + fill chrome colour
  → BackgroundRenderer.drawBackground(ctx, bg, docX, docY, docW, docH, offset, zoom, canvasW, canvasH)
      → Solid fill (bg.color)
      → Direct pattern drawing (aligned to document corner, visible-area culled)
  → BackgroundRenderer.drawDocumentBorders(ctx, borderColor, showBorders, ...)
      → Outer document rectangle + page separators + origin indicator
  [ Phase 1: Stroke rendering — see SPEC.md ]
```

- `BackgroundRenderer.ts` — Direct pattern drawing (6 patterns), document borders, origin indicator
- `Renderer.ts` — Orchestrator: clears canvas → fills background → draws borders
- `index.ts` — Public exports

### Engine math: `src/engine/`
- `camera.ts` — `clampOffset` (matches Rust `surface_mins_maxs` + `set_offset`), `zoomCenter` (per-layout pivot), `viewport`, `docToScreen`, `screenToDoc`
- `sort.ts` — z-order sorting by layer then chronological counter (unused, ready for strokes)
- `bounds.ts` — Aabb intersection/culling calculations (unused, ready for strokes)

### Components: `src/components/`
- `App.svelte` — Root layout: toolbar (top) + canvas (left) + config panel (right)
- `CanvasStage.svelte` — Canvas element with mouse/touch pan + scroll zoom, documentStore + cameraStore subscriptions
- `ConfigPanel.svelte` — Collapsible side panel: layout, format, orientation, DPI, pattern, colors, size, borders, rows/cols, center/reset buttons

### Utilities: `src/utils/`
- `color.ts` — Rnote Color ↔ CSS rgba string / hex conversion
- `geometry.ts` — Vector2 math, Aabb helpers

## Common Patterns

### Adding a new config field
1. Add the field to `src/types/engine.ts` (Format or DocumentConfig)
2. Update `defaultDocument` in `documentStore.ts`
3. Add the control in `ConfigPanel.svelte`
4. If it affects rendering, update `BackgroundRenderer.ts`

### Camera math
All camera math lives in `src/engine/camera.ts` and `src/store/cameraStore.ts`.
```
viewport (in doc coords) = (offset / zoom) to ((offset + canvasW) / zoom)
screen_point = doc_point × zoom − offset
doc_point    = (screen_point + offset) ÷ zoom
```

### Adding a new layout
1. Add it to the `Layout` type in `src/types/rnote.ts`
2. Add the clamping case in `camera.ts::surfaceMinsMaxs()` and `clampOffset()`
3. Add the zoom pivot case in `camera.ts::zoomCenter()`
4. Add the bounds computation case in `documentStore.ts::computeDocBounds()`
5. Add it to the layout dropdown in `ConfigPanel.svelte`

### Store subscription pattern
Both stores use Zustand vanilla (`createStore`). Components subscribe via `store.subscribe(callback)` in `onMount`:
```ts
onMount(() => {
  const unsub = store.subscribe(() => {
    // react to state changes
  });
  return () => unsub();
});
```

### Coordinate spaces
1. **Document space**: Raw coordinates as stored in the `.rnote` file. Origin at top-left.
2. **Surface/screen space**: What the user sees. `screen = doc × zoom − offset`.
3. **Camera offset**: Surface-space vector. Positive = doc shifted left on screen.

### Pattern rendering
Patterns are drawn directly on the canvas (NOT via `createPattern`). This avoids:
- Tiling artifacts at different zoom levels
- Misalignment from document origin
- Incorrect spacing

Only elements within the visible document area are drawn (visible-area culling).

## Key Invariants

- All type field names in `src/types/` MUST exactly match the JSON keys in `../docs/schema-reference.md`
- All renderers receive document-space coordinates and must apply the camera transform
- The document background is always rendered first, before any strokes
- `clampOffset` must match Rnote's `Camera::surface_mins_maxs()` + `set_offset()` semantics
- Auto-centering must NOT fire on page add/remove — only on layout/format/orientation changes and window resize
- DPI does NOT affect visual pixel dimensions — it's export metadata only

## Testing

```bash
npm test           # Run all vitest tests
npm run test:watch # Watch mode
```

Tests live in `tests/` mirroring the `src/` structure.
