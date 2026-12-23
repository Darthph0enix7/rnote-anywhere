# Brush Tool

## Non-Technical Summary
The Brush tool allows freehand drawing. It supports three styles:
- **Solid**: A standard opaque pen.
- **Marker**: A translucent highlighter that renders *beneath* normal strokes so it doesn't obscure ink.
- **Textured**: A pen that draws scattered dots along the path to simulate a chalk or spray effect.

It supports pen pressure (changing stroke width based on how hard you press). As you draw, the line smooths out automatically.

## Technical Implementation

### Path Builders
As the user drags, raw pointer events are fed into a `PathBuilder` (`src/engine/builders/common.ts`).
1. **SimpleBuilder**: Direct point-to-point lines.
2. **CurvedBuilder**: Catmull-Rom spline interpolation converted to cubic beziers.
3. **ModeledBuilder** (Default): Uses Exponential Moving Average (EMA) to smooth input points and predicts future points based on velocity to reduce perceived input lag.

### Rendering Pipeline (`BrushStrokeRenderer.ts`)
Brush rendering is the most complex part of the canvas output.
1. **Flattening**: SVG-style bezier curves cannot easily have variable width. We "flatten" the path (`flattenPenPath`), sampling points along the curve based on arc length.
2. **Pressure Curves**: At each sample point, the width is calculated via a pressure curve (`linear`, `sqrt`, `cbrt`, `pow2`, `pow3`, `const`).
3. **Contour Building**: We calculate normals at each sample point, extrude them by `width / 2` to get left and right edges, and construct a single closed polygon (contour) connecting all left edges, a rounded cap, all right edges reversed, and another cap. Finally, `ctx.fill()` is called.

### Textured Brush
Instead of a solid contour, the textured brush iterates through the flattened path. For each segment, it computes the area and generates a number of dots (ellipses) based on the `density` config.
- Dots are positioned randomly across the width of the stroke using a chosen distribution (`Uniform`, `Normal`, `Exponential`, `ReverseExponential`).
- Uses a seeded PRNG (`mulberry32`) that is deterministic, ensuring the texture looks identical every time it renders.

### Performance: The Fast Path
If `pressure_curve` is `const` or the user is drawing with a mouse (pressure always 1.0), contour building is skipped entirely. We simply use `ctx.stroke()` with `ctx.lineWidth` and `ctx.lineCap = 'round'`. This is drastically faster.

## Lessons Learned & Android Considerations
1. **Static Caching is Crucial**: Real-time contour generation is expensive. We initially redrew the entire document every frame while drawing a new stroke. This caused massive lag. We fixed this by caching the background and all completed strokes into offscreen canvases. During a drag, we only composite the cache and draw the *single* active stroke. Android will definitely need a similar hardware-accelerated layer or bitmap cache during live drawing.
2. **Marker Z-Ordering**: Markers must render *above* the background but *below* normal ink. Our canvas cache has two layers: `staticBgCanvas` and `staticStrokeCanvas`. Marker preview is drawn sandwiched between them. On Android, maintain distinct rendering layers for highlighters.
3. **PRNG State**: For the textured brush to remain stable during zoom/pan, the random number generator must be seeded. We had issues where zooming caused textured dots to jump around. Ensure Android uses a strictly deterministic random function seeded by the stroke's data, advancing exactly as many times as there are dots.