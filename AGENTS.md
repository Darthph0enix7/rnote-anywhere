# AGENTS

## Build + run (Meson/just)
- Create the build dir with `just setup-dev` (debug, `-Dprofile=devel`) or `just setup-release`; both target `_mesonbuild`.
- Build via `just build` and run with `just run-ui` / `just run-cli` (expects `_mesonbuild/target/debug/...`).

## Dependencies + tooling
- Install system deps with `just prerequisites` (Fedora/Debian only).
- Use `just prerequisites-dev` for dev tools; it installs cargo-nextest/cargo-edit/cargo-deny and wires the pre-commit hook unless `ci=true`.

## Checks (mirror CI)
- CI order: `just fmt-check` -> `just build` -> `just install` -> `just test` -> `just test-file-compatibility` -> `just lint` (lint is allowed to fail).
- `just test` assumes cargo-nextest; without it `meson compile cargo-test` fails.
- File-compat test runs `rnote-cli test` over `misc/file-tests/*.rnote`.

## Formatting
- `just fmt-check` runs `cargo fmt --check` and `meson format` on `meson.build` files; use `just fmt` to apply.

## Architecture map
- `crates/rnote-compose`: drawing primitives and render helpers.
- `crates/rnote-engine`: core logic + file formats + pens + store.
- `crates/rnote-ui`: GTK4/libadwaita app; key types are `RnApp`, `RnAppWindow`, `RnCanvas`.
- `crates/rnote-cli`: CLI frontend; used by file-format compatibility tests.
- `docs/`: Rust internals docs + `RNOTE_FEATURE_SPEC.md` (full feature spec) + `WEB_V2_STARTER_BRIEF.md` (greenfield Web v2 handoff) + `legacy-web/` (v1 docs/fixtures; code archived at git tag `archive/web-v1`).

## Runtime gotcha
- GSettings schema mismatch (`Settings schema ... does not contain a key`) means an old schema is installed; run `just install` or set `GSETTINGS_SCHEMA_DIR=<prefix>/share/glib-2.0/schemas`.
