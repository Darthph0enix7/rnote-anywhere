# Codebase Structure

## Directory Layout

```
rnote/
├── crates/                     # Rust workspace (Cargo.toml at repo root)
│   ├── rnote-compose/          # Geometry/drawing primitives, shapes, styles, builders
│   ├── rnote-engine/           # Core engine: store, pens, strokes, file formats, rendering
│   ├── rnote-cli/              # Headless CLI frontend (test/import/export/create/thumbnail)
│   └── rnote-ui/               # GTK4/libadwaita desktop app
├── web/                        # Browser-only TypeScript/Svelte port (separate npm project)
│   ├── src/                    # types/, engine/, store/, renderers/, formats/, components/
│   ├── docs/                   # Numbered web-port docs (01-architecture-overview.md ...)
│   ├── static/examples/        # Sample .rnote files
│   ├── index.html              # Vite entry HTML
│   ├── vite.config.ts          # Vite config
│   ├── svelte.config.js        # Svelte config
│   ├── tsconfig.json           # TypeScript config
│   ├── package.json            # npm scripts: dev/build/preview/check/test/lint
│   ├── start.sh                # Dev-server launcher (nvm Node + vite --host)
│   ├── ARCHITECTURE.md         # ADRs (Konva/Zustand/rough.js/Svelte/...)
│   ├── CONTEXT.md              # Complete behavioral + technical doc (v2.2 Shaper)
│   ├── CODE_GUIDE.md           # Web code style guide
│   ├── CAMERA.md               # Camera transform notes
│   ├── TESTING_PLAN.md         # Manual test plan: UI map, phase tests, combination matrix
│   └── SPEC.md                 # Port spec
├── docs/                       # Rust internals docs (read alongside the code)
│   ├── file-format.md          # .rnote container, JSON schema, migrations
│   ├── engine.md               # Engine core, tasks, snapshots, document lifecycle
│   ├── store.md                # StrokeStore ECS model, rendering cache, history, ordering
│   ├── strokes.md              # Stroke variants, geometry, text model, image strokes
│   ├── compose.md              # rnote-compose primitives
│   ├── pens.md                 # Pen event model and pen state machines
│   ├── rendering.md            # Rendering pipeline, images, SVG, background tiles
│   ├── import-export.md        # Import/export pipeline (rnote, xopp, pdf)
│   ├── ui-cli.md               # UI/CLI entrypoints and engine usage
│   ├── web-native-notes.md     # Porting notes for a web-native renderer/editor
│   └── schema-reference.md     # JSON schema reference with examples
├── misc/                       # Non-build assets
│   ├── assets/                 # Badges (flathub, liberapay, paypal, windows)
│   ├── drawings/               # Sample drawings (png/svg)
│   ├── file-tests/             # Legacy-version .rnote files for compat tests
│   ├── screenshots-archive/    # Old screenshots
│   ├── screenshots-pages/      # Page screenshots + example .rnote files
│   └── building/               # Platform build notes (macos, windows)
├── build-aux/                  # Build helper scripts + git hooks
│   ├── cargo_build.py          # Cargo build script invoked by meson
│   ├── inno_build.py           # Windows Inno Setup installer build
│   └── git-hooks/pre-commit.hook
├── .github/                    # CI workflows + issue templates
│   └── workflows/              # ci.yml, dist.yml, nightly.yml, release-windows.yml, ...
├── .config/                    # nextest.toml
├── Cargo.toml                  # Workspace manifest (4 crates, shared deps)
├── Cargo.lock
├── meson.build                 # Meson top-level build (cargo + resources + i18n)
├── meson_options.txt           # ui/cli/profile/ci build options
├── justfile                    # Task runner: setup-dev, build, run-ui, run-cli, test, ...
├── BUILDING.md                 # Build instructions
├── CONTRIBUTING.md             # Contribution guide
├── MAINTAINING.md              # Maintainer guide
├── README.md
├── AGENTS.md                   # Agent-oriented build/test/check summary
├── deny.toml                   # cargo-deny config
├── typos.toml                  # typos config
├── rustfmt.toml                # Empty (defaults)
└── rnote.code-workspace        # VS Code workspace file
```

## Directory Purposes

**`crates/rnote-compose/`** (drawing primitives):
- Purpose: Reusable geometry + styling building blocks with no engine dependencies.
- Contains: `src/penpath/` (elements/segments), `src/shapes/`, `src/builders/`, `src/style/` (smooth/rough/textured), `src/transform/`, `src/color.rs`, `src/constraints.rs`, `src/penevent.rs`, `src/serialize.rs`, `src/splitorder.rs`.
- Key files: `src/lib.rs` (module map + re-exports), `src/shapes/shape.rs` (`Shape` enum), `src/style/mod.rs` (`Style`), `src/transform/transformable.rs`.

**`crates/rnote-engine/`** (core):
- Purpose: Everything domain-specific: stroke storage, pens, document/camera, formats, rendering.
- Contains: `src/engine/` (Engine + config/snapshot/import/export/rendering/animation/strokecontent), `src/store/` (ECS components), `src/strokes/`, `src/pens/`, `src/document/`, `src/fileformats/`, plus `src/camera.rs`, `src/svg.rs`, `src/image.rs`, `src/tasks.rs`, `src/audioplayer.rs`; `data/` (fonts, sounds).
- Key files: `src/engine/mod.rs` (Engine — main entry), `src/store/mod.rs` (StrokeStore), `src/lib.rs` (public API), `src/fileformats/rnoteformat/maj0min13.rs` (current format version).

**`crates/rnote-cli/`** (headless frontend):
- Purpose: Drive the engine from the command line; also the file-compatibility test harness.
- Contains: one module per subcommand.
- Key files: `src/cli.rs` (clap `Command`), `src/test.rs`, `src/thumbnail.rs`, `src/export.rs`, `src/import.rs`, `src/create.rs`.

**`crates/rnote-ui/`** (desktop app):
- Purpose: GTK4/libadwaita frontend: windows, canvas, sidebars, dialogs, settings.
- Contains: `src/canvas/` (input, layout, import/export), `src/penssidebar/`, `src/appwindow/`, `src/app/`, `src/settingspanel/`, `src/workspacebrowser/`, `src/dialogs/`, `src/colorpicker/`, `src/strokewidthpicker/`; `data/ui/` (`.ui` XML + `style.css`), `data/icons/`, `po/` (translations).
- Key files: `src/main.rs`, `src/canvas/input.rs` (GTK → `PenEvent` bridge), `src/strokecontentpaintable.rs`.

**`web/`** (browser port):
- Purpose: Client-side viewer/editor for `.rnote` files; mirrors the engine's data model.
- Contains: `src/types/` (schema mirror), `src/engine/` (pure logic), `src/store/` (Zustand), `src/renderers/` (Canvas2D), `src/formats/rnote/` (decompress/parse/save), `src/components/` (Svelte).
- Key files: `src/components/CanvasStage.svelte` (gestures + previews, the largest component), `src/store/documentStore.ts` (load/CRUD/undo), `src/renderers/Renderer.ts` (render orchestration), `src/formats/rnote/parse.ts` (format layout handling).

**`docs/`** (internals docs):
- Purpose: Deep-dive reference for the Rust engine, written to be read alongside the code; the starting point for any port.
- Key files: `README.md` (index + reading order), `file-format.md`, `engine.md`, `store.md`, `schema-reference.md`.

**`misc/`** (non-build assets):
- Purpose: Test fixtures and marketing/screenshot assets.
- Key files: `file-tests/*.rnote` (compat fixtures consumed by `just test-file-compatibility`), `screenshots-pages/*.rnote`.

## Key File Locations

**Entry Points:** `crates/rnote-ui/src/main.rs` (desktop `rnote` binary) · `crates/rnote-cli/src/main.rs` (CLI binary) · `web/src/main.ts` (web app mount)
**Configuration:** `Cargo.toml` (workspace + shared deps) · `meson.build` + `meson_options.txt` (build options: `ui`, `cli`, `profile`, `ci`) · `justfile` (task runner) · `crates/rnote-ui/src/config.rs.in` (GSettings schema template) · `web/vite.config.ts` + `web/tsconfig.json` (web tooling) · `.config/nextest.toml` (test runner)
**Core Logic:** `crates/rnote-engine/src/engine/mod.rs` (Engine) · `crates/rnote-engine/src/store/mod.rs` (StrokeStore ECS) · `crates/rnote-engine/src/strokes/stroke.rs` (Stroke variants) · `crates/rnote-compose/src/lib.rs` (primitives) · `web/src/store/documentStore.ts` + `web/src/engine/strokes.ts` (web equivalents)
**Tests:** Rust unit tests co-located as `#[cfg(test)]` modules in `crates/*/src` (run with `just test` / cargo-nextest) · file-compat fixtures in `misc/file-tests/` (run with `just test-file-compatibility` → `rnote-cli test`) · vitest configured in `web/` (`npm run test`); first suite is `web/src/renderers/texturedPrototypes.test.ts` — add new tests co-located with `web/src` sources
**CI:** `.github/workflows/ci.yml` (fmt-check → build → install → test → file-compat → lint), plus `dist.yml`, `nightly.yml`, `release-windows.yml`, `test-report.yml`, `update-translations.yml`

## Naming Conventions

**Files:** Rust uses snake_case (`brushstroke.rs`, `penholder.rs`); module files are `mod.rs`; GTK resource files are lowercase kebab (`appwindow.ui`, `strokecontentpreview.ui`); web TypeScript uses camelCase for modules and PascalCase for classes/components (`documentStore.ts`, `BrushStrokeRenderer.ts`, `ShaperBuilders.ts`); Svelte components are PascalCase (`CanvasStage.svelte`).
**Directories:** crates use kebab-case (`rnote-compose`); source subdirectories group by feature (`pens/`, `strokes/`, `store/`, `canvas/`, `dialogs/`); versioned format code lives in `maj0min<N>.rs` modules under `fileformats/rnoteformat/`.
**Types:** Rust types are PascalCase with `Rn` prefix for GTK objects (`RnCanvas`, `RnAppWindow`, `RnPensSideBar`); serde tags are snake_case (`brushstroke`, `stroke_store`, `engine_snapshot`); web types mirror the serde tags 1:1 (`BrushStroke`, `ShapeStroke`, `TextStroke`, `VectorImage`, `BitmapImage`).
**Tests:** Rust `#[cfg(test)] mod tests` in each source file; web `*.test.ts` co-located with source (vitest configured; first suite: `web/src/renderers/texturedPrototypes.test.ts`).

## Where to Add New Code

**New pen (desktop):** `crates/rnote-engine/src/pens/<pen>.rs` — implement `PenBehaviour` (`penbehaviour.rs`), add config to `pens/pensconfig/`, wire style variants into `PenStyle`, add a settings page in `crates/rnote-ui/src/penssidebar/` and register the page in `RnPensSideBar`.
**New stroke type:** `crates/rnote-engine/src/strokes/<stroke>.rs` — implement the `Content` trait (`strokes/content.rs`), add the variant to `Stroke` in `strokes/stroke.rs` with serde tag, add resize handling in `strokes/resize.rs`, then a renderer in `web/src/renderers/` + type in `web/src/types/` for the web port.
**New shape:** `crates/rnote-compose/src/shapes/<shape>.rs` — implement `Shapeable`, add the variant to `Shape` (`shapes/shape.rs`), add a builder in `crates/rnote-compose/src/builders/`; on the web: add the builder to `web/src/engine/builders/ShaperBuilders.ts`, renderers in `web/src/renderers/ShapeStrokeRenderer.ts`, transform cases in `web/src/engine/transform.ts`, bounds cases in `web/src/engine/strokes.ts` (7-step guide in `web/CONTEXT.md` §4).
**New file format version:** `crates/rnote-engine/src/fileformats/rnoteformat/maj0min<N>.rs` — model the layout, implement load/save + migration from the previous version, and bump the version dispatch in `fileformats/rnoteformat/mod.rs`.
**New UI widget:** `crates/rnote-ui/src/<widget>.rs` with its `.ui` XML in `crates/rnote-ui/data/ui/`; compile resources via meson; add translations to `crates/rnote-ui/po/`.
**New CLI subcommand:** module in `crates/rnote-cli/src/` + variant in `Command` in `crates/rnote-cli/src/cli.rs`.
**New web tool:** store in `web/src/store/`, tool logic in `web/src/engine/`, UI in `web/src/components/`, wire the gesture switch in `CanvasStage.svelte`; document behavior in `web/CONTEXT.md`.
**Shared utilities:** `crates/rnote-compose/src/utils.rs` / `crates/rnote-engine/src/utils.rs` (Rust), `web/src/utils/` (web).
**Tests:** Rust — co-located `#[cfg(test)]` modules; file-compat — add `.rnote` fixtures to `misc/file-tests/`; web — vitest is configured in `web/package.json`; add `*.test.ts` co-located with the source in `web/src/` (first suite: `web/src/renderers/texturedPrototypes.test.ts`).
