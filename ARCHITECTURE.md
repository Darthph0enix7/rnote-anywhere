# Architecture

## Pattern Overview

**Overall:** Layered Rust workspace with a shared composition crate (`rnote-compose`), a core engine crate (`rnote-engine`) built on an ECS stroke store and pen state machines, two thin frontends (`rnote-ui` GTK4 app, `rnote-cli`), and a browser-only TypeScript port (`web/`) that mirrors the engine's data model on Canvas2D.

**Key Characteristics:**
- **ECS stroke store**: `StrokeStore` treats `StrokeKey` slotmap entries as entities with typed components (`stroke`, `trash`, `selection`, `chrono`, `render`) — see `crates/rnote-engine/src/store/mod.rs`.
- **Pen state machines**: each pen (`brush`, `eraser`, `selector`, `shaper`, `typewriter`, plus tools) implements `PenBehaviour`, consumes `PenEvent`s, mutates the store, and returns `EventResult` + `WidgetFlags` change notifications.
- **Versioned file formats**: `.rnote` files deserialize through per-major-version modules (`maj0min13.rs`, `maj0min9.rs`, ...) with migrations, gzip-compressed JSON.
- **Snapshot-based persistence and undo**: `EngineSnapshot` captures document + store + camera + config; undo/redo pushes/pops `HistoryEntry` records of `Arc`-shared component maps.
- **Async task channel**: `EngineTaskSender`/`EngineTaskReceiver` (`crates/rnote-engine/src/engine/mod.rs`) carry background work (zoom-with-timeout, stroke image regeneration, typewriter cursor blink) out of the event loop.
- **Web port mirrors the schema**: `web/src/types/*.ts` mirror the Rust serde JSON schema 1:1; Zustand vanilla stores replace the engine, Canvas2D renderers replace piet-cairo.

## Layers

**rnote-compose:**
- Purpose: Geometry and drawing building blocks — pen paths, shapes, styles, builders, transforms, colors, constraints, pen events.
- Location: `crates/rnote-compose/src/`
- Contains: `penpath/` (`element.rs`, `segment.rs`), `shapes/` (line, rectangle, ellipse, polygon, polyline, quadbez, cubbez, arrow, `shapeable.rs`), `builders/` (simple/curved/modeled pen path builders + per-shape builders), `style/` (smooth, rough, textured submodules), `transform/` (`transformable.rs`), `color.rs`, `constraints.rs`, `penevent.rs`, `eventresult.rs`, `serialize.rs`, `splitorder.rs`, `ext.rs`, `utils.rs`.
- Depends on: nalgebra, parry2d-f64, kurbo, roughr/rough_piet, serde.
- Used by: `rnote-engine` (and through it `rnote-ui`/`rnote-cli`).

**rnote-engine:**
- Purpose: Core logic — `Engine` entry point, `StrokeStore`, `Document`/`Camera`, pens, stroke variants, file formats, import/export, rendering, tasks, audio.
- Location: `crates/rnote-engine/src/`
- Contains: `engine/` (`mod.rs` Engine + EngineView/EngineViewMut, `config.rs`, `snapshot.rs`, `import.rs`, `export.rs`, `rendering.rs`, `animation.rs`, `strokecontent.rs`, `visual_debug.rs`), `store/` (ECS components + `keytree.rs`), `strokes/` (5 stroke variants + `content.rs` + `resize.rs`), `pens/` (state machines + `pensconfig/`), `document/` (config, format, layout, background), `fileformats/` (`rnoteformat/` versioned modules + `xoppformat.rs`), `camera.rs`, `svg.rs`, `image.rs`, `snap.rs`, `selectioncollision.rs`, `widgetflags.rs`, `tasks.rs`, `audioplayer.rs` (`ui` feature only), `data/` (fonts, typewriter/brush/marker sounds).
- Depends on: `rnote-compose`, gtk4 + piet-cairo + cairo-rs + librsvg/usvg (rendering), serde + slotmap + rayon + smol/futures.
- Used by: `rnote-ui`, `rnote-cli`; conceptually mirrored by `web/`.

**rnote-cli:**
- Purpose: Headless frontend for validating, importing, exporting, creating, and thumbnail-rendering `.rnote` files; drives CI file-compatibility tests.
- Location: `crates/rnote-cli/src/`
- Contains: `cli.rs` (clap `Command` enum: `test`, `import`, `export`, `create`, `thumbnail`), `validators.rs`, `create.rs`, `import.rs`, `export.rs`, `test.rs`, `thumbnail.rs`.
- Depends on: `rnote-engine` (with `cli` feature), `rnote-compose`, clap, smol, anyhow.
- Used by: CI via `just test-file-compatibility` (runs `rnote-cli test` over `misc/file-tests/*.rnote`).

**rnote-ui:**
- Purpose: GTK4/libadwaita desktop application.
- Location: `crates/rnote-ui/src/`
- Contains: `main.rs`, `app/` (`RnApp` + `appactions.rs`), `appwindow/` (`RnAppWindow`, actions, appsettings), `canvas/` (`RnCanvas` — `input.rs` pointer/pen event handling, `canvaslayout.rs`, `imexport.rs`), `canvaswrapper.rs`, `penssidebar/` (per-pen config pages), `settingspanel/`, `workspacebrowser/` (file rows, workspaces bar, actions), `dialogs/`, `colorpicker/`, `strokewidthpicker/`, `groupediconpicker/`, `iconpicker.rs`, `penpicker.rs`, `mainheader.rs`, `overlays.rs`, `sidebar.rs`, `strokecontentpaintable.rs`, `strokecontentpreview.rs`, `filetype.rs`, `globals.rs`, `env.rs`, `config.rs.in`, `boxed.rs`, `utils.rs`; resources in `crates/rnote-ui/data/ui/*.ui` + `style.css`, icons, screenshots; translations in `crates/rnote-ui/po/`.
- Depends on: `rnote-engine` (with `ui` feature), GTK4 + libadwaita.
- Used by: end users; builds the `rnote` binary via meson.

**web (rnote-web):**
- Purpose: Zero-server, browser-only port — a viewer/editor for `.rnote` files. Four tools: Select, Brush, Eraser, Shaper. All rendering is Canvas2D.
- Location: `web/src/`
- Contains: `types/` (`rnote.ts`, `engine.ts` mirroring the Rust JSON schema; `Background` carries an optional `pattern_width` web extension absent from the Rust schema), `engine/` (pure logic, no rendering: `camera.ts`, `strokes.ts` merge/sort/bounds, `transform.ts`, `eraser.ts`, `hitTest.ts`, `constraints.ts`, `builders/`), `store/` (Zustand vanilla stores: `documentStore.ts`, `cameraStore.ts`, `historyStore.ts`, `selectionStore.ts`, `toolStore.ts`, `brushStore.ts`, `eraserStore.ts`, `shaperStore.ts`, `imageStore.ts`), `renderers/` (per-stroke-type Canvas2D renderers + `Renderer.ts` orchestrator + `BackgroundRenderer.ts`; textured-brush prototype engines in `texturedPrototypes.ts`, selected from the BrushBar ⚙ popover), `formats/rnote/` (`decompress.ts`, `parse.ts`, `save.ts`), `components/` (Svelte 5 shell: `App.svelte`, `CanvasStage.svelte`, tool bars (`BrushBar.svelte`, `EraserBar.svelte`, `ShaperBar.svelte`), `ConfigPanel.svelte`), `utils/` (`color.ts`, `geometry.ts`).
- Depends on: Svelte 5, Zustand, pako (gzip), rough.js (sketchy rendering). Konva is a declared dependency but unused — rendering is raw Canvas2D.
- Used by: browsers; standalone Vite dev server (`web/index.html`, `web/vite.config.ts`, `web/start.sh`).
- Self-documentation: `web/CONTEXT.md` (complete behavioral + technical doc, v2.2 Shaper), `web/ARCHITECTURE.md` (ADRs), `web/TESTING_PLAN.md` (manual test plan: UI map, phase tests, combination matrix), `web/docs/` (8 numbered docs), `web/SPEC.md`, `web/CODE_GUIDE.md`, `web/CAMERA.md`.

## Data Flow

**Pen input → store mutation (desktop):**
1. Pointer/keyboard events from `crates/rnote-ui/src/canvas/input.rs` become `PenEvent`s (with optional `ShortcutKey`).
2. `Engine::handle_pen_event` (`crates/rnote-engine/src/engine/mod.rs`) dispatches to the active pen's `handle_event` via the `PenBehaviour` trait (`crates/rnote-engine/src/pens/penbehaviour.rs`).
3. The pen state machine mutates `StrokeStore` components (inserting/updating `Stroke` + `ChronoComponent`/`RenderComponent`) and returns `EventResult<()>` with propagation + `WidgetFlags`.
4. `Engine` coalesces widget changes; the UI redraws only what the flags mark dirty.
5. Rendering: `EngineView` → per-stroke `gen_images`/`gen_svg` (`crates/rnote-engine/src/strokes/content.rs`) → cached in `RenderComponent` → drawn via `StrokeContentPaintable` (`crates/rnote-ui/src/strokecontentpaintable.rs`) with piet-cairo.

**Save/load (desktop + CLI):**
1. Load: bytes → `RnoteFile::load_from_bytes` (`crates/rnote-engine/src/fileformats/rnoteformat/mod.rs`) → gzip decompress → version extraction + dispatch (`VersionReq` matches on the wrapper version) → versioned module parse (maj0min13, maj0min9, maj0min6, maj0min5patch9, maj0min5patch8) with chained `try_from` migrations → `EngineSnapshot` → `Engine::load_snapshot`.
2. Save: `Engine::take_snapshot` → `EngineSnapshot::save_as_bytes` → gzip-compressed JSON with the `rnotefile_wrapper` envelope.

**Undo/redo:**
- `Engine::record` (`crates/rnote-engine/src/engine/mod.rs`) pushes a `HistoryEntry` — `Arc`-shared `SlotMap`/`SecondaryMap` component maps + `chrono_counter` — onto the store's history; `undo`/`redo` swap the current entry in place. See `crates/rnote-engine/src/store/mod.rs`.

**Engine tasks:**
- Background work travels over `EngineTaskSender`/`EngineTaskReceiver` (`crates/rnote-engine/src/engine/mod.rs`): `UpdateStrokeWithImages`, `AppendImagesToStroke`, `BlinkTypewriterCursor`, `Zoom`, `Quit`. `crates/rnote-engine/src/tasks.rs` provides the `PeriodicTaskHandle` spawner (used for the typewriter cursor blink in `crates/rnote-engine/src/pens/typewriter/mod.rs`).

**Web pipeline (file → screen):**
1. File bytes → `pako.ungzip` (`web/src/formats/rnote/decompress.ts`) → `parse()` (`web/src/formats/rnote/parse.ts`, handles flat + wrapper + legacy wrapper layouts) → `documentStore.loadFromBytes` (`web/src/store/documentStore.ts`).
2. `engine/strokes.ts` merges `stroke_components` + `chrono_components` into z-ordered `MergedStroke`s with precomputed bounds; `imageStore` holds bitmap/vector image payloads referenced by short `_imgRef` stubs.
3. `renderDocument` (`web/src/renderers/Renderer.ts`) clears, fills the document background (`#f6f5f4`), composites cached static canvases (background + committed strokes), culls to the viewport, applies the camera transform, and dispatches each visible stroke to its per-type renderer.
4. Editing: gestures in `web/src/components/CanvasStage.svelte` → tool stores/builders (`web/src/engine/builders/`) → `documentStore` CRUD → `historyStore` (100-entry undo/redo with smart image-aware cloning).

## Key Abstractions

**Engine, EngineView, EngineViewMut:**
- Purpose: Central state holder (document, store, camera, config, penholder, animation, task channels) and the only public mutation surface for frontends; views expose read-only/mutable borrows without the penholder.
- Location: `crates/rnote-engine/src/engine/mod.rs`
- Pattern: Struct-of-parts with `engine_view!` / `engine_view_mut!` macros; `Engine` is not `Send`, so frontends own it on the UI thread.

**StrokeStore (ECS):**
- Purpose: Owns all stroke state; entities are `StrokeKey`s, components are typed secondary maps; systems are methods grouped by component.
- Location: `crates/rnote-engine/src/store/mod.rs` + `stroke_comp.rs`, `trash_comp.rs`, `selection_comp.rs`, `chrono_comp.rs`, `render_comp.rs`, `keytree.rs`
- Pattern: slotmap `SlotMap`/`SecondaryMap` with `Arc`-shared values; serialized as `stroke_store` in the file format.

**Stroke enum + Content trait:**
- Purpose: The five stroke variants (BrushStroke, ShapeStroke, TextStroke, VectorImage, BitmapImage) share rendering/image/SVG behavior through the `Content` trait.
- Location: `crates/rnote-engine/src/strokes/stroke.rs`, `crates/rnote-engine/src/strokes/content.rs`, `crates/rnote-engine/src/strokes/resize.rs`
- Pattern: Tagged enum with trait dispatch; each variant has its own module (`brushstroke.rs`, `shapestroke.rs`, `textstroke.rs`, `vectorimage.rs`, `bitmapimage.rs`).

**Pen / PenBehaviour / PenHolder:**
- Purpose: Pens are state machines over `PenEvent` streams; `PenHolder` owns one instance per pen mode and routes events.
- Location: `crates/rnote-engine/src/pens/penbehaviour.rs`, `pens/penholder.rs`, `pens/penmode.rs`, `pens/shortcuts.rs`; pens in `pens/brush.rs`, `eraser.rs`, `selector/`, `shaper.rs`, `typewriter/`, `tools/` (laser, offsetcamera, verticalspace, zoom); config in `pens/pensconfig/`.
- Pattern: Trait `PenBehaviour: DrawableOnDoc` with `handle_event(&mut self, event, ...) -> EventResult`; per-pen config structs with `PenStyle` variants.

**Document + Camera:**
- Purpose: `Document` is the page geometry (position, size, layout, format, background, config); `Camera` is the view transform into document space (offset, zoom, rotation, scale factor).
- Location: `crates/rnote-engine/src/document/mod.rs`, `crates/rnote-engine/src/camera.rs`
- Pattern: Plain serializable structs (`document` JSON key); transform math via nalgebra.

**EngineSnapshot + Snapshotable:**
- Purpose: Immutable capture of engine state for save/load, undo/redo, and autosave.
- Location: `crates/rnote-engine/src/engine/snapshot.rs`
- Pattern: Trait `Snapshotable` with `extract_snapshot_data()` / `restore_from_snapshot_data()`; `EngineSnapshot` bundles document, store, camera, and config.

**File format traits + versioned modules:**
- Purpose: `FileFormatLoader`/`FileFormatSaver` abstract file IO; `XmlLoadable`/`XmlWritable`/`ToXmlAttributeValue`/`FromXmlAttributeValue` support the `.xopp` format.
- Location: `crates/rnote-engine/src/fileformats/mod.rs`, `fileformats/rnoteformat/` (mod.rs + maj0min13.rs, maj0min9.rs, maj0min6.rs, maj0min5patch9.rs, maj0min5patch8.rs), `fileformats/xoppformat.rs`
- Pattern: Trait objects per format; version-specific modules with `VersionedFile`-style serde and migration steps.

**Shape / Shapeable / Style / Transform:**
- Purpose: Compose-level geometry — the `Shape` tagged enum (line, rectangle, ellipse, polygon, polyline, quadbez, cubbez, arrow), styling options (smooth/rough/textured), and affine transforms.
- Location: `crates/rnote-compose/src/shapes/`, `crates/rnote-compose/src/style/`, `crates/rnote-compose/src/transform/`
- Pattern: `Shapeable` trait over `Shape`; `Transformable` trait over affine transforms; styles are serde-enum tagged (`smooth`, `rough`, `textured`).

**Web stores:**
- Purpose: Replace the engine on the client — one Zustand vanilla store per concern (document, camera, history, selection, tool, brush, eraser, shaper, image).
- Location: `web/src/store/`
- Pattern: Zustand `createStore` (vanilla, no React); document store exposes CRUD + undo/redo + eraser apply; history store owns the 100-entry undo stack with smart cloning that shares image references.

## Entry Points

**rnote-ui (`rnote` binary):**
- Location: `crates/rnote-ui/src/main.rs`
- Triggers: `just run-ui`, meson-installed desktop entry; `main()` sets up tracing, env, i18n, then runs `RnApp` (`crates/rnote-ui/src/app/mod.rs`), which builds `RnAppWindow` → `RnCanvasWrapper` → `RnCanvas`.
- Responsibilities: Wire GTK widgets to `Engine` calls; translate GTK events into `PenEvent`s; render engine content via `StrokeContentPaintable`; file IO through `workspacebrowser/` + `dialogs/` + `canvas/imexport.rs`.

**rnote-cli (`rnote-cli` binary):**
- Location: `crates/rnote-cli/src/main.rs`
- Triggers: `just run-cli`, CI `just test-file-compatibility`.
- Responsibilities: clap subcommands (`test`, `import`, `export` with sub-formats, `create`, `thumbnail`) driving the engine headlessly with `smol::block_on`.

**web:**
- Location: `web/src/main.ts`
- Triggers: `npm run dev` (Vite, `web/start.sh`), static hosting of `web/dist`.
- Responsibilities: Mount `App.svelte`; the app renders `CanvasStage.svelte` (canvas + gesture handling + previews) and tool bars; file loading via `<input>`/URL in `documentStore`.

## Error Handling

**Strategy:** Fail-closed with typed errors — `anyhow::Result` + `Context` throughout the engine and CLI for load/save/import/export; `thiserror` for task errors; UI shows dialogs for user-facing failures; versioned file loading errors on unknown/malformed versions rather than guessing.

- CLI: `main() -> anyhow::Result<()>`, `{e:?}` debug logging on failure.
- UI: `glib::ExitCode` from `main`; error dialogs in `crates/rnote-ui/src/dialogs/`.
- Web: stores expose `error: string | null` (e.g. `documentStore.ts`); `parse()` throws on non-object JSON; there is no runtime schema validation — corrupted files throw parse errors (see `web/ARCHITECTURE.md` ADR-006).

## Cross-Cutting Concerns

**Logging:** `tracing` + `tracing-subscriber` with env-filter; `RUST_LOG` configured in the `justfile` (`rnote=debug, rnote-cli=debug, rnote-engine=debug, rnote-compose=debug`); `setup_tracing()` in `crates/rnote-ui/src/main.rs`.

**Caching:** `RenderComponent` caches generated images and (UI feature) `gtk4::gsk::RenderNode`s per stroke; web uses static offscreen canvases (background + committed strokes), a memoized `getMergedStrokes`, and an LRU-300 SVG path cache in `web/src/renderers/ShapeStrokeRenderer.ts`.

**Storage:** `.rnote` = gzip-compressed versioned JSON (`rnotefile_wrapper`); `EngineSnapshot` is the serialized unit. App settings live in GSettings (schema generated from `crates/rnote-ui/src/config.rs.in` by meson). Web has no persistence yet — `web/src/formats/rnote/save.ts` exists but save is known-broken (see `web/CONTEXT.md` §8).

**Concurrency:** smol + futures channels (`mpsc`/`oneshot`) for engine tasks; `blocking` for file IO; rayon for parallel export/rendering; `RwLock`-protected `EngineConfig`.

**i18n:** gettext-rs with `crates/rnote-ui/po/` catalogs; meson `i18n` module; translation updates via `.github/workflows/update-translations.yml`.

**Rendering:** piet-cairo over cairo-rs for stroke rendering; librsvg/usvg for SVG; the `image` crate for bitmaps; `AudioPlayer` (`rodio`) for pen sounds (engine `ui` feature).

**Further reading:** per-module internals live in `docs/` — `docs/engine.md`, `docs/store.md`, `docs/file-format.md`, `docs/strokes.md`, `docs/compose.md`, `docs/pens.md`, `docs/rendering.md`, `docs/import-export.md`, `docs/ui-cli.md`, `docs/schema-reference.md`, `docs/web-native-notes.md`.
