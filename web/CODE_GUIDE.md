# Code Guide — Rnote Web Client v1.0

## Quick Start

```bash
export PATH="$HOME/.nvm/versions/node/v22.22.3/bin:$PATH"
cd /home/adam/rnote/web
npm install && npm run dev
# http://serverlocal:5173/?file=/examples/example.rnote
```

## Codebase Map

### Entry: `src/main.ts`
Mounts Svelte `App` to the DOM.

### Types: `src/types/`
All field names mirror `../docs/schema-reference.md` exactly.

- `rnote.ts` — Color, Transform, PenPath, Shape, Style, Layout, PatternStyle enums
- `engine.ts` — Document, DocumentConfig, Format, Camera, EngineSnapshot, SlotMapEntry, RnoteFile

### File format: `src/formats/rnote/`
- `decompress.ts` — `pako.ungzip(bytes) → string`
- `parse.ts` — Detect new (≥0.14) / legacy (≤0.13) format → extract EngineSnapshot

### State: `src/store/`
- `documentStore.ts` — Holds document, camera, stroke_components, chrono_components. `loadFromFile/Url/Bytes`, `getMergedStrokes()`, `updateConfig`, `setRows/Cols`. Clears image caches on load/reset.
- `cameraStore.ts` — `panBy`, `zoomTo`, `centerOnDocument`, `resizeTo`, `reset`.

### Engine math: `src/engine/`
- `camera.ts` — `clampOffset` (per-layout, matches Rust), `zoomCenter` (per-layout pivot), `viewport`, `docToScreen`, `screenToDoc`, `formatSizePx`.
- `strokes.ts` — `mergeAndSortStrokes()` (merge stroke+chrono, sort by layer+t), bounds per type, `filterVisibleStrokes()` (AABB vs viewport).

### Renderers: `src/renderers/`
```
Renderer.ts            Orchestrator: chrome → background → borders → strokes
├── BackgroundRenderer.ts   6 patterns + solid fill + borders + page separators + origin indicator
├── StrokeRenderer.ts       Dispatch: getMergedStrokes → filterVisible → translate+scale(camera) → per-type
├── BrushStrokeRenderer.ts  Smooth (variable-width, 6 pressure curves, round caps via ctx.arc)
│                           Textured (Mulberry32 PRNG dots, 4 distributions: Uniform/Normal/Exponential/ReverseExp)
│                           Rough (rough.js gen.curve(samplePoints))
├── ShapeStrokeRenderer.ts  8 shapes (line, arrow, rect, ellipse, quadbez, cubbez, polyline, polygon)
│                           Smooth (Canvas2D paths)  ·  Rough (rough.js)
├── TextStrokeRenderer.ts   ctx.font + fillText + word wrap + underline/strikethrough ranged attributes
├── BitmapImageRenderer.ts  base64 → Uint8Array → ImageData → createImageBitmap (async cached, affine draw)
└── VectorImageRenderer.ts  SVG data → Blob URL → Image element (async cached, affine draw)
```

### Components: `src/components/`
- `App.svelte` — Toolbar (Open .rnote, Default Doc, Reset) + error banner. `onMount` reads `?file=`.
- `CanvasStage.svelte` — High-DPI canvas (`canvas.width/height = cssW/H × dpr`). `ctx.scale(dpr,dpr)` outermost. Mouse/touch pan, scroll zoom. Subscribes documentStore + cameraStore.
- `ConfigPanel.svelte` — Collapsible sidebar: layout, format, orientation, DPI, pattern, colors, rows/cols, center/reset.

### Utils: `src/utils/`
- `color.ts` — `{r,g,b,a}` 0–1 → `rgba(r*255,...)` / hex
- `geometry.ts` — Vec2, Aabb helpers (intersection, merge, extend)

## Common Patterns

### Adding a new stroke type
1. TS types → `src/types/rnote.ts` (match JSON from schema-ref)
2. Optional field → `StrokeData` in `engine.ts`
3. Bounds → `strokes.ts::computeStrokeBounds()`
4. Renderer → `src/renderers/NewTypeRenderer.ts`
5. Dispatch → `StrokeRenderer.ts`

### Store subscriptions
```ts
onMount(() => {
  const unsub = store.subscribe(() => { /* react */ });
  return () => unsub();
});
```

### Coordinate spaces
1. **Document space** — raw coords in `.rnote`. Origin top-left.
2. **Screen (CSS) space** — `screen = doc × zoom − offset`. Camera math uses this.
3. **Physical space** — `physical = screen × dpr`. Only canvas internals use this.

### Transform patterns
- **Background**: `ctx.translate(-offset) + ctx.scale(zoom)` (composes with outer DPR scale)
- **Strokes**: `ctx.translate(-offset) + ctx.scale(zoom)` inside `save/restore`
- **Don't use `setTransform`** — it replaces the DPR scale. Use `translate+scale` instead.

## Key Invariants

- Type field names **must** match JSON keys in `docs/schema-reference.md`
- Camera math uses CSS pixels (offset, zoom, size)
- Canvas internal resolution = `css × dpr` physical pixels
- `clampOffset` matches Rust `Camera::surface_mins_maxs()` + `set_offset()`
- DPI does not affect visual pixel dimensions (metadata only)
- Stroke widths in document space (zoom-invariant)
- Image caches cleared on document load/reset

## Selection System (v1.1)

### Architecture
- `src/store/selectionStore.ts` — Zustand store: `selectedKeys: Set<number>`, union `bounds: Aabb | null`, `selectionMode`.
- `src/engine/hitTest.ts` — Screen→doc transform, top→bottom AABB point test.
- `src/renderers/SelectionRenderer.ts` — Dashed rect + 4 corner handles + 1 rotate handle, zoom-invariant.

### Selection Modes
| Mode | Gesture | Algorithm | Shift behavior |
|---|---|---|---|
| `single` | Click | Topmost stroke at point (hitTest) | Toggles clicked stroke |
| `rectangle` | Drag | Stroke bounds fully inside selection rect | Merges with existing |
| `polygon` | Freehand drag | Stroke bounds fully inside lasso polygon (ray-casting) | Merges with existing |
| `intersectingpath` | Freehand drag | Any stroke AABB intersected by lasso path (Cohen-Sutherland) | Merges with existing |
| `none` (viewer) | Click/Drag | Click=hitTest, Drag=pan | Toggles clicked stroke |

### Keybinds (matching Rust Rnote)
| Input | Action |
|---|---|
| Left click | Pen action (select, draw — depends on mode) |
| Left drag (empty space) | Pan viewport |
| Middle click drag | Always pan |
| Ctrl + scroll | Zoom at cursor |
| Plain scroll | Pan vertically/horizontally |
| Right click | Prevented (future shortcut) |
| Escape | Clear selection |

### How hit-testing works
1. Mouse up (no drag) → `canvasScreenPos` → `screenToDoc` → iterate strokes reverse z-order
2. Check `aabbContainsPoint(stroke.bounds, docPoint)`
3. Return index of first (topmost) hit

### How rectangle selection works
1. Mouse down → record start doc position
2. Mouse move → track current doc position (only 2 points kept)
3. Mouse up → compute selection AABB from start and end points
4. For each stroke: check if `bounds` fully inside selection AABB
5. If merge (Shift): add to existing selection; else replace

### How lasso selection works
1. Mouse down → start path
2. Each mousemove → add doc point to path
3. Mouse up: if ≥3 points → polygon mode: ray-casting point-in-polygon on all 4 AABB corners. Intersecting mode: Cohen-Sutherland segment clipping against each stroke AABB.

## v2.0 Editor Architecture (planned)

| Area | What |
|---|---|
| Store | `toolStore.ts` — current pen + style |
| Store | `selectionStore.ts` — selected stroke keys |
| Store | `historyStore.ts` — undo/redo snapshots |
| Canvas | Konva layer for hit-testing + transform handles |
| Input | Pointer events → PenEvent (match Rust `penevent.rs`) |
| Pens | Brush, Shaper, Typewriter, Eraser, Selector |
| Save | Serialize EngineSnapshot → JSON → pako.gzip |

## Testing

```bash
npm test           # vitest
npx svelte-check   # Type-check Svelte + TypeScript
npm run build      # Production build
```
