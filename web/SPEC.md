# Rnote Web Client — SPEC

## Version History

| Version | Scope | Status |
|---|---|---|
| **v1.1** | Viewer + Selection + Manipulation | ✅ Current |
| **v2.0** | Editor (pens, undo, save) | 🔜 Planned |
| **v3.0** | Android native app | 🔜 Planned |

---

## v1.1 — Document Viewer with Selection

### ✅ Complete

#### Viewer
- [x] Load `.rnote` via file picker or `?file=` URL param
- [x] Gzip decompress + JSON parse (Rnote ≥0.14 and legacy ≤0.13)
- [x] Pan/zoom with middle-click drag, Ctrl+scroll, plain scroll
- [x] All 4 document layouts with per-layout clamping
- [x] High-DPI canvas (devicePixelRatio)
- [x] Background: 6 patterns + borders + page separators + origin
- [x] Config panel: layout, format, DPI, pattern, colors, pages
- [x] All 5 stroke types rendered (Brush, Shape, Text, Bitmap, Vector)
- [x] All 3 brush styles (Smooth, Textured, Rough via rough.js)
- [x] Z-order sorting + viewport culling

#### Selection
- [x] 5 modes: View, Single, Rectangle, Lasso, Intersecting path
- [x] Shift = multi-select merge
- [x] Selection rect + 4 corner handles + 1 rotate handle
- [x] Adaptive cursor (crosshair/grab/move/resize over handles)

#### Manipulation
- [x] Translate selected strokes (drag inside bounds)
- [x] Resize selected strokes (drag corner handle, Shift = lock ratio)
- [x] Rotate selected strokes (drag right-midpoint circle)
- [x] Delete selected strokes (Del/Backspace)
- [x] 5% minimum scale clamp (prevents geometry destruction)
- [x] Mathematical bounds during drag, stroke update at mouseup

### ⚠️ Known Issues (v1.1)

| Issue | Details |
|---|---|
| SVG hitboxes | Some SVG files have bounds that don't match visible size. Needs sample files. |
| Thin stroke selection | Geometric bounds don't include stroke width. 8px hit-test margin helps but selection rect shows only geometry. |
| Scaling dead zone | At 5% minimum, there's a region where dragging produces no change (clamped). Same behavior as Rust. |

---

## v2.0 — Editor (planned)

### Phase 2a: Foundation
- [ ] **Undo/redo**: History snapshots (100 max), copy-on-write
- [ ] **Save**: EngineSnapshot → JSON → pako.gzip → `.rnote` download
- [ ] **Eraser**: Drag → AABB → trash intersecting strokes (red preview rect)
- [ ] **Tool store**: Current pen, pen configs (width, style, color)

### Phase 2b: Drawing
- [ ] **Brush pen**: Pointer events → PenPathModeledBuilder → BrushStroke → insert
- [ ] **Shaper pen**: Pointer events → ShapeBuilder → ShapeStroke → insert
- [ ] **PenEvent pipeline**: Pointer events → `PenEvent {Down, Up, KeyPressed}`
- [ ] **Stroke creation**: Insert into store, update chrono counter, record history

### Phase 2c: Polish
- [ ] **Typewriter pen**: Click to place → keyboard input → TextStroke
- [ ] **Color picker**: Stroke/fill colors, presets
- [ ] **Pen settings**: Width, style, brush type controls
- [ ] **Import**: SVG, PNG/JPEG, PDF basics
- [ ] **Clipboard**: Copy/cut/paste strokes

---

## v3.0 — Android App (planned)
- [ ] Capacitor WebView wrapper
- [ ] Native filesystem open/save
- [ ] Pen pressure via Android MotionEvent
- [ ] Multi-touch gestures
- [ ] Offline service worker

---

## File Format

### Top-level (Rnote ≥0.14)
```json
{
  "version": "0.14.2",
  "data": {
    "engine_snapshot": {
      "document": { "config": {...}, "x": 0, "y": 0, "width": ..., "height": ... },
      "camera": { "offset": [0,0], "size": [800,600], "zoom": 1.0 },
      "stroke_components": [{"value":null,"version":0}, {"value":{...},"version":1}, ...],
      "chrono_components": [{"value":null,"version":0}, {"value":{"t":5,"layer":{...}},"version":1}, ...],
      "chrono_counter": 663
    }
  }
}
```

### Key structures
- `stroke_components`: SlotMap array — position = key index, `value: null` = deleted
- `chrono_components`: SecondaryMap — same indexing, `{t, layer}` per stroke
- `Transform.affine`: Flat 9-el array `[m11..m33]`, translation at [6],[7]
- `Color`: `{r,g,b,a}` floats 0–1, sRGB
- All floats rounded to 3 dp

## Dependencies

| Package | Purpose | When |
|---|---|---|
| `pako` | Gzip decompress (and compress for save) | v1+ |
| `zustand` | Vanilla state management | v1+ |
| `svelte` | UI components | v1+ |
| `roughjs` | Sketchy shape/brush rendering | v1+ |

## Project Structure
```
web/
├── src/
│   ├── main.ts
│   ├── types/rnote.ts + engine.ts
│   ├── engine/camera.ts + strokes.ts + hitTest.ts + transform.ts
│   ├── store/documentStore.ts + cameraStore.ts + selectionStore.ts
│   ├── renderers/ (9 files)
│   ├── formats/rnote/ (decompress + parse)
│   ├── utils/ (color + geometry)
│   └── components/ (App + CanvasStage + ConfigPanel)
├── static/examples/
└── SPEC.md + CONTEXT.md + CODE_GUIDE.md + CAMERA.md
```

## Bundle
~180 KB (gzipped ~59 KB)
