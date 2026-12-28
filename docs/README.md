# Documentation

This repository is a fork of desktop Rnote 0.14.2. It keeps the original desktop sources in `crates/` as the behavioural reference and adds two apps on a reimplemented Rust engine in `engine/`:

- `web/`: the web app, Svelte 5 and TypeScript with a Canvas2D renderer.
- `android/`: the Android app, Kotlin and Jetpack Compose.

The new engine writes and reads the same `.rnote` format as desktop Rnote. Its crates are `ink-compose`, `ink-engine`, `ink-text`, `ink-export`, `ink-pdf`, `ink-transfer`, `ink-android`, `ink-web` and `ink-web-transfer`.

## Getting started

- `BUILDING.md`: building the engine, the web app, the Android app and the upstream desktop sources.
- `CONTRIBUTING.md`: how to contribute.
- `MAINTAINING.md`: release and maintenance notes.
- `AGENTS.md`: short development notes for coding agents.

## Architecture

- `ARCHITECTURE.md`: the four parts of the repository and how the engine is shared.
- `STRUCTURE.md`: directory layout and where things live.
- `docs/web/ARCHITECTURE.md`: design of the web app.
- `docs/android/ARCHITECTURE.md`: design of the Android app.
- `docs/web/MOTION.md`: animation times and curves used by both apps.
- `engine/README.md`: the new engine in `engine/` and its rules.

## New engine (`engine/`)

The new engine is a separate Cargo workspace. It has no GTK, Cairo or GLib dependency and draws through platform-neutral draw lists.

| Crate | Purpose |
|---|---|
| `engine/crates/ink-compose` | Geometry, pen paths, shape builders, styles. A port of upstream `crates/rnote-compose` |
| `engine/crates/ink-engine` | Document, store, history, pens, file formats, drawing protocol |
| `engine/crates/ink-text` | Text layout with `parley`, bundled fonts |
| `engine/crates/ink-export` | Export to PDF, SVG, Xournal++ and raster images |
| `engine/crates/ink-pdf` | PDF page import as SVG or bitmap |
| `engine/crates/ink-transfer` | Shared import and export code |
| `engine/crates/ink-android` | JNI bindings for the Android app |
| `engine/crates/ink-web` | wasm-bindgen bindings for the web app |
| `engine/crates/ink-web-transfer` | wasm-bindgen bindings for import and export |

Build and test commands for the engine are in `engine/README.md`.

## Web app (`web/`)

- `docs/web/ARCHITECTURE.md`: parts, threads, drawing, storage and build steps.
- `docs/web/DIVERGENCES.md`: intended differences from desktop Rnote 0.14.2.
- `docs/web/VERIFIED_FINDINGS.md`: checked facts about the file format and behaviour.
- `docs/web/COVERAGE.md`: feature coverage checklist against desktop Rnote.
- `docs/web/MOTION.md`: animation values.

## Android app (`android/`)

- `docs/android/ARCHITECTURE.md`: parts, threads, drawing, input, files and limits of version 0.1.3.

## File format

- `docs/file-format.md`: `.rnote` container, wrapper, version migration chain and serialization precision. Written for the upstream desktop sources in `crates/`; the engine in `engine/` implements the same format.
- `docs/schema-reference.md`: JSON examples for every serialized type in an `.rnote` file (upstream reference in `crates/`).
- `docs/web/VERIFIED_FINDINGS.md`: corrections checked against the fixtures and the upstream source.
- `misc/file-tests/`: older `.rnote` fixtures for the compatibility tests.
- `misc/examples/example.rnote`: a real note used by tests and comparison scripts.

## Upstream desktop reference (`crates/`)

These documents describe the original desktop Rnote 0.14.2 sources in `crates/`. They are kept because the new engine is a port of that code and because desktop Rnote remains the reference for behaviour. They are not documentation of the new engine in `engine/` unless a file says so.

- `docs/engine.md`: engine core, snapshots, tasks and document lifecycle.
- `docs/store.md`: `StrokeStore` ECS model, rendering cache, history and ordering.
- `docs/strokes.md`: stroke variants, geometry, text model and image strokes.
- `docs/compose.md`: `rnote-compose` primitives, builders and styles.
- `docs/pens.md`: pen event model and pen state machines.
- `docs/rendering.md`: rendering pipeline, images, SVG and background tiles.
- `docs/import-export.md`: import and export pipeline (`.rnote`, `.xopp`, PDF).
- `docs/ui-cli.md`: GTK UI and CLI entrypoints.
- `docs/schema-reference.md`: JSON schema reference with examples.
- `docs/RNOTE_FEATURE_SPEC.md`: feature and UX specification reference for desktop Rnote, with notes on app additions.

## Conventions

- Paths are relative to the repository root unless stated otherwise.
- Coordinate space is document space unless stated otherwise.
- Floating point values are rounded on serialization in several places. See `docs/file-format.md`.
