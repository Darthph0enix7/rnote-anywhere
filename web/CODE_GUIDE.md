# Code Guide — Rnote Web Client v1.1

## Quick Start

```bash
export PATH="$HOME/.nvm/versions/node/v22.22.3/bin:$PATH"
cd /home/adam/rnote/web
npm install && npm run dev
# http://serverlocal:5173/?file=/examples/example.rnote
```

## Codebase Map

### Types: `src/types/`
- `rnote.ts` — Color, Transform, PenPath, Shape, Style, enums
- `engine.ts` — Document, Camera, EngineSnapshot, SlotMap, RnoteFile

### File format: `src/formats/rnote/`
- `decompress.ts` — pako.ungzip
- `parse.ts` — JSON.parse + detect ≥0.14 / ≤0.13 format

### Engine math: `src/engine/`
- `camera.ts` — clampOffset (per-layout), zoomCenter (per-layout pivot), viewport, docToScreen, screenToDoc
- `strokes.ts` — mergeAndSortStrokes, computeStrokeBounds (per type), filterVisibleStrokes
- `hitTest.ts` — screen→doc, top→bottom z-order, AABB point test, 8px min click radius
- `transform.ts` — translate/scale/rotate per type: brush, shape, text, image

### State: `src/store/`
- `documentStore.ts` — Holds document, camera, stroke_components, chrono_components. Load/save, config CRUD, transformStrokes/removeStrokes.
- `cameraStore.ts` — panBy, zoomTo, centerOnDocument, resizeTo
- `selectionStore.ts` — selectedKeys, bounds, selectionMode, previewPoints. select/deselect/toggle/clear/setMode/setBounds/recomputeBounds.

### Renderers: `src/renderers/`
```
Renderer.ts           Orchestrator
├── BackgroundRenderer.ts   6 patterns + solid + borders + origin
├── StrokeRenderer.ts       Cull → camera transform → dispatch → selection visuals
├── BrushStrokeRenderer.ts  Smooth/Textured/Rough (rough.js)
├── ShapeStrokeRenderer.ts  8 shapes, Smooth (Canvas2D), Rough (rough.js)
├── TextStrokeRenderer.ts   Canvas text + wrap + decorations
├── BitmapImageRenderer.ts  Async ImageBitmap cache + affine draw
├── VectorImageRenderer.ts  Async SVG Image cache + affine draw
└── SelectionRenderer.ts    Dashed rect + handles + rotate node + lasso preview + hit-area indicator
```

### Components: `src/components/`
- `App.svelte` — Toolbar (Open, Default, Reset), selection mode bar (View/Single/Rect/Lasso/Intersect), error banner
- `CanvasStage.svelte` — High-DPI canvas, all mouse/touch/keyboard events, selection/manipulation gestures
- `ConfigPanel.svelte` — Collapsible sidebar: layout, format, DPI, pattern, colors, pages

## Selection System

### Modes
| Mode | Gesture | Algorithm | Shift behavior |
|---|---|---|---|
| `single` | Click | Hit-test (8px expanded AABB) | Toggle |
| `rectangle` | Drag | Stroke bounds fully inside rect | Merge |
| `polygon` | Freehand | Ray-casting point-in-polygon on all 4 AABB corners | Merge |
| `intersectingpath` | Freehand | Cohen-Sutherland segment/AABB intersection | Merge |
| `none` | Click/drag | Click=hitTest, drag=pan | Toggle |

### Manipulation (translate/resize/rotate)
1. **Handle detection**: `hitTestHandle()` — 5 hit zones (4 corners + right-midpoint rotate), 14px screen-space hit distance
2. **Translate**: per-frame delta applied via `documentStore.translateStrokes()`, bounds recomputed each frame
3. **Resize**: `absScale = (startExt + delta) / startExt`, `relScale = absScale / lastApplied`. Applied to strokes when >1.5% threshold. Selection bounds always set mathematically from `startBounds × absScale`.
4. **Rotate**: `angle = curAngle - startAngle`, `deltaAngle = angle - lastAngle`. Applied when >0.002 rad. Bounds rotated mathematically by rotating all 4 corners.
5. **Mouseup**: exact fix applied via `finalScale / lastApplied` to correct accumulated threshold error.
6. **Min clamp**: 5% of original size prevents geometry corruption.

### Stroke transforms (`engine/transform.ts`)
Each stroke type has per-type translate/scale/rotate mutators:
- **BrushStroke**: modifies all Element.pos, Segment control points (cp, cp1, cp2)
- **ShapeStroke**: modifies per-shape coordinates + transforms for rect/ellipse
- **TextStroke**: modifies transform.affine[6]/[7]
- **BitmapImage**: modifies rectangle.transform.affine[6]/[7] + cuboid.half_extents
- **VectorImage**: same as BitmapImage + intrinsic_size fallback

## Coordinate Spaces
1. **Document space** — raw coords in `.rnote`. Origin top-left.
2. **Screen (CSS) space** — `screen = doc × zoom − offset`. All camera math here.
3. **Physical space** — `physical = CSS × dpr`. Only canvas backing store uses this.
4. **Event handling** — mouse events are CSS pixels. `canvasScreenPos()` converts to CSS canvas-local.

## Key Invariants
- Camera math uses CSS pixels (offset, zoom, size). Canvas internal = `CSS × dpr`.
- Background uses `translate()+scale()` (not `setTransform`) to compose with DPR scale.
- Stroke bounds are GEOMETRIC (no width expansion). Hit-test and culling add expansion separately.
- Selection rect uses geometric bounds. Light outer box indicates hit-testable area.
- Manipulation uses mathematical bounds during drag, stroke update at mouseup.

## Known Issues to Revisit
- SVG hitboxes may not match visible size (needs sample files)
- Thin lines have geometric-only selection rect (8px hit-test margin helps)
- Scaling has 5% minimum clamp dead zone (matches Rust behavior)
- Rotation uses mathematical bounds only (strokes updated at mouseup for accuracy)

## v2.0 Editor Architecture (planned)

### Stores to add
| Store | Purpose |
|---|---|
| `toolStore.ts` | Current pen + pen config (BrushConfig, ShaperConfig, etc.) |
| `historyStore.ts` | Undo/redo: VecDeque<HistorySnapshot>, max 100 |
| `penConfigStore.ts` | Style options (stroke_width, color, builder_type, etc.) |

### Pens to implement
| Pen | Source | Complexity |
|---|---|---|
| Eraser | Drag → AABB → trash intersecting strokes | Low |
| Brush | Pointer events → PenPathModeledBuilder → BrushStroke → insert | High |
| Shaper | Pointer events → ShapeBuilder → ShapeStroke → insert | Medium-High |
| Typewriter | Click→place, keyboard→TextStroke | High |
| Selector | ✅ | — |

### Infrastructure
| Feature | Details |
|---|---|
| PenEvent pipeline | Pointer events → `{Down, Up, KeyPressed, Cancel}` elements |
| Undo/redo | History snapshots of stroke_components Arc-clones |
| Save | EngineSnapshot → JSON → pako.gzip → Blob download |
| Stroke insertion | Insert into SlotMap, chrono counter, key_tree rebuild |

### Editing order (recommended)
1. **Undo/redo** — before any mutating operations
2. **Save** — serialize current state
3. **Eraser** — simplest pen, tests the edit pipeline
4. **Brush** — core drawing pen
5. **Shaper** — shape creation
6. **Typewriter** — text input
