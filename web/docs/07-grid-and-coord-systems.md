# Grid & Coordinate Systems

## Non-Technical Summary
The Grid and Coordinate System shapes allow users to quickly construct complex diagrammatic foundations.

**The Grid**:
The Grid tool uses a unique two-step drawing process:
1. **Click and Drag**: Define the size and proportions of a single grid cell (exactly like drawing a rectangle).
2. **Move and Expand**: Upon releasing the mouse, the grid attaches to the cursor. As you move the mouse outward, the grid clones that initial cell across rows and columns to fill the space. You can expand the grid up, down, left, or right. 
3. **Second Click**: Finalizes the shape.
The resulting grid can be styled with any combination of smooth/rough lines and fill patterns (hachure, dots, etc.).

**Coordinate Systems**:
With a single click and drag, users can draw Cartesian planes.
- **2D System**: Emits a 4-way cross (+X, -X, +Y, -Y).
- **3D System**: Emits a 6-way isometric projection (Z vertical, Y horizontal, X diagonal).
- **Quadrant**: Emits an L-shape (+X, +Y only).
Unlike the grid, these coordinate systems are *not* stored as a single monolithic shape. The system emits them as independent `Line` strokes.

## Technical Implementation

### The Grid Builder (Two-Phase Shaper)
The original Rust engine decomposes grids into dozens of individual `Line` shapes. We explicitly diverged from this design. By making `Grid` a distinct Shape type in the JSON schema, we enabled Fill styles (solid, rough, dots), which cannot be applied to decomposed lines.

The `GridBuilder` (`ShaperBuilders.ts`) maintains internal state across multiple mouse events:
- **Phase 1**: `wantsCommit` is set to `false`. When the user releases the pointer, instead of finalizing the shape, `CanvasStage` calls `builder.onPhaseComplete()`, which transitions the builder to Phase 2 and locks in the `cellOrigin`, `cellHx` (half-width), and `cellHy`.
- **Phase 2**: `wantsCommit` is set to `true`. The `move()` function now constrains the cursor relative to the *cell origin*, not the original mousedown point. `build()` calculates `rows` and `cols` by dividing the delta distance by the cell dimensions.

#### Grid Rendering & Expansion Directions
The `Grid` shape data stores `rows`, `cols`, and the 3x3 `affine` matrix. The affine matrix's translation maps exactly to the **center of Cell (0,0)**.
To render, we apply `ctx.transform(affine)`, moving the Canvas origin to Cell (0,0). We then loop over rows and columns, drawing cells offset by `(c * width, r * height)`.

### Coordinate System Builders
Coordinate systems behave entirely differently.
1. The user clicks, establishing the **Origin** (`tipY` / `tipZ`).
2. The user drags, establishing the **Positive Axis Tip** (`tipX` / `tipY`).
3. The `buildAll()` method calculates the exact positions of all opposing/mirrored axes mathematically based on those two points.
4. Instead of returning a single Shape, `buildAll()` returns an array of `Shape::Line` objects. `CanvasStage` iterates through this array and inserts each as a completely independent stroke into the document.

## Lessons Learned, Mistakes & Android Considerations

### 1. Multi-Directional Grid Expansion
**Mistake**: The grid would only expand to the Right and Down. If the user dragged left or up during Phase 2, the grid still grew right/down, behaving contrary to the cursor.
**Fix**: In the renderer, our nested loops simply iterated `c` from `0` to `cols`, placing cells at `c * width`. This is strictly positive local space. We modified the `Grid` JSON shape type to optionally include `col_sign: 1 | -1` and `row_sign: 1 | -1`. The builder determines these signs based on whether the cursor is in negative coordinate space relative to the cell origin. The renderer then multiplies the loop offset by the sign: `c * col_sign * width`.
**Android Tip**: The affine matrix sets the origin at Cell(0,0). Always allow the rendering loop to traverse negative local coordinate space rather than attempting to shift the affine matrix's translation point to the top-left of the overall bounding box.

### 2. CanvasStage State Machine for Multi-Phase Tools
**Mistake**: After Phase 1 of the Grid completed, the live preview disappeared, and the app felt "stuck" until the user clicked again. 
**Why it happened**: On pointer up, `isDragging` was set to `false`. The `onMouseMove` loop in `CanvasStage` had an early optimization: `if (!isDragging) return;`. Consequently, the mouse movement in Phase 2 was completely ignored by the Shaper engine.
**Fix**: We had to explicitly bypass the `isDragging` check for the Shaper tool when it is in a multi-phase active state: `if (!isDragging && shaperActive && shaperBuilder) { updatePreview(); }`. 
Furthermore, because the Grid preview disappeared upon lifting the mouse, we manually injected the 1x1 initial cell into the `shaperShape` variable at the end of Phase 1 to maintain visual continuity.
**Android Tip**: Be extremely meticulous with your touch event router. Distinguish between a "Touch Down/Move/Up" lifecycle and a "Tool Active State" lifecycle. Tools like the Grid or Polygons span multiple discrete touch gestures.

### 3. Coordinate System Previews
**Mistake**: While dragging to create a 3D coordinate system, the live preview only showed a single straight line. Upon release, all 6 lines suddenly snapped into existence.
**Fix**: `CanvasStage` originally only queried the builder's `build()` method (which returns 1 shape) for the live preview. We added a `shaperPreviewShapes` array to `CanvasStage`. If a builder implements `buildAll()`, we populate that array and render every generated line during the drag gesture, providing accurate real-time feedback.