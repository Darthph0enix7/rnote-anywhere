# Architecture

This repository is a fork of desktop Rnote 0.14.2. It contains four parts:

1. The original desktop Rnote sources in `crates/`, kept as the behavioural reference.
2. A reimplemented engine in `engine/`, shared by the web and Android apps.
3. The web app in `web/`.
4. The Android app in `android/`.

The desktop sources build the GTK4 desktop app. The web and Android apps do not use them; they use the new engine in `engine/`.

## The four parts

### Upstream desktop sources (`crates/`)

- `crates/rnote-compose`: geometry, pen paths, shape builders, styles and transforms.
- `crates/rnote-engine`: desktop engine: store, pens, strokes, document, camera, file formats, rendering.
- `crates/rnote-ui`: GTK4 and libadwaita desktop application.
- `crates/rnote-cli`: headless CLI for testing, importing, exporting and thumbnails.

These sources are upstream 0.14.2 and are not modified. They remain the reference for behaviour, sizes, texts and settings. They are built with Meson and `just`; see `BUILDING.md` and `AGENTS.md`.

### New engine (`engine/`)

`engine/` is a separate Cargo workspace. It has no GTK, Cairo, Pango or GLib dependency and builds as a native library for Android and as WebAssembly for the browser.

| Crate | Purpose |
|---|---|
| `engine/crates/ink-compose` | Geometry, pen paths, shape builders and styles. A port of `crates/rnote-compose` |
| `engine/crates/ink-engine` | Document, store, history, pens, camera, file formats and the drawing protocol |
| `engine/crates/ink-text` | Text layout and bundled fonts |
| `engine/crates/ink-export` | Export to PDF, SVG, Xournal++ and raster images |
| `engine/crates/ink-pdf` | PDF page import as SVG or bitmap |
| `engine/crates/ink-transfer` | Shared import and export code |
| `engine/crates/ink-android` | JNI bindings for Android |
| `engine/crates/ink-web` | wasm-bindgen bindings for the browser |
| `engine/crates/ink-web-transfer` | wasm-bindgen bindings for import and export |

The engine is the same in both apps: documents, tools, geometry, history, rendering commands and file format. `engine/README.md` lists the engine rules and build commands. `engine/parity` and `engine/matrix` compare the new engine with the upstream crates.

### Web app (`web/`)

- Svelte 5, TypeScript and Vite.
- Uses the engine as WebAssembly through `ink-web` and `ink-web-transfer`.
- Draws with Canvas2D in `web/src/editor/renderer.ts`.
- Keeps workspaces in the browser's private file system or a folder picked with the File System Access API.
- Loads, saves, imports and exports in workers where possible.

See `docs/web/ARCHITECTURE.md`.

### Android app (`android/`)

- Kotlin and Jetpack Compose, package `com.rnote.android`, version 0.1.3.
- Uses the engine through JNI in `android/app/src/main/java/com/rnote/android/engine/Native.kt`.
- Draws on one Android `View` with 512 px tiles in `android/app/src/main/java/com/rnote/android/canvas`.
- Keeps notes in a private folder or in a folder picked with the Storage Access Framework.
- Minimum Android 10 (API 29).

See `docs/android/ARCHITECTURE.md`.

## How the engine is shared

The engine owns all behaviour. The platform bindings convert types and do nothing else.

- **State:** one engine owns the document, strokes, selection, history, camera and configuration. The apps own the engine on the main thread.
- **Platform-neutral drawing:** strokes are drawn into a scene of generic commands (`engine/crates/ink-compose/src/scene.rs`). The engine encodes the scene as a flat list of numbers (`engine/crates/ink-engine/src/protocol.rs`): commands for save, restore, transform, clip, fill and stroke, followed by path elements. The numbers are a stable protocol.
- **Replay:** the web renderer decodes the list and calls Canvas2D; the Android renderer decodes it and calls Android `Canvas`. Both apps draw tiles of 512 px with two layers: the page below ink, and the ink.
- **Settings:** configuration crosses the boundary as JSON with the field names of desktop Rnote. Unknown fields survive a round trip.
- **Input:** pen samples cross as lists of numbers, with coordinates, pressure and time supplied by the caller. The engine never reads a clock.
- **Android:** the JNI layer passes objects as pointers in a `long`. Kotlin frees each object once and uses an engine on the main thread. Snapshots, pictures, exporters and PDFs may move to other threads.
- **Web:** the wasm-bindgen layer passes stroke keys as `u64` (`BigInt`) and rectangles and samples as arrays. Document and transfer work runs in workers on copies.

## Data flow

### Web

1. Pointer events go to `web/src/editor/input.ts`, which builds pen events and calls the open `Editor`.
2. `Editor` in `web/src/editor/editor.ts` calls the WebAssembly engine.
3. The engine changes the document and returns flags and a draw list for the changed view.
4. `web/src/editor/renderer.ts` redraws affected tiles in slices and replays the live stroke on its own canvas.
5. Loading, saving and export go through workers in `web/src/editor/document-client.ts` and `transfer-client.ts`.
6. Workspace operations go through `web/src/workspace/store.ts` with a private, folder or memory backend.

### Android

1. `CanvasView` translates `MotionEvent`s into pointer events and gives them to `PointerInput`.
2. `Editor` holds one engine and renderer per open note and calls the engine through `Engine`.
3. The renderer draws tiles on background threads and replays the live stroke and overlays in the window on the main thread.
4. Page borders and the origin are drawn over the tiles every frame at the current scale.
5. Notes, workspaces, settings, recovery copies and transfers run on background dispatchers and never read or write files on the main thread.

## Boundaries and rules

- The upstream crates in `crates/` are the reference and are not changed.
- The new engine writes and reads the same `.rnote` format. It is tested against the fixtures in `misc/file-tests/` and `misc/examples/example.rnote`.
- Seeds are `u64` above the safe JavaScript integer range; files are parsed and saved in Rust, not in JavaScript.
- Brush strokes are always drawn with rounded ends; the stored `line_cap` does not change that for brush strokes.
- The eraser ignores text and images, as on desktop.
- The engine clamps the camera; the drawing area does not.
- Pen buttons and their actions live only in the engine configuration under `pens.shortcuts`.
- Intended differences from desktop are listed in `docs/web/DIVERGENCES.md`.

## Further reading

- `STRUCTURE.md`: directory layout.
- `docs/README.md`: documentation index.
- `docs/web/ARCHITECTURE.md`: web app design.
- `docs/android/ARCHITECTURE.md`: Android app design.
- `docs/file-format.md`: `.rnote` container and migrations (written for `crates/`; the same format in `engine/`).
- `engine/README.md`: engine crates and commands.
