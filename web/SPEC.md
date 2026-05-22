# Rnote Web Client - SPEC

## 1. Concept & Vision

A **zero-server, client-side web application** that fetches `.rnote` files from any
CORS-accessible URL and renders them faithfully in the browser. Think "PDF viewer,
but for Rnote note-taking files."

**Phase 0 ✅ COMPLETE** (Core infrastructure): Canvas, camera, background rendering, config panel.
**Phase 1** (current): Stroke rendering — load real `.rnote` files and render all stroke types.  
**Phase 2** (future): Full editor with stroke creation, selection, and save-back.

## 2. User Stories

### Phase 0 - Core Infrastructure (COMPLETE ✅)
- [x] Canvas stage with mouse/touch pan and scroll zoom
- [x] Camera math (doc↔screen transforms, per-layout clamping)
- [x] Background renders correctly (color + all 6 patterns: none, lines, grid, dots, isometric_grid, isometric_dots)
- [x] Document borders, page separations, origin indicator
- [x] All 4 document layouts: fixed_size, continuous_vertical, semi_infinite, infinite
- [x] Per-layout navigation (centering, wall clamping, free pan) matching Rnote's Camera model
- [x] Multi-page support with rows/columns controls
- [x] Zoom-to-cursor with per-layout pivot (corner/center/cursor)
- [x] DPI metadata (no visual change)
- [x] Config panel with all document settings
- [x] Reactive Zustand vanilla stores (no React peer dep)

### Phase 1 - Stroke Rendering
- [ ] User opens `index.html?file=https://example.com/notes.rnote` and sees the document rendered
- [ ] User can pan by click-dragging the canvas ✅ (implemented)
- [ ] User can zoom with scroll wheel (pinch-zoom on touch devices) ✅ (implemented)
- [ ] All 5 stroke types render correctly: BrushStroke, ShapeStroke, TextStroke, VectorImage, BitmapImage
- [ ] Strokes render in correct z-order (layer + chronological)
- [ ] Rough-style shapes render using rough.js

### Phase 2 - Editor (future)
- [ ] User can select strokes by clicking
- [ ] User can move, resize, and delete strokes
- [ ] User can draw new brush strokes
- [ ] User can add shape strokes
- [ ] User can add text strokes
- [ ] User can save changes back to a `.rnote` file

## 3. Visual Design

- **Background**: Document background color fills the viewport, pattern tiles overlay it
- **Stroke colors**: Faithful to stored sRGB values (parsed from `{r, g, b, a}` floats 0-1)
- **Rough shapes**: Identical output to rough.js running with the same seed and parameters
- **Text**: Canvas text rendering matching embedded font_family, font_size, font_weight, font_style
- **Smooth strokes**: Variable-width pen paths using canvas bezier curves with pressure-based opacity/width
- **Textured strokes**: Dotted patterns along the pen path using seeded PRNG for reproducibility

## 4. Scope Boundaries

### In Scope (Phase 1)
- Decompress `.rnote` gzip JSON
- Parse all stroke types from the EngineSnapshot
- Render all strokes at correct z-order
- Pan + zoom camera ✅ (implemented)
- Background patterns (all 6 variants) ✅ (implemented)
- Smooth, Rough, and Textured styles for shapes
- Smooth and Textured styles for brush strokes
- Text rendering (base attributes, ranged attributes in polish pass)
- Vector and Bitmap image rendering
- Viewport culling (don't render off-screen strokes)

### Out of Scope (Phase 1)
- Editing strokes
- Adding new strokes
- Saving files
- XOPP import
- PDF import
- Pen pressure input for new strokes

## 5. Technical Constraints

- **No server-side processing** - everything runs in the browser
- **Files loaded via `fetch()`** from any CORS-accessible URL
- **Must work** in Chrome, Firefox, and Safari (desktop)
- **Performance target**: < 500ms to first render for a typical notes file (< 100 strokes)
- **Bundle size target**: < 500KB gzipped (excluding rough.js which is ~60KB)

## 6. File Format Reference

The `.rnote` file is gzip-compressed JSON. The top-level wrapper contains a version
string and an `EngineSnapshot` payload. See `../docs/schema-reference.md` for the
complete JSON schema of every field.

Key structure:
```
.rnote file (gzip)
  └── JSON string
       └── RnoteFileWrapper
            ├── version: "maj0min13"
            └── data: EngineSnapshot
                 ├── document: { config, x, y, width, height }
                 ├── camera: { offset, size, zoom }
                 ├── stroke_components: SlotMap<StrokeKey, Stroke>
                 ├── chrono_components: SecondaryMap<StrokeKey, ChronoComponent>
                 └── chrono_counter: u32
```

## 7. Dependencies

| Package | Purpose |
|---|---|
| `konva` | Canvas rendering layer, hit testing, transform management |
| `pako` | Gzip decompression (1-function wrapper) |
| `roughjs` | Rough/sketchy shape rendering (original JS library that Rust `roughr` was ported from) |
| `zustand` | Minimal state management for document + camera state |
| `svelte` | UI component framework (toolbar, sidebar, file picker) |

## 8. Project Structure

```
web/
├── src/
│   ├── main.ts              # Entry point
│   ├── types/               # TypeScript type definitions (mirror schema-reference.md)
│   │   ├── rnote.ts         # Core types: Color, Transform, Element, Segment, Shape, enums
│   │   ├── engine.ts        # EngineSnapshot, Document, Camera, Format, Background
│   │   └── strokes.ts       # Stroke variants, Style variants, TextStyle
│   ├── formats/             # File format handling
│   │   └── rnote/           # .rnote decompress, parse, migrate
│   ├── store/               # Zustand state (document, camera, tools)
│   ├── renderers/           # Per-stroke-type rendering logic
│   ├── engine/              # Pure math: camera, sorting, bounds
│   ├── components/          # Svelte UI components
│   └── utils/               # Color, geometry, rough.js helpers
├── static/examples/         # Test .rnote files
├── docs/                     # Upstream rnote docs (symlink or copy)
├── SPEC.md                  # This file
├── CODE_GUIDE.md            # How to navigate and modify the codebase
└── ARCHITECTURE.md          # Architecture Decision Records
```