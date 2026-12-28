# Stroke store and ordering

This document describes the upstream desktop stroke store in `crates/` (Rnote 0.14.2). The shared engine keeps the same store model in `engine/crates/ink-engine/src/store`.

`StrokeStore` implements an ECS-like model for strokes. It is central
to editing, selection, rendering, and history.

Key files:
- `crates/rnote-engine/src/store/mod.rs`
- `crates/rnote-engine/src/store/stroke_comp.rs`
- `crates/rnote-engine/src/store/render_comp.rs`
- `crates/rnote-engine/src/store/chrono_comp.rs`

## Components

The store is backed by `slotmap`, keyed by `StrokeKey`. Components:

- `stroke_components`: `SlotMap<StrokeKey, Arc<Stroke>>` (primary data).
- `trash_components`: `SecondaryMap<StrokeKey, TrashComponent>`.
- `selection_components`: `SecondaryMap<StrokeKey, SelectionComponent>`.
- `chrono_components`: `SecondaryMap<StrokeKey, ChronoComponent>`.
- `render_components`: `SecondaryMap<StrokeKey, RenderComponent>`.

Only `stroke_components` and `chrono_components` are serialized in the
engine snapshot; render and selection are rebuilt on load.

## History and undo

`StrokeStore` keeps a history of `HistoryEntry` snapshots
(`stroke_components`, `trash_components`, `chrono_components`,
`chrono_counter`). It uses pointer equality (`Arc::ptr_eq`) to decide
whether state changed.

- `record()`: pushes new history entry (max 100). Truncates redo.
- `undo()/redo()`: replaces current state and rebuilds rtree/render.

## Chronological ordering and layers

`ChronoComponent` contains:

- `t`: monotonic counter.
- `layer`: `StrokeLayer`.

`StrokeLayer` ordering (low to high):

1. `Document` (background/imported document pages).
2. `Image` (bitmap/vector images).
3. `Highlighter`.
4. `UserLayer(n)` (normal strokes; higher `n` is later).

Rendering uses `keys_sorted_chrono()` which sorts first by `layer` then
by `t`.

See `crates/rnote-engine/src/store/chrono_comp.rs`.

## Spatial index (KeyTree)

The store maintains an rtree-backed `KeyTree` for spatial queries.
Strokes must call `update_geometry_for_stroke` after geometric changes
to update the tree.

Functions like `stroke_keys_as_rendered_intersecting_bounds` use
`KeyTree` for efficient filtering.

## Rendering cache

`RenderComponent` caches bitmap images of strokes for the current
viewport. Key points:

- State machine: `Dirty`, `BusyRenderingInTask`, `ForViewport(Aabb)`,
  `Complete`.
- Image generation is done via `Stroke::gen_images` (see `docs/strokes.md`).
- Rendering is regenerated asynchronously in thread pool tasks.
- The cache is invalidated on geometry or style changes by marking
  render components `Dirty`.

See `crates/rnote-engine/src/store/render_comp.rs`.

## Selection and hit testing

Selection and hit testing are based on stroke bounds and hitboxes:

- `strokes_hitboxes_contained_in_path_polygon` and
  `strokes_hitboxes_intersect_path` provide lasso selection.
- `stroke_hitboxes_contain_coord` supports click selection.
- `bounds_for_strokes` and `strokes_bounds` compute bounds for groups.

Hitboxes are computed per stroke (see `docs/strokes.md`).
