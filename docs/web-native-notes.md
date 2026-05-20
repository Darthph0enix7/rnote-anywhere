# Web-native renderer/editor notes

This document captures porting considerations for a native client-side
renderer/editor (e.g., WebGPU/WebGL/Canvas/Android Native) based on the current engine
model.

## Platform Strategy: Web vs. Android Native

When deciding on a client-side architecture to display and edit Rnote files, we recommend starting with a **Web-based client (TypeScript + Canvas 2D / SVG)** rather than an Android-native client first:

1. **Fastest Iteration Cycle:** JSON parsing is native, gzip is a single dependency (`pako`), and the HTML5 Canvas 2D context handles Bezier paths, clipping, line caps, and affine transforms natively with no compile overhead.
2. **Existing Rough Style Libraries:** Rnote uses `roughr` in Rust for rough styling. This is a port of the original JavaScript [rough.js](https://roughjs.com/) library. A web-based client can use `rough.js` directly to get identical, highly-accurate rough rendering out of the box.
3. **SVG Integration:** VectorImage strokes store raw SVG strings. Browsers excel at parsing, transforming, and rendering SVG fragments natively.
4. **Cross-Platform Portability:** Web renders immediately on desktop, mobile, tablets, and can easily be packaged via Capacitor or Cordova into native wrappers.

For a full comparison:
- **Web**: Easiest and fastest path to a read-only renderer and eventual editor.
- **Android Native**: Requires significant boilerplate (Activity lifecycle, gesture detectors, NDK for Rust or complex Kotlin ports of `roughr` / seeded PRNG logic).

---

## First-Step Read-Only Renderer Roadmap

Building a viewer for `.rnote` files requires a pipeline divided into 9 phases:

### Phase 1: File Loading
1. Decompress `.rnote` container using `gzip` (standard decompression).
2. Parse the top-level wrapper identifying the format (e.g., `RnotefileMaj0Min13`).
3. Load the `EngineSnapshot` containing `document`, `camera`, `stroke_components`, and `chrono_components`.

### Phase 2: Background Rendering
1. Fill the viewport background with `background.color`.
2. Generate background pattern tiles based on `background.pattern` (`"none"`, `"dots"`, `"lines"`, `"grid"`, `"isometric_grid"`, `"isometric_dots"`) spaced according to `background.pattern_size` using `background.pattern_color`.

### Phase 3: Stroke Sorting (Z-Ordering)
1. Query all strokes in `stroke_components`.
2. Map each stroke key to its `ChronoComponent` to get its `layer` and chronological sequence `t`.
3. Sort the collection ascending:
   - Primary: `layer` (`Document` < `Image` < `Highlighter` < `UserLayer(n)`)
   - Secondary: `t` (insertion order)

### Phase 4: BrushStroke Rendering
- **Smooth Style**: Traverse the `PenPath`. Each `Element` has `pos` and `pressure`. Apply `pressure_curve.apply(stroke_width, pressure)` to calculate the thickness at each segment. Render the stroke with `stroke_color` and `line_cap`.
- **Textured Style**: Seed the PRNG (using the PCG64 algorithm matching the stored `seed`) to distribute dot patterns along the stroke path, scaling dots according to local thickness.

### Phase 5: ShapeStroke Rendering
Dispatch to corresponding geometry drawers:
- `Line`: `moveTo(start)` -> `lineTo(end)`
- `Arrow`: Draw main stem line + two arrowhead lines calculated relative to stem direction and `stroke_width`.
- `Rectangle`: Apply transformation to the underlying `Cuboid` bounds and draw.
- `Ellipse`: Apply transform and draw ellipse with `radii`.
- `QuadraticBezier` / `CubicBezier` / `Polyline` / `Polygon`: Render standard Bezier control points and path coordinates.
- **Styling**: Render as **Smooth** (solid canvas paths) or **Rough** (dispatching shape geometry to a library like `rough.js` with the corresponding `seed`, `fill_style`, and `hachure_angle`).

### Phase 6: TextStroke Rendering
1. Apply the stored `transform` affine matrix to the canvas.
2. Initialize text rendering parameters using `text_style` (`font_family`, `font_size`, `font_weight`, `font_style`).
3. Handle alignment options (`"start"`, `"center"`, `"end"`, `"fill"`) and wrap to `max_width`.
4. *MVP Simplification*: Render using base attributes; implement full range-based attribute parsing (`ranged_text_attributes`) to style specific word ranges in a later polish pass.

### Phase 7: VectorImage Rendering
1. Load `svg_data` (raw SVG string).
2. Apply `rectangle.transform` and scale/wrap within the target bounding box (viewBox) mapped to `intrinsic_size`.
3. Render by drawing the SVG vector image directly to the graphics context.

### Phase 8: BitmapImage Rendering
1. Decode the base64-encoded `data` field of the embedded `Image` object.
2. Parse raw RGBA premultiplied pixel data (`pixel_width` x `pixel_height`).
3. Apply `rectangle.transform` and draw the bitmap cache inside the canvas context.

### Phase 9: Camera Transform and Viewport Pan/Zoom
1. Global display translation is dictated by: `screen_pos = doc_pos * camera.zoom - camera.offset`.
2. Apply this scaling and offset to the top-level graphics matrix before rendering any stroke.
3. Attach standard wheel zoom and mouse/touch drag listeners to update `camera.zoom` and `camera.offset`.

---

## Data model alignment

The `.rnote` format stores a serialized `EngineSnapshot`:

- Document config and size.
- Camera state (offset, size, zoom).
- Stroke components (all strokes).
- Chronological ordering and layer info.

For a web-native client, you can deserialize the snapshot and build an
equivalent in-memory model without needing any server.

## Rendering architecture to replicate

Rnote's renderer is bitmap-cache based:

- Each stroke can generate bitmap images for the current viewport.
- Images are cached per stroke and regenerated on demand.
- Brush strokes can be rendered per-segment for incremental updates.
- SVG is used for export, not for interactive rendering.

In a web port, consider:

- Keeping a similar per-stroke cache of rasterized tiles.
- Rendering vector strokes directly with GPU when possible, but still
  caching to avoid re-tessellation on every frame.
- Maintaining a viewport-extended cache window like
  `VIEWPORT_EXTENTS_MARGIN_FACTOR` to reduce churn.

## Coordinate spaces

Rnote uses document coordinates for stroke geometry and a camera
transform for display. The camera exposes:

- `viewport()` in document coordinates.
- `transform()` to map doc -> surface (scale + translate).

Porting should preserve this separation to match existing semantics
such as snap-to-grid and document layouts.

## Document layouts

The document can expand with content or with viewport movement:

- Fixed size: page height grows in integer page increments.
- Continuous vertical: height grows to fit content.
- Semi-infinite: origin anchored at (0,0), extends right/bottom.
- Infinite: extends in all directions.

Layout affects camera clamping and snapping.

## Text rendering

Text uses `piet` for layout and stores rich attributes per range.
Porting requires:

- Accurate text shaping (fonts, weights, styles).
- Range-based attributes (color, underline, etc.).
- Cursor and selection layout matching `TextStyle::build_text_layout`.

Consider using a text layout engine that supports per-range attributes
and cursor hit testing (e.g., HarfBuzz via WASM, CanvasText + custom
layout, or a JS text engine).

## SVG and vector images

Vector images are stored as SVG strings plus a rectangle transform.

- `VectorImage::gen_svg` inserts the SVG in a group and applies a
  transform.
- `VectorImage::draw` uses `rsvg` to rasterize.

For the web, you can render SVG directly in a separate layer or
pre-render to bitmap when caching is needed.

## Serialization precision

Rnote rounds many floats to 3 decimals in JSON serialization.
Match this behavior when writing `.rnote` files to keep outputs stable
and compatible.

See `docs/file-format.md`.
