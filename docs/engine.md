# Engine core and snapshot model

This document describes the upstream desktop engine in `crates/` (Rnote 0.14.2). The shared engine in `engine/crates/ink-engine` is a port of it; see `engine/README.md` for the new engine.

This document describes the engine core, its snapshot format, and the
main control flow for load/save and task processing.

Key files:
- `crates/rnote-engine/src/engine/mod.rs`
- `crates/rnote-engine/src/engine/snapshot.rs`
- `crates/rnote-engine/src/engine/rendering.rs`

## Engine overview

`Engine` is the core model for a document session. It owns:

- `EngineConfigShared` (shared config). See `engine/config.rs`.
- `Document` (format, background, layout, dimensions). See
  `document/mod.rs`.
- `StrokeStore` (ECS-like store for strokes). See `store/mod.rs`.
- `Camera` (viewport, zoom, offset). See `camera.rs`.
- `PenHolder` (pen state machine and shortcuts). See `pens/penholder.rs`.
- Rendering caches for background and origin indicator (UI feature).
- Task channel for asynchronous rendering and other events.

Engine exposes immutable and mutable views (`EngineView` and
`EngineViewMut`) to reduce borrow complexity in pen handlers and other
modules.

## Engine snapshot

`EngineSnapshot` is the serialized document state for the `.rnote`
format. It is stored inside the `.rnote` file as the `engine_snapshot`
field.

Definition: `crates/rnote-engine/src/engine/snapshot.rs`.

```rust
pub struct EngineSnapshot {
    pub document: Document,
    pub camera: Camera,
    pub stroke_components: Arc<SlotMap<StrokeKey, Arc<Stroke>>>,
    pub chrono_components: Arc<SecondaryMap<StrokeKey, Arc<ChronoComponent>>>,
    pub chrono_counter: u32,
}
```

Notes:
- `stroke_components` holds all strokes (including images and text).
- `chrono_components` holds ordering metadata and layer info.
- `chrono_counter` is a monotonic counter used to assign order.
- `camera` is serialized but only persistent fields are saved (offset,
  size, zoom); transient fields are reset on load.

### Snapshot creation

`Engine::take_snapshot()`:

- Builds a history entry from the store.
- Removes trashed strokes from the snapshot (they are not saved).
- Copies `document`, `camera`, and chrono/stroke data into
  `EngineSnapshot`.

### Snapshot loading

`EngineSnapshot::load_from_rnote_bytes(bytes)`:

- Uses `rnoteformat::RnoteFile::load_from_bytes` to parse and migrate
  the file.
- Deserializes `engine_snapshot` into `EngineSnapshot`.

`Engine::load_snapshot(snapshot)`:

- Replaces `document` and `camera` with snapshot data.
- Imports strokes into `StrokeStore` with
  `StrokeStore::import_from_snapshot`.
- Triggers auto-resize and re-rendering of background and content.

## Engine tasks

The engine uses an internal task channel to process asynchronous work,
primarily rendering.

`EngineTask` variants (see `engine/mod.rs`):

- `UpdateStrokeWithImages`: replace cached images for a stroke.
- `AppendImagesToStroke`: append images (used during brush strokes).
- `BlinkTypewriterCursor`: toggles cursor visibility.
- `Zoom(f64)`: apply permanent zoom after temporary zoom.
- `Quit`: shut down engine task loop.

Tasks are sent from worker threads (`rayon::spawn`) and handled via
`Engine::handle_engine_task`.

## Rendering entry points

Key methods in `engine/rendering.rs`:

- `update_background_rendering_current_viewport()`: rebuild GTK render
  nodes for background tiles and origin indicator.
- `update_content_rendering_current_viewport()`: requests stroke image
  rendering via `StrokeStore::regenerate_rendering_in_viewport_threaded`.
- `update_rendering_current_viewport()`: does both background and
  content.
- `background_rendering_regenerate()`: rebuilds tile image and origin
  indicator image.
- `clear_rendering()`: clears cached images and render nodes.

For a web-native port, these map to tile generation and image cache
updates in your renderer, driven by viewport and zoom changes.

## Camera and coordinates

`Camera` owns:

- `offset`: viewport origin in surface coordinates.
- `size`: viewport size in surface coordinates.
- `zoom`: permanent zoom.
- `temporary_zoom`: transient zoom applied for smooth zooming.
- `scale_factor`: UI scale factor (1.0, 2.0, ...).

Key methods:

- `viewport()`: returns viewport AABB in document coordinates.
- `image_scale()`: zoom * scale_factor used for bitmap rendering.
- `transform()`: affine transform doc->surface.

See `crates/rnote-engine/src/camera.rs` for details.

## Document resizing logic

Document dimensions are updated based on layout mode:

- `FixedSize`: width fixed to format width, height grows by whole pages.
- `ContinuousVertical`: fixed width, height grows to fit content.
- `SemiInfinite`: expands to include viewport (with padding) and
  optionally content; origin anchored at (0,0).
- `Infinite`: expands to include viewport and content in all directions.

See `crates/rnote-engine/src/document/mod.rs` for the layout-specific
resize functions.
