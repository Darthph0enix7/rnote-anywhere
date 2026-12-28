# UI and CLI entrypoints

This document describes the upstream desktop UI and CLI entrypoints in `crates/` (Rnote 0.14.2). The web and Android apps have their own entry points; see `docs/web/ARCHITECTURE.md` and `docs/android/ARCHITECTURE.md`.

This document summarizes how the UI and CLI entrypoints use the engine.

Key files:
- `crates/rnote-ui/src/main.rs`
- `crates/rnote-cli/src/main.rs`

## UI entrypoint

The GTK UI entrypoint is in `crates/rnote-ui/src/main.rs`.

- Sets up tracing, environment, i18n, and gresources.
- Constructs `RnApp` and starts `app.run()`.
- Re-exports the main UI types (app, window, canvas, etc.).

The UI owns the engine instance and connects GTK events to `Engine` APIs
for pen events, rendering, and file operations.

## CLI entrypoint

The CLI entrypoint is in `crates/rnote-cli/src/main.rs`.

- Uses `smol::block_on` to run the async CLI handler.
- CLI is not yet a stable interface.

The CLI uses `EngineSnapshot::load_from_rnote_bytes` and export APIs to
run file compatibility tests and generate exports and thumbnails.
