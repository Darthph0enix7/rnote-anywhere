# Rendering pipeline

This document describes rendering in the upstream desktop sources in `crates/` (Rnote 0.14.2). The shared engine records drawing as platform-neutral commands (`engine/crates/ink-compose/src/scene.rs`, encoded in `engine/crates/ink-engine/src/protocol.rs`) and each app replays them; see `docs/web/ARCHITECTURE.md` and `docs/android/ARCHITECTURE.md`.

Rnote renders strokes by generating bitmap images and caching them per
stroke. SVG is used for export, not for real-time rendering.

Key files:
- `crates/rnote-engine/src/strokes/content.rs`
- `crates/rnote-engine/src/store/render_comp.rs`
- `crates/rnote-engine/src/engine/rendering.rs`
- `crates/rnote-engine/src/image.rs`
- `crates/rnote-engine/src/svg.rs`

## Stroke image generation

`Content::gen_images(viewport, image_scale)` returns either:

- `GeneratedContentImages::Full(Vec<Image>)`
- `GeneratedContentImages::Partial { images, viewport }`

The default implementation renders a single image for full or partial
intersection with the viewport. `BrushStroke` overrides it to split
images per segment; `VectorImage` always renders full.

`image_scale` is based on `Camera::image_scale()` (zoom * scale_factor).

## RenderComponent state

`RenderComponent` stores cached images and state:

- `Complete`: full rendering present.
- `ForViewport(Aabb)`: partial rendering for a viewport.
- `BusyRenderingInTask`: rendering in progress.
- `Dirty`: needs rerendering.

Rendering tasks are spawned using `rayon::spawn` and sent back as
`EngineTask::UpdateStrokeWithImages`.

## Viewport-driven rendering

`StrokeStore::regenerate_rendering_in_viewport_threaded`:

- Extends the viewport by `image::VIEWPORT_EXTENTS_MARGIN_FACTOR`.
- Skips strokes outside the extended viewport.
- Avoids rerendering if the current cached viewport still covers the
  new viewport (with a margin threshold).

This is a key performance strategy for panning/zooming.

## Background rendering

Background is rendered as tiled images based on pattern settings:

- `Background::gen_tile_image()` generates a tile SVG and renders it.
- `Engine::update_background_rendering_current_viewport()` tiles that
  image over the current viewport.

Background patterns are implemented in
`crates/rnote-engine/src/document/background.rs`.

## SVG handling

`Svg` is a lightweight wrapper around SVG strings with bounds.

- `Svg::gen_with_cairo` renders a Cairo context into an SVG surface.
- `Svg::gen_image` uses rsvg to produce a bitmap.
- `Svg::simplify` runs through usvg to normalize and move bounds to
  origin.

SVG is used for export and vector image handling, not for interactive
display.

## Image representation

`Image` holds raw RGBA-premultiplied bytes plus a rectangle transform.

- Stored in `.rnote` files using base64.
- Rendering uses `piet` for drawing to surfaces and GTK render nodes
  in the UI build.

See `crates/rnote-engine/src/image.rs`.
