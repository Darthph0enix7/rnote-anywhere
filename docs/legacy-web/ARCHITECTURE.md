# Architecture Decision Records

## ADR-001: Canvas library choice (Konva vs raw Canvas2D vs PixiJS)

**Decision**: Konva

**Rationale**: 
- Phase 1 needs a canvas rendering layer. Phase 2 needs hit-testing for stroke selection.
- Konva provides hit-testing, layering, transform management, and event handling built-in.
- Raw Canvas2D would require re-implementing all of this from scratch.
- PixiJS is WebGL-based (overkill for 2D note rendering, worse text rendering).
- Konva is mature, well-documented, and has TypeScript types.
- Performance tradeoff is acceptable: Konva's abstraction layer adds minimal overhead for typical note files (< 1000 strokes).

**Consequences**: 
- Konva must be imported (~50KB gzipped). 
- All rendering goes through Konva's Stage/Layer/Shape API rather than direct Canvas2D calls.
- Future editing features (selection, transformation) benefit directly from Konva's built-in hit regions and transformers.

## ADR-002: State management (Zustand vs Redux vs Jotai)

**Decision**: Zustand

**Rationale**:
- Minimal boilerplate. A document store is just `create((set, get) => ({ ... }))`.
- Scales from simple viewer state to complex editor state without restructure.
- No provider wrapping, no action dispatchers, no middleware complexity.
- Works with Svelte via direct subscription or Svelte stores.
- TypeScript support is excellent.

**Consequences**:
- Store is a plain JS object. No immutable update ceremony.
- Can be accessed outside components (e.g., in renderers).

## ADR-003: Rough rendering (rough.js vs custom implementation)

**Decision**: rough.js directly

**Rationale**:
- Rnote's Rust `roughr` crate is a port of the JavaScript `rough.js` library.
- Using `rough.js` in JS gives visually identical output to what the Rust engine produces when given the same seed and parameters.
- No need to port the random seeder, hachure algorithm, or fill style logic.
- rough.js is ~60KB gzipped, acceptable for our bundle target.

**Consequences**:
- Seed values stored in `RoughOptions.seed` can be passed directly to `rough.js` generator for reproducible sketches.
- `FillStyle` enum values map 1:1 to rough.js fill styles.

## ADR-004: UI framework (Svelte vs React vs Vanilla)

**Decision**: Svelte

**Rationale**:
- Phase 1 needs minimal UI (just a canvas and a file picker). Svelte's overhead is near-zero.
- Phase 2 needs toolbar, sidebar, modals. Svelte's reactive bindings make this straightforward.
- Svelte compiles to vanilla JS - no virtual DOM diffing overhead on canvas updates.
- Less boilerplate than React for simple components.
- Vite + Svelte plugin is well-supported and fast.

**Consequences**:
- Component files use `.svelte` extension.
- Reactive state uses `$:` syntax or Svelte 5 runes.
- Konva interop is via `onMount` + DOM refs (no framework-specific Konva library needed).

## ADR-005: SVG rendering approach for VectorImage strokes

**Decision**: Inject SVG strings directly into the DOM, not Canvas

**Rationale**:
- Browsers have near-perfect SVG renderers. Re-implementing in Canvas would introduce rendering differences.
- VectorImage strokes already contain complete SVG data. We just need to wrap it in a positioned container.
- SVG elements support zoom/transform via CSS, matching Rnote's affine `Transform`.
- Performance concern: large/complex SVGs can be slow. We mitigate by only injecting visible strokes (viewport culling).

**Consequences**:
- VectorImage strokes are DOM elements, not Canvas drawings. They coexist with the Konva canvas via absolute positioning.
- For export/save-back, we can extract the SVG data from the DOM elements.

## ADR-006: File format handling (pako + JSON.parse)

**Decision**: pako for gzip decompression, native JSON.parse for deserialization

**Rationale**:
- `.rnote` files are gzip-compressed JSON. The decompression is a 1-line pako call.
- JSON.parse is native and fast. No schema validation library needed for Phase 1.
- Type safety comes from TypeScript interfaces in `src/types/`.
- Migration is handled in `src/formats/rnote/migrate.ts` (currently a no-op for `maj0min13`).

**Consequences**:
- No runtime validation of the JSON structure. corrupted files will throw parse errors.
- Future: consider adding JSON schema validation for better error messages.

## ADR-007: Text rendering approach

**Decision**: Canvas text rendering (fillText/strokeText) for Phase 1, with System fonts

**Rationale**:
- TextStroke stores `font_family`, `font_size`, `font_weight`, `font_style`, `color`, and `alignment`.
- Canvas 2D context supports all these properties directly.
- For MVP: use system fonts (serif, sans-serif, monospace) as fallbacks. Most Rnote files use system fonts.
- For Phase 2: load embedded fonts or use Google Fonts CDN for exact matching.

**Consequences**:
- Text may render with slightly different metrics across browsers/OS.
- `ranged_text_attributes` (bold/italic/underline/color spans) require multi-run text layout, deferred to polish pass.
- `max_width` text wrapping uses Canvas `measureText()` for width calculation.