# Code Guide — Rnote Web Client

## Navigation

### Entry Points
- `src/main.ts` — Svelte app bootstrap
- `src/components/App.svelte` — Main shell: toolbar, eraser/selection bar, config panel, canvas
- `src/components/CanvasStage.svelte` — Canvas + all pointer/keyboard interaction

### Core Data Flow
```
User opens file
  → App.handleFileOpen()
  → documentStore.loadFromFile(bytes)
  → decompress(bytes)                  [pako.ungzip]
  → parse(jsonString)                   [format detection: flat/wrapper/legacy]
  → loadSnapshot()                      [extractImages → set state → defer history]
  → CanvasStage.draw() @ 60fps          [getMergedStrokes → viewport cull → render]
```

### Store Layer (zustand vanilla stores)
| Store | Holds | Mutators |
|---|---|---|
| `documentStore` | Document, camera, stroke_components, chrono_components, chrono_counter | loadFrom*, updateConfig, translate/scale/rotate/removeStrokes, applyEraser, undo/redo, reset |
| `cameraStore` | offset, zoom, size | panBy, zoomTo, centerOnDocument, resizeTo |
| `selectionStore` | selectedKeys, bounds, selectionMode, preview | select, clear, toggle, setMode, recomputeBounds |
| `historyStore` | history entries (smart clone), liveIndex | record, undo, redo |
| `toolStore` | current tool: 'select' | 'eraser' | toggle via state |
| `eraserStore` | width (1-500), style (trash/split) | direct setState |
| `imageStore` | bitmap/vector data Maps | storeBitmap, storeVector, get*, clear |

### Engine Layer (pure functions, no UI)
| File | Purpose |
|---|---|
| `camera.ts` | clampOffset, zoomCenter, computeViewport, formatSizePx, cameraCenter |
| `strokes.ts` | mergeAndSortStrokes, computeStrokeBounds (all 5 types), filterVisibleStrokes |
| `hitTest.ts` | Screen→doc point-to-stroke hit testing with 8px min radius |
| `transform.ts` | translate/scale/rotate per stroke type (mutates in-place) |
| `eraser.ts` | eraserAabb, hittestPathSegments, trashCollidingStrokes, splitCollidingStrokes |

### Renderers (draw to Canvas2D)
| File | What it draws |
|---|---|
| `Renderer.ts` | Orchestrator: clear → background → borders → strokes → selection |
| `BackgroundRenderer.ts` | Solid fill + 6 patterns + page separators + origin indicator |
| `StrokeRenderer.ts` | Viewport cull → camera transform → dispatch to per-type renderers |
| `BrushStrokeRenderer.ts` | Smooth (variable-width, 6 curves), Textured (Mulberry32 PRNG dots), Rough (rough.js) |
| `ShapeStrokeRenderer.ts` | 8 shapes, Canvas2D paths + rough.js |
| `TextStrokeRenderer.ts` | Canvas text, word wrap, alignment, underline/strikethrough |
| `BitmapImageRenderer.ts` | base64 → ImageBitmap (async, cached), affine draw, imageStore lookup |
| `VectorImageRenderer.ts` | SVG → Image (async, cached), affine draw, imageStore lookup |
| `SelectionRenderer.ts` | Dashed rect, 4 resize handles, 1 rotate handle, lasso preview |

### Format Layer
| File | Purpose |
|---|---|
| `decompress.ts` | `pako.ungzip` → string |
| `parse.ts` | Detect format wrapper (flat/wrapper/legacy), extract EngineSnapshot |
| `save.ts` | reconstructImages → JSON.stringify → pako.gzip → Blob download |

### Image System
| File | Purpose |
|---|---|
| `imageStore.ts` | Shared registry: Maps for bitmap data (`{base64_data, pixel_width, pixel_height}`) and vector data (`{svg_data, intrinsic_size}`). Images stored once, referenced by `_imgRef: "bmp_N"` stubs in stroke data. |
| `documentStore.ts::extractImages()` | Called on load — strips `image`/`svg_data` from strokes, stores in imageStore, replaces with `_imgRef` |
| `documentStore.ts::reconstructImageStrokes()` | Called before save — merges stubs with imageStore to produce full stroke data |

## Keybinds
| Input | Action |
|---|---|
| Left click | Eraser (when tool=eraser) or selection/pan |
| Middle click drag | Always pan |
| Ctrl+scroll | Zoom at cursor |
| Plain scroll | Pan vertically/horizontally |
| Right click | Prevented (reserved) |
| Escape | Clear selection |
| Delete/Backspace | Remove selected strokes |
| Shift+click/drag | Multi-select merge |
| Ctrl+Z | Undo |
| Ctrl+Shift+Z | Redo |
| E | Toggle Select ↔ Eraser |

## How To Run

```bash
export PATH="$HOME/.nvm/versions/node/v22.22.3/bin:$PATH"
cd /home/adam/rnote/web
npm install && npm run dev
```

## Upstream Reference (Rust codebase)
| What | Where |
|---|---|
| Eraser pen | `crates/rnote-engine/src/pens/eraser.rs` |
| Eraser config | `crates/rnote-engine/src/pens/pensconfig/eraserconfig.rs` |
| Trash component | `crates/rnote-engine/src/store/trash_comp.rs` |
| Eraser UI (GTK) | `crates/rnote-ui/src/penssidebar/eraserpage.rs` |
| Pen path hittest | `crates/rnote-compose/src/penpath/mod.rs` |
| Stroke types | `crates/rnote-engine/src/strokes/` |
| Camera + clamping | `crates/rnote-engine/src/camera.rs` |
| Engine snapshot | `crates/rnote-engine/src/engine/snapshot.rs` |
| File format save/load | `crates/rnote-engine/src/fileformats/rnoteformat/mod.rs` |
| Schema reference | `docs/schema-reference.md` |
