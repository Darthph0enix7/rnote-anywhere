# Rnote Web Client - Project Context

This file is the **single source of truth** for understanding this project at a glance.
When starting a new session, read this file first.

## What Is This Project?

A **client-side web viewer** for `.rnote` note-taking files. No server needed.
The app decompresses gzip'd JSON, parses the Rnote engine snapshot, and renders
all strokes/backgrounds on an HTML5 canvas.

## Where Is This Project?

```
/home/adam/rnote/web/     ← you are here
/home/adam/rnote/         ← upstream Rnote Rust source (reference for formats)
/home/adam/rnote/docs/    ← schema reference and architecture docs
```

## What's The Current Status?

**Phase 0 ✅ COMPLETE** — Core infrastructure fully implemented and tested.

### What Phase 0 Delivers

| Feature | Status | Details |
|---|---|---|
| Canvas stage | ✅ | Full-screen HTML5 Canvas2D with mouse/touch pan + scroll zoom |
| 4 document layouts | ✅ | fixed_size, continuous_vertical, semi_infinite, infinite |
| Per-layout navigation | ✅ | Centering, wall-clamping, free-pan — matches Rnote's Camera model |
| Zoom-to-cursor | ✅ | Pivots from corner/center when doc fits, cursor when overflowing |
| Background renderer | ✅ | All 6 patterns: none/lines/grid/dots/isometric_grid/isometric_dots |
| Direct pattern drawing | ✅ | Patterns aligned to document corner, correct spacing, zoom-stable |
| Document borders | ✅ | Outer border + page separators on ALL layouts (horizontal + vertical) |
| Origin indicator | ✅ | Crosshair at (0,0) in document coordinates |
| Multi-page support | ✅ | Rows + Columns controls, per-layout document bounds computation |
| Config panel | ✅ | Layout, format, orientation, DPI, pattern, colors, size, borders, pages |
| Reactive stores | ✅ | Zustand vanilla (no React peer dep), subscribed Svelte components |
| Default document | ✅ | Hardcoded infinite A3 with dots for immediate testing |

### Current Architecture

```
src/
├── types/
│   ├── rnote.ts          # Color, Background, PatternStyle, Layout, etc.
│   └── engine.ts         # Document, Camera, Format, EngineSnapshot
├── engine/
│   └── camera.ts         # clampOffset (per-layout), zoomCenter, docToScreen/screenToDoc
├── store/
│   ├── documentStore.ts  # Document + config CRUD, rows/cols, computeDocBounds
│   └── cameraStore.ts    # panBy, zoomTo, centerOnDocument, resizeTo
├── renderers/
│   ├── BackgroundRenderer.ts  # Direct pattern drawing, visible-area culling
│   ├── Renderer.ts            # Orchestrator: clear → fill → background → borders
│   └── index.ts
├── formats/rnote/
│   ├── decompress.ts     # pako.ungzip wrapper
│   └── parse.ts          # JSON.parse + version check
├── utils/
│   ├── color.ts          # Color → CSS rgba/hex
│   └── geometry.ts       # Vec2, Aabb math
└── components/
    ├── App.svelte        # Toolbar + main area layout
    ├── CanvasStage.svelte # Canvas with pan/zoom/touch + store subscriptions
    └── ConfigPanel.svelte # Live document settings UI
```

### Next: Phase 1 (Stroke Rendering)

1. Load real `.rnote` files (pako decompress + JSON parse) — parser scaffold exists
2. Implement BrushStroke renderer (Smooth style first)
3. Implement ShapeStroke renderer (rect, ellipse, line, polygon, etc.)
4. Viewport culling optimization (skip strokes outside visible area)

## Tech Stack

| Layer | Technology | Why |
|---|---|---|
| Build | Vite + TypeScript | Fast HMR, strict types |
| Canvas | Native Canvas2D | Phase 0 renderer; Konva reserved for Phase 2 editing |
| State | Zustand (vanilla) | Minimal boilerplate, no React peer dep |
| Rendering | Canvas2D direct draw | Patterns drawn directly (no createPattern artifacts) |
| Decompression | pako | 1-line gzip inflate |
| UI | Svelte 5 (runes) | Lightweight, compiles to vanilla JS |

## Core Files To Understand First

1. `CONTEXT.md` — this file
2. `CAMERA.md` — camera/navigation system in detail
3. `SPEC.md` — what we're building and what's in/out of scope
4. `CODE_GUIDE.md` — how the codebase is organized
5. `ARCHITECTURE.md` — why each technology choice was made
6. `../docs/schema-reference.md` — the exact JSON format of .rnote files
7. `src/types/rnote.ts` — TypeScript types mirroring the JSON schema
8. `src/engine/camera.ts` — clampOffset, zoomCenter, docToScreen/screenToDoc
9. `src/components/ConfigPanel.svelte` — live document settings UI

## Key Architectural Decisions

- Zustand vanilla (`createStore`) instead of React-zustand — avoids React peer dep
- Canvas2D direct draw instead of `createPattern()` — avoids tiling artifacts at zoom
- Per-layout clamping matches Rust `Camera::surface_mins_maxs()` + `set_offset()`
- Viewer-specific centering for fixed_size/continuous_vertical (Rust app doesn't center)
- DPI is metadata only — does not affect visual pixel dimensions
- Patterns drawn with visible-area culling for performance
- Pattern rendering skipped when `zoom < 0.15` (sub-pixel noise prevention)

## Rendering Pipeline

```
CanvasStage.draw()
  → documentStore.subscribe() triggers redraw on doc change
  → cameraStore.subscribe() triggers redraw on camera change
  → Renderer.renderDocument(ctx, doc, offset, zoom, canvasW, canvasH)
      1. Clear canvas
      2. Fill chrome colour (#f6f5f4)
      3. BackgroundRenderer.drawBackground()
         a. Solid fill (bg.color)
         b. Direct pattern drawing (lines/grid/dots/isometric) aligned to doc corner
            Visible-area culling, sub-pixel skip at zoom < 0.15
      4. BackgroundRenderer.drawDocumentBorders()
         a. Outer document rectangle
         b. Horizontal page separators (every formatHeight)
         c. Vertical page separators (every formatWidth, when docW > formatWidth)
         d. Origin indicator crosshair at (0,0)
      [ Future: 5. Sort + render visible strokes ]
```

## Type Naming Convention

All TypeScript interfaces in `src/types/` use the **exact camelCase** field names
as documented in `../docs/schema-reference.md`. For example:
- JSON `"stroke_width"` → TS `stroke_width: number`
- JSON `"pattern_size"` → TS `pattern_size: [number, number]`
- JSON `"pressure_curve"` → TS `pressure_curve: PressureCurve`

This ensures the deserialized JSON objects directly satisfy our TypeScript types
without any key mapping layer.

## How To Run

```bash
# Node/npm are available at:
export PATH="$HOME/.nvm/versions/node/v22.22.3/bin:$PATH"

cd /home/adam/rnote/web
npm install          # Install dependencies
npm run dev          # Start dev server on :5173
npm test             # Run vitest
npm run build        # Production build
npx svelte-check     # Type-check Svelte + TypeScript

# Or use the start script:
./start.sh
```

**Access URLs:**
- Local: `http://localhost:5173/`
- Tailscale: `http://serverlocal:5173/` or `http://100.122.163.25:5173/`

## Known Limitations (Phase 0)

- Isometric patterns (`isometric_grid`, `isometric_dots`) are functional but may not
  match Rnote's exact rendering — the Rust app uses proper hexagonal math while
  our implementation uses simplified triangle patterns
- No stroke rendering yet (Phase 1)
- No file loading from real `.rnote` files (parser scaffold exists)
- DPI stored as metadata but not yet used for export/import

## Upstream Reference

The upstream Rnote Rust source lives at `/home/adam/rnote/`. Key files:

| What | Where |
|---|---|
| Stroke types | `crates/rnote-engine/src/strokes/` |
| Style options | `crates/rnote-compose/src/style/` |
| Shape types | `crates/rnote-compose/src/shapes/` |
| Pen path | `crates/rnote-compose/src/penpath/` |
| JSON serialization | `crates/rnote-compose/src/serialize.rs` |
| File format | `crates/rnote-engine/src/fileformats/rnoteformat/` |
| Camera + clamping | `crates/rnote-engine/src/camera.rs` |
| Document model | `crates/rnote-engine/src/document/mod.rs` |
| Document config | `crates/rnote-engine/src/document/config.rs` |
| Format (DPI, size) | `crates/rnote-engine/src/document/format.rs` |
| Background renderer | `crates/rnote-engine/src/document/background.rs` |
| Schema reference | `docs/schema-reference.md` |
