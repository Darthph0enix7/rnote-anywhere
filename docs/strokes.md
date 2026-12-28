# Strokes and content model

This document describes strokes in the upstream desktop sources in `crates/` (Rnote 0.14.2). The shared engine ports them to `engine/crates/ink-engine/src/strokes` and adds the Heavy Oil Bristles texture (`strokes/bristles.rs`).

Strokes represent drawable content. A stroke is one of five variants:

- `BrushStroke`
- `ShapeStroke`
- `TextStroke`
- `VectorImage`
- `BitmapImage`

Core enum: `crates/rnote-engine/src/strokes/stroke.rs`.

All strokes implement:

- `Content`: export and image generation interface.
- `Drawable`: draw to `piet`/`cairo`.
- `Shapeable`: bounds and hitboxes.
- `Transformable`: translate/rotate/scale.

## BrushStroke

File: `crates/rnote-engine/src/strokes/brushstroke.rs`.

Fields:

- `path: PenPath`
- `style: Style` (smooth/rough/textured)
- `hitboxes: Vec<Aabb>` (cached)

Rendering strategy:

- If bounds are small, stroke width is large relative to bounds, or
  stroke is translucent, the stroke is rendered as a single image.
- Otherwise, each segment is rendered as a separate image.

This improves interactive drawing: new segments can append images via
`append_rendering_last_segments`.

Hitboxes:

- Generated from `PenPath::hitboxes()` and expanded by stroke width.

## ShapeStroke

File: `crates/rnote-engine/src/strokes/shapestroke.rs`.

Fields:

- `shape: Shape` (from rnote-compose)
- `style: Style`
- `hitboxes: Vec<Aabb>` (cached)

Hitboxes are derived from shape hitboxes and expanded by stroke width.

## TextStroke

File: `crates/rnote-engine/src/strokes/textstroke.rs`.

Fields:

- `text: String`
- `transform: Transform` (affine)
- `text_style: TextStyle`

`TextStyle` includes:

- `font_family`, `font_size`, `font_weight`, `font_style`.
- `color`.
- `max_width` (used for wrapping and selection).
- `alignment`.
- `ranged_text_attributes`: a list of per-range attributes.

Text cursor and selection rely on `piet`'s text layout. Many helper
functions handle cursor movement, selection, and attribute updates. The
typewriter pen uses these APIs.

## VectorImage

File: `crates/rnote-engine/src/strokes/vectorimage.rs`.

Fields:

- `svg_data: String` (SVG fragment).
- `intrinsic_size: Vector2<f64>`.
- `rectangle: Rectangle` (bounds + transform).

Key behavior:

- `gen_svg()` wraps the SVG data in a root with `viewBox` and applies
  the rectangle transform.
- `draw()` renders via `Svg::gen_image()` because piet cannot render
  SVG directly.
- `gen_images()` always generates full images; partial rendering is
  too expensive.

Vector images can also be created from PDF pages using hayro SVG
conversion.

## BitmapImage

File: `crates/rnote-engine/src/strokes/bitmapimage.rs`.

Fields:

- `image: Image` (pixel buffer + rect).
- `rectangle: Rectangle` (transform and bounds).

The `Image` itself holds raw pixel data (RGBA premultiplied) and a
rectangle that is used to draw the image.

## Content trait

File: `crates/rnote-engine/src/strokes/content.rs`.

The `Content` trait defines:

- `gen_svg()`: export to SVG (defaults to cairo-based drawing).
- `gen_images()`: generate bitmap images for rendering.
- `draw_highlight()`: selection highlight drawing.
- `update_geometry()`: update cached geometry (hitboxes).

The default `gen_images()` uses a single image for full or partial
viewport intersection. Brush and vector images override this to be more
efficient.

## Stroke layers and defaults

`Stroke::extract_default_layer()` returns:

- Brush/Shape/Text -> `UserLayer(0)`.
- Vector/Bitmap -> `Image`.

This influences rendering order via `ChronoComponent`.

## Xournal++ conversion notes

`Stroke::from_xoppstroke`, `from_xoppimage`, and `from_xopptext` convert
Xournal++ input to Rnote strokes, handling DPI conversion and pressure
normalization.

Export to Xournal++ uses bitmap conversion for shapes, text, and images
if needed. See `crates/rnote-engine/src/strokes/stroke.rs`.
