# Rough Rendering & Styles

## Non-Technical Summary
When drawing geometric shapes (Rectangles, Grids, Lines), users can choose a "Rough" style. Instead of perfect, sterile computer graphics, the shapes are rendered to look like they were sketched by hand with a pen. Lines have slight wobbles and bowing. 

Shapes can also be filled with sketchy patterns:
- **Hachure**: Parallel diagonal lines.
- **Crosshatch**: Intersecting diagonal lines.
- **Zig-zag**: Lines that bounce back and forth.
- **Dots**: A grid-like pattern of hand-drawn stippled dots.

## Technical Implementation

### Rough.js Integration
We use the `roughjs` library to generate the sketchy paths. 
- We do NOT use `rough.canvas()`. Instead, we use `rough.generator()` to generate pure mathematical SVG path data strings (`d` attributes), which we then render ourselves using Canvas2D's `Path2D` API. This allows us strictly separate the generation math from the rendering and styling pipeline.

### The Rough Path Cache (`ShapeStrokeRenderer.ts`)
Generating sketchy paths via rough.js requires complex math and random number generation. Doing this 60 times a second while dragging a shape causes severe lag.
- **The Cache**: We implemented an LRU cache (max 300 entries) that maps a shape's parameters to its generated `RoughPathData`.
- **Cache Key**: A string concatenating `{seed|x|y|w|h|fillStyle|angle|strokeWidth|strokeColor|fillColor}`.
- **Preview Rounding**: While dragging (preview mode), the `x, y, w, h` coordinates are mathematically continuous (e.g., `10.2341`). This would result in a cache miss every frame. To fix this, during preview, we round coordinates to the nearest 0.5px (`Math.round(x * 2) / 2`). This forces cache hits while dragging, keeping performance at 60fps, while the final committed shape is rendered at full precision.

### Custom Dot Fill Algorithm
Rough.js has a built-in dots fill, but it generates dots randomly. When resizing a rectangle, rough.js completely recalculates the dot positions, causing the dots to "jitter" and randomly jump around violently while dragging.
**Solution**: We bypassed rough.js for dot fills entirely and wrote a custom algorithm (`drawDotsFill`).
- We project a stable, global grid across the shape's bounds.
- We use a 2D hash function (`hash2d(seed, col, row)`) to seed a `mulberry32` PRNG for each grid cell.
- This PRNG determines if a dot exists in that cell, and applies a slight random translation (jitter) and radius variance.
- **Result**: Because the grid and hash are deterministic based on the shape's origin, the dots are "frozen" to the shape. Resizing the rectangle simply acts as a window revealing more dots, without existing dots moving.

## Lessons Learned, Mistakes & Android Considerations

### 1. Alpha Accumulation (The "Dark Seams" Problem)
**Mistake**: Users reported that when rough shapes with translucent colors overlapped, dark seams and spots appeared at the corners and inside the sketchy fills (like hachure and crosshatch). 
**Why it happens**: Rough.js generates hachure fills as dozens of individual SVG paths (one for each sketchy line). When Canvas2D renders overlapping paths with transparency (e.g., alpha 0.5) using `source-over` compositing, the intersections of those lines blend together additively. Two crossing hachure lines at 0.5 alpha yield 0.75 alpha at the exact point they cross, creating dark spots.
**First Attempt**: We enabled `disableMultiStroke: true` and `disableMultiStrokeFill: true` in the rough generator. This stopped the library from drawing the *same* line twice, but did not fix crosshatching or corners where *different* lines crossed.
**The Fix**: We implemented offscreen rendering for rough shapes.
1. We separate the paths into Fill paths and Stroke paths.
2. We instantiate an offscreen HTML `<canvas>`.
3. We strip the alpha channel from the shape's color, turning it into a fully opaque RGB color.
4. We render all the rough SVG paths to the offscreen canvas at 100% opacity. Because they are opaque, they do not self-blend at intersections; they just overwrite each other with solid color.
5. Finally, we `ctx.drawImage` the offscreen canvas back onto the main canvas, setting `ctx.globalAlpha` to the original transparency. This blits the entire shape as a single flattened layer, eliminating all dark seams.

**Android Tip**: This alpha accumulation bug is a fundamental artifact of 2D graphics APIs (Canvas2D, Skia, Cairo). On Android, if you draw multiple overlapping paths into a standard `Canvas` with an alpha-tinted `Paint`, you will get the exact same dark seams. You MUST use a hardware layer (e.g., `canvas.saveLayerAlpha()`) to composite rough fills at 100% opacity, then blend the resulting layer down with the target alpha. Alternatively, combine all sub-paths into a single Android `Path` object before drawing.

### 2. Rough Stroke Width Compensation
**Mistake**: A shape drawn with a 3px smooth stroke looked much thicker than a shape drawn with a 3px rough stroke.
**Fix**: Rough.js lines visually read as thinner because the sketchy path weaves back and forth over the mathematical boundary. We applied a hardcoded `1.8x` multiplier to the `ctx.lineWidth` when rendering rough strokes (`opts.strokeWidth * 1.8`) to visually equalize their weight with smooth strokes. Keep this optical adjustment in mind for Android.