# Code Guide - Rnote Web Client

## Quick Start

```bash
cd web/
npm install
npm run dev
# Open http://localhost:5173?file=static/examples/basics.rnote
```

## Codebase Map

### Entry point: `src/main.ts`
Mounts the Svelte `App` component to the DOM. Initializes Konva stage.

### Type system: `src/types/`
All deserialized types mirror the field names exactly as documented in
`../docs/schema-reference.md`. When in doubt about a field name, check that doc.

- `rnote.ts` - Core primitives: Color, Transform, Element, Segment, Shape variants, all enums
- `engine.ts` - Top-level wrappers: RnoteFileWrapper, EngineSnapshot, Document, Camera, Background, Format
- `strokes.ts` - Stroke variants, Style variants, TextStyle, Image types

### File format: `src/formats/rnote/`
- `decompress.ts` - gzip inflate via pako (1 function)
- `parse.ts` - JSON.parse + version validation + EngineSnapshot extraction
- `migrate.ts` - Future: version-to-version migration chains

Flow: `fetch(url) → Uint8Array → decompress() → jsonString → parse() → EngineSnapshot`

### State: `src/store/`
- `documentStore.ts` - Zustand store holding the loaded EngineSnapshot, strokes map, document config
- `cameraStore.ts` - Pan/zoom viewport state with coordinate conversion methods
- `toolStore.ts` - Empty for Phase 1, will hold tool state for Phase 2 editor

### Rendering: `src/renderers/`
```
Renderer.render(viewport)
  → BackgroundRenderer.fill(background, viewport)
  → strokes.sort(by layer + chrono)
  → for each stroke: StrokeRenderer.draw(stroke, viewport)
      → BrushStrokeRenderer (PenPath + Style)
      → ShapeStrokeRenderer (Shape + Style, rough.js for Rough)
      → TextStrokeRenderer (text + TextStyle + Transform)
      → VectorImageRenderer (SVG data injection)
      → BitmapImageRenderer (RGBA pixel drawing)
```

### Engine math: `src/engine/`
- `camera.ts` - viewport(), toScreen(), toDoc() - mirrors Rust Camera logic
- `sort.ts` - z-order sorting by layer then chronological counter
- `bounds.ts` - Aabb intersection/culling calculations

### Components: `src/components/`
- `App.svelte` - Root layout (toolbar + canvas)
- `CanvasStage.svelte` - Konva stage wrapper, pan/zoom event handling
- `Toolbar.svelte` - Phase 2: tool buttons
- `Sidebar.svelte` - Phase 2: layer/stroke inspector

### Utilities: `src/utils/`
- `color.ts` - Rnote Color ↔ CSS rgba string conversion
- `geometry.ts` - Vector2 math, Aabb helpers
- `rough.ts` - rough.js factory wrappers matching Rnote's RoughOptions parameters

## Common Patterns

### Adding a new stroke type
1. Add the type to `src/types/strokes.ts` (match field names from `../docs/schema-reference.md`)
2. Add a case to `StrokeRenderer.draw()` dispatcher
3. Create `src/renderers/NewTypeRenderer.ts` implementing the draw logic
4. Add a test in `tests/renderers/`

### Adding a new style
1. Add the style type to `src/types/strokes.ts`
2. Add rendering logic in `BrushStrokeRenderer.ts` or `ShapeStrokeRenderer.ts`
3. Map the style parameters to the canvas/rough.js API calls

### Camera math
All camera math lives in `src/engine/camera.ts`. The camera stores `offset`, `size`, and `zoom`.
```
viewport (in document coords) = (offset / zoom) to ((offset + size) / zoom)
screen_point = (doc_point * zoom) - offset
doc_point = (screen_point + offset) / zoom
```

### Coordinate spaces
1. **Document space**: Raw coordinates as stored in the `.rnote` file. Origin at top-left.
2. **Screen/surface space**: What the user sees. `screen = doc * zoom - offset`.

## Key Invariants

- All type field names in `src/types/` MUST exactly match the JSON keys in `../docs/schema-reference.md`
- All renderers receive document-space coordinates and must apply the camera transform themselves
- The document background is always rendered first, before any strokes
- Stroke rendering order: sort by (layer priority, chronological counter)
- `f64_dp3` serialized floats are rounded to 3 decimal places (already handled by JSON.parse)

## Testing

```bash
npm test           # Run all vitest tests
npm run test:watch # Watch mode
```

Tests live in `tests/` mirroring the `src/` structure.