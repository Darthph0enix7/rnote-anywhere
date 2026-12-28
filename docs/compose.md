# rnote-compose primitives

This document describes the upstream `crates/rnote-compose` crate (Rnote 0.14.2). The shared engine's port lives in `engine/crates/ink-compose`.

The `rnote-compose` crate provides geometry, styles, and builder
utilities shared by the engine and UI.

Key files:
- `crates/rnote-compose/src/lib.rs`
- `crates/rnote-compose/src/penpath/*`
- `crates/rnote-compose/src/shapes/*`
- `crates/rnote-compose/src/style/*`
- `crates/rnote-compose/src/transform/*`

## PenPath

`PenPath` represents pen input as a start element plus a list of
segments. It can be transformed and converted to Bezier paths for
rendering and hit testing.

Files: `penpath/mod.rs`, `penpath/element.rs`, `penpath/segment.rs`.

- `Element`: position (`pos`) and pressure (`pressure`, 0..1).
- `Segment`: `LineTo`, `QuadBezTo`, `CubBezTo`.
- Serialization rounds vector components to 3 decimals.

Hitboxes:

- PenPath hitboxes are computed by splitting each segment into smaller
  line segments and bounding them (`no_subsegments_for_segment_len`).

## Shapes

Shapes are high-level geometry primitives used by the Shaper pen.
See `shapes/shape.rs` for the `Shape` enum and individual shape files
for details:

- Line, Arrow, Rectangle, Ellipse, QuadraticBezier, CubicBezier,
  Polyline, Polygon.

Shapes implement `Shapeable` (bounds, hitboxes, outline) and
`Transformable`.

## Styles

`Style` is an enum of three variants:

- `Smooth(SmoothOptions)`
- `Rough(RoughOptions)`
- `Textured(TexturedOptions)`

See `style/mod.rs`.

### SmoothOptions

File: `style/smooth/smoothoptions.rs`.

Fields:

- `stroke_width` (rounded to 3dp)
- `stroke_color`, `fill_color`
- `pressure_curve` (const/linear/sqrt/etc.)
- `line_style` (solid, dotted, dashed variants)
- `line_cap` (straight/rounded)

`SmoothOptions` maintains a precomputed `piet::StrokeStyle` for speed.
Deserialization uses a precursor struct to rebuild this field.

### RoughOptions

File: `style/rough/roughoptions.rs`.

Fields:

- `stroke_color`, `fill_color`
- `stroke_width` (rounded)
- `fill_style` (solid/hachure/zigzag/etc.)
- `hachure_angle` (rounded)
- `seed` (optional for reproducible randomness)

Rough shapes add a fixed bounds margin (`ROUGH_BOUNDS_MARGIN`).

### TexturedOptions

File: `style/textured/texturedoptions.rs`.

Fields:

- `seed`
- `stroke_width` (rounded)
- `stroke_color`
- `density` (rounded)
- `distribution` (dot distribution mode)
- `pressure_curve`

## Transform

`Transform` wraps an `na::Affine2<f64>` and provides:

- translate/rotate/scale helpers
- AABB transformation
- SVG transform attribute output (`matrix(a b c d e f)`)

File: `transform/mod.rs`.

## Serialization helpers

`serialize.rs` provides rounding and base64 helpers used throughout the
format:

- `f64_dp3` for scalar values.
- `na_vector2_f64_dp3` for vectors.
- `na_affine2_f64_dp3` for transforms.
- `sliceu8_base64` for raw bytes.

These are critical for consistent `.rnote` output.
