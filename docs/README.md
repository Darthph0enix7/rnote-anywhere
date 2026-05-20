# Rnote internals docs

These docs capture Rnote internals needed to build a native client-side
renderer/editor (no server-side rendering). They are based on the current
Rust code and are meant to be read alongside it.

If you are porting, start with `docs/file-format.md` and
`docs/engine.md`, then proceed to strokes, compose, and rendering.

## Index
- `docs/file-format.md` - .rnote container, JSON schema, migrations.
- `docs/engine.md` - Engine core, tasks, snapshots, and document lifecycle.
- `docs/store.md` - StrokeStore ECS model, rendering cache, history, ordering.
- `docs/strokes.md` - Stroke variants, geometry, text model, image strokes.
- `docs/compose.md` - rnote-compose primitives: pen paths, shapes, styles.
- `docs/pens.md` - Pen event model and pen state machines.
- `docs/rendering.md` - Rendering pipeline, images, SVG, background tiles.
- `docs/import-export.md` - Import/export pipeline (rnote, xopp, pdf).
- `docs/ui-cli.md` - UI/CLI entrypoints and how they use the engine.
- `docs/web-native-notes.md` - Porting notes for a web-native renderer/editor.
- `docs/schema-reference.md` - JSON schema reference with concrete examples for every serialized type.

## Conventions
- Paths are repo-relative, e.g. `crates/rnote-engine/src/engine/mod.rs`.
- Coordinate space is document space unless stated otherwise.
- Floating point values are serialized with rounding in several places.
  See `docs/file-format.md` for details.
