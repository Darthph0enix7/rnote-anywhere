# Web v2 engine

The portable core: documents, tools, geometry and file format. It is compiled to WASM for the browser and later to a native library for Android.

| Crate | Purpose |
|---|---|
| `crates/ink-compose` | Geometry, pen-path and shape builders, styles. A port of upstream `crates/rnote-compose` 0.14.2 |

## Rules

- No Cairo, Pango, GLib or GTK. Drawing is recorded as commands (`ink-compose/src/scene.rs`) and replayed by the platform.
- The engine never reads a clock. Callers pass the time in (`ink-compose/src/time.rs`).
- Dependency versions match upstream. `Cargo.lock` started as a copy of the upstream lockfile.
- Intended behaviour changes against upstream are listed in `docs/web-v2/DIVERGENCES.md`.

## Commands

Nothing needs to be installed on the host; builds run in Docker.

```sh
tools/engine/run.sh cargo nextest run
tools/engine/run.sh cargo clippy --all-targets -- -D warnings
tools/engine/run.sh cargo check --target wasm32-unknown-unknown
tools/engine/run.sh cargo check --target aarch64-linux-android
```

## Licence

GPL-3.0-or-later, like Rnote, from which `ink-compose` is derived. Copyright of the original code belongs to The Rnote Authors.
