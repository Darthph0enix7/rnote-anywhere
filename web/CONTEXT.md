# Rnote Web Client - Project Context

This file is the **single source of truth** for understanding this project at a glance.
When starting a new session, read this file first.

## What Is This Project?

A **client-side web viewer** for `.rnote` note-taking files. No server needed.
The app decompresses gzip'd JSON, parses the Rnote engine snapshot, and renders
all strokes/backgrounds on an HTML5 canvas using Konva.

## Where Is This Project?

```
/home/adam/rnote/web/     ← you are here
/home/adam/rnote/         ← upstream Rnote Rust source (reference for formats)
/home/adam/rnote/docs/    ← schema reference and architecture docs
```

## What's The Current Status?

**Phase 0 ✅ COMPLETE** — Core infrastructure done.
- Canvas stage with mouse/touch pan and scroll zoom
- Camera math (doc↔screen transforms, per-layout clamping)
- Geometry and color utilities
- Background renderer (all 6 patterns: none/lines/grid/dots/isometric_grid/isometric_dots)
- Document borders, page separations, origin indicator
- Hardcoded default document (infinite A3 with dots)
- Config panel (layout, format, orientation, pattern, colors, sizes, border toggles)
- Zustand vanilla stores (no React peer dep)

**Phase 1 IN PROGRESS** — Stroke rendering.
Next: load real `.rnote` files (pako decompress + JSON parse), then implement
BrushStroke, ShapeStroke, TextStroke, VectorImage, BitmapImage renderers.

## Tech Stack

| Layer | Technology | Why |
|---|---|---|
| Build | Vite + TypeScript | Fast HMR, strict types |
| Canvas | Native Canvas2D | Phase 0 renderer; Konva reserved for Phase 2 editing |
| State | Zustand (vanilla) | Minimal boilerplate, no React peer dep |
| Rendering | Canvas2D + rough.js | Background patterns now; strokes next |
| Decompression | pako | 1-line gzip inflate |
| UI | Svelte | Lightweight, compiles to vanilla JS |

## Core Files To Understand First

1. `SPEC.md` - What we're building and what's in/out of scope
2. `CODE_GUIDE.md` - How the codebase is organized
3. `ARCHITECTURE.md` - Why each technology choice was made
4. `../docs/schema-reference.md` - The exact JSON format of .rnote files
5. `src/types/rnote.ts` - TypeScript types mirroring the JSON schema
6. `src/components/ConfigPanel.svelte` - Live document settings UI

## Key Architectural Decisions

- Konva for canvas (ADR-001) - hit-testing will be needed for editing
- Zustand for state (ADR-002) - simple, scales
- rough.js for rough shapes (ADR-003) - identical to Rust output
- Svelte for UI (ADR-004) - lightweight, compiles away
- SVG injection for VectorImage (ADR-005) - browser SVG is better than Canvas SVG
- pako + JSON.parse for format (ADR-006) - simple and fast
- Canvas fillText for TextStroke (ADR-007) - MVP, polish later

## Rendering Pipeline

```
fetch(.rnote URL)
  → pako.ungzip(compressed bytes)
  → JSON.parse(json string)
  → EngineSnapshot typed object
  → Renderer.render(viewport)
      1. BackgroundRenderer (color + pattern)
      2. Sort strokes by (layer, chrono)
      3. For each visible stroke:
         BrushStrokeRenderer | ShapeStrokeRenderer |
         TextStrokeRenderer | VectorImageRenderer | BitmapImageRenderer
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
```

**Access URLs:**
- Local: `http://localhost:5173/`
- Tailscale: `http://serverlocal:5173/` or `http://100.122.163.25:5173/`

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
| Schema reference | `docs/schema-reference.md` |