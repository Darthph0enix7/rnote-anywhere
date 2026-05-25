# Rnote Web Client — SPEC

## Version History

| Version | Scope | Status |
|---|---|---|
| **v1.1** | Viewer + Selection + Undo/Redo + Save | ✅ |
| **v2.0a** | Eraser pen (trash + split) | ⚠️ Eraser works, save broken, large docs crash |
| **v2.0b** | Brush pen | 🔜 Next |
| **v2.0c** | Shaper pen | 🔜 |
| **v2.0d** | Typewriter pen | 🔜 |
| **v3.0** | Android native app | 🔜 |

---

## v2.0a — Eraser Pen ⚠️

### Implemented
- [x] Trash mode: delete entire brush/shape strokes that touch eraser AABB
- [x] Split mode: cut brush strokes into fragments at intersection points
- [x] Segment hit-testing: per-segment AABB check loosened by stroke_width/2
- [x] ShapeStroke handling: whole-trash in split mode (can't partially split shapes)
- [x] TextStroke/BitmapImage/VectorImage: ignored (matches Rust)
- [x] Eraser UI: style toggle buttons, width spinner (+/-), preset buttons (4/12/24)
- [x] Tool system: select/eraser toggle, E key shortcut
- [x] Red preview rect: proximity = faint (20%), down = bold (63%), zoom-invariant outline
- [x] Cursor hidden when eraser active (preview rect replaces it)
- [x] Undo checkpoint at mouseup only (single undo step per gesture, matches Rust)
- [x] Width range: 1–500, default 12

### Performance optimizations
- [x] Smart history clone (shares image refs, no deep-cloning of base64 strings)
- [x] Image extraction to shared store (reduces live state memory)
- [x] Cached getMergedStrokes (identity-based memoization)
- [x] Lazy array copy in eraser (only copies when something is actually trashed)
- [x] Viewport-aware eraser (skips off-screen strokes, matches Rust)

### Broken
- [ ] **Save**: Downloaded .rnote files fail to open in Rust desktop app ("opening file failed")
  - Format confirmed correct (`rnotefile_wrapper` wrapper + `{value, version}` slotmap entries)
  - Round-trip verification added (re-decompress + re-parse before download)
  - Likely causes: pako.gzip vs flate2 footer mismatch, or edge case in eraser-modified data
- [ ] **Large document loading**: Documents with many pages/images crash the tab
  - Cause: peak memory from holding raw bytes + decompressed JSON + parsed objects
  - Image extraction helps but doesn't solve the 3x peak memory during JSON.parse
  - Needs: Web Worker for parsing, or streaming/chunked JSON parse

---

## v1.1 — Document Viewer ✅

### Viewer
- [x] Load `.rnote` via file picker or `?file=` URL param
- [x] Gzip decompress + JSON parse (handles 3 format variants)
- [x] Pan/zoom with middle-click, Ctrl+scroll, plain scroll
- [x] 4 document layouts with per-layout clamping
- [x] High-DPI canvas (devicePixelRatio)
- [x] Background: 6 patterns + borders + separators + origin
- [x] Config panel: layout, format, DPI, pattern, colors, pages
- [x] All 5 stroke types (Brush, Shape, Text, Bitmap, Vector)
- [x] All 3 brush styles (Smooth, Textured, Rough via rough.js)
- [x] Z-order sorting + viewport culling

### Selection + Manipulation
- [x] 5 selection modes (View, Single, Rect, Lasso, Intersect)
- [x] Shift = multi-select merge
- [x] Dashed selection rect + 4 resize handles + 1 rotate handle
- [x] Adaptive cursor (crosshair/grab/move/resize)
- [x] Lasso/rectangle preview during drag (in camera transform)
- [x] Translate (drag inside bounds)
- [x] Resize (drag corner, Shift = lock ratio, 5% min clamp)
- [x] Rotate (drag rotate handle)
- [x] Delete (Del/Backspace)
- [x] Anti-compounding: mathematical bounds during drag, strokes at mouseup

### Editing Infrastructure
- [x] Undo/Redo (Ctrl+Z, Ctrl+Shift+Z, 100 entries, smart clone)
- [x] Save (.rnote, wrapper format, round-trip verified)
- [x] Image extraction to shared store (memory optimization)
- [x] Loading state indicator

---

## v2.0b — Brush Pen (planned)

- [ ] PenPathModeledBuilder: convert pointer events → smooth variable-width path
- [ ] Pressure curves: linear, sqrt, cbrt, pow2, pow3
- [ ] Brush stroke insertion: new slot in stroke_components + chrono_components
- [ ] Brush style UI: width, color, curve, caps
- [ ] Live preview line during drawing

## v2.0c — Shaper Pen (planned)

- [ ] 13 shape builders (line, arrow, rect, ellipse, bezier, polyline, polygon, etc.)
- [ ] Shape stroke insertion
- [ ] Shape style UI: stroke/fill colors, widths, dash patterns

## v2.0d — Typewriter Pen (planned)

- [ ] Click to place text cursor
- [ ] Keyboard input → TextStroke
- [ ] Font/family/size UI
- [ ] IME support

## v3.0 — Android App (planned)
- [ ] Capacitor WebView, native filesystem, pen pressure, multi-touch, offline SW

---

## File Format
```
.rnote (gzip)
  └── JSON: {
        "rnotefile_wrapper": {
          "version": "0.14.2",
          "data": {
            "engine_snapshot": {
              "document": { config: { format, background, layout }, x, y, width, height },
              "camera": { offset: [x,y], size: [w,h], zoom },
              "stroke_components": [{value: Stroke|null, version: N}],
              "chrono_components": [{value: {t, layer}|null, version: N}],
              "chrono_counter": 123
            }
          }
        }
      }
```

## Dependencies
| Package | Purpose |
|---|---|
| `pako` | Gzip decompress + compress |
| `zustand` | Vanilla state management |
| `svelte` | UI components |
| `roughjs` | Sketchy shape/brush rendering |
