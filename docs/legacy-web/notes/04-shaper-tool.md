# Shaper Tool

## Non-Technical Summary
The Shaper tool allows users to draw perfect geometric shapes. The available shapes are: Line, Arrow, Rectangle, Grid, 2D Coordinate System, 3D Coordinate System, and Quadrant. 

When using the Shaper:
- **Styles**: You can choose between a "Smooth" style (perfect vector lines) or a "Rough" style (sketchy, hand-drawn look).
- **Fills**: Rectangles and Grids can be filled with solid colors, sketchy hachure lines, crosshatch patterns, zig-zags, or random dots.
- **Constraints**: While drawing, holding the `Ctrl` (or `Meta`) key constrains the shape's proportions (e.g., forcing a rectangle to be a perfect square, or a line to be perfectly horizontal/vertical). You can also toggle a setting so constraints are ON by default, and `Ctrl` disables them.
- **Multi-Phase Drawing (Grid)**: Most shapes are drawn with a single click-and-drag. However, the Grid shape requires two steps: first, click and drag to define the size of a single grid cell. Upon releasing the mouse, moving the cursor expands the grid, creating rows and columns in any direction. A second click finalizes the grid.

## Technical Implementation

### The Shape Union and Coordinate Systems
A shape is stored in the document as a `{ shapestroke: { shape: Shape, style: StyleData } }`. 
The `Shape` type is a tagged union. There is a fundamental split in how shapes store their coordinates:
1. **Point-based shapes** (`Line`, `Arrow`, `QuadBez`, `CubBez`): Store exact absolute `[x, y]` coordinates for their start, end, and control points.
2. **Affine-based shapes** (`Rectangle`, `Ellipse`, `Grid`): Store their dimensions as `half_extents` (or `radii`) and use a 3x3 **Affine Transform Matrix** to define their position, rotation, and scale in the world. The center of the shape is mapped by the translation components of the affine matrix.

### ShaperBuilders
When the user presses the mouse, `startShaper()` instantiates a specific `ShaperBuilder` (e.g., `RectangleBuilder`).
The builder interface requires:
- `move(current, start, constraints)`: Returns a constraint-snapped version of the current mouse position.
- `build(start, current)`: Returns the actual `Shape` object based on the drag vectors.
- `buildAll()`: (Optional) Used by Coordinate System builders to return an array of shapes, as they emit multiple distinct axes from a single gesture.
- `wantsCommit`: A boolean flag used for multi-phase shapes like the Grid to tell the canvas engine whether to finalize the shape on `pointerup` or transition to the next phase.

### Constraints (`constraints.ts`)
Constraint snapping computes the delta `(dx, dy)` from the start point to the current cursor. It generates an array of candidate deltas based on enabled constraints (Horizontal `dy=0`, Vertical `dx=0`, 1:1 `dx=dy`, 3:2, Golden Ratio 1.618). It calculates the squared distance between the raw delta and all candidates, returning the closest one.

## Lessons Learned, Mistakes & Android Considerations

### 1. Affine Matrix Composition vs Point Rotation
**Mistake**: Initially, to implement shape rotation via the Selection tool, we tried extracting the `cx` and `cy` (translation) from the Rectangle's affine matrix, rotating that point, and putting it back. This just moved the shape in a circle; it didn't actually rotate the rectangle's visual orientation.
**Fix**: We implemented a proper `composeRotationAffine()` function. However, we initially treated the flat array `[a0, a1, a2, a3, a4, a5, a6, a7, a8]` as a *row-vector* matrix, which resulted in the shape rotating clockwise when the mouse moved counter-clockwise, and warped existing rotations.
**Resolution**: Canvas2D and the Rust engine use **column-vector** matrices where indices `0, 1` are X-scale/skew, `3, 4` are Y-scale/skew, and `6, 7` are X/Y translation. The correct multiplication is `M_new = R_full(theta) * M_old`.
**Android Tip**: Android's `android.graphics.Matrix` uses its own specific 9-element float array layout (`MSCALE_X`, `MSKEW_X`, `MTRANS_X`, etc.). Be extremely careful mapping the serialized JSON affine array to the native Android matrix. Always verify that rotation composition behaves correctly on already-rotated shapes.

### 2. The Multi-Phase Grid Builder
**Mistake**: The original Rust app implements grids via a 3-phase state machine and decomposes the grid into dozens of individual `Line` shapes. We initially tried to match this but realized it prevented the Grid from supporting Fill styles (since individual lines can't be filled).
**Fix**: We created a dedicated `Grid` shape type that stores `cell_half_extents`, `rows`, `cols`, and the `transform`. We modified the `CanvasStage` pointer-event handlers to support a 2-phase builder:
- On `pointerup`, if `wantsCommit` is false, we call `builder.onPhaseComplete()` instead of saving to the store.
- We hit a bug where `isDragging` was set to `false` on pointerup, causing the `pointermove` handler to exit early, freezing the grid preview. We fixed this by explicitly allowing the shaper to update previews when `!isDragging && shaperActive`.
**Android Tip**: When implementing pointer event loops for custom tools, ensure your state machine cleanly separates "dragging" from "tool active but awaiting next click". 

### 3. Grid Expansion Directions
**Mistake**: The grid cells were calculated via nested loops `for r in 0..rows, c in 0..cols` multiplying by positive cell widths. This meant the grid could only expand to the Right and Down from the initial cell.
**Fix**: We added `col_sign` (1 or -1) and `row_sign` to the `Grid` data model. The renderer multiplies the loop index by the sign. The builder detects if the cursor is to the left or above the origin and sets the signs accordingly.
**Android Tip**: Ensure your local-to-world coordinate mapping correctly handles negative rendering directions so users can drag grids upwards and leftwards natively.