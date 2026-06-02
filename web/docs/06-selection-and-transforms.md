# Selection and Transforms

## Non-Technical Summary
Users can select strokes to move, resize, or rotate them. 
- **Selecting**: Clicking directly on a stroke selects it. You can hold `Shift` to select multiple strokes. Alternatively, dragging creates a lasso or rectangle selection box to grab everything inside it.
- **Manipulating**: The selection is surrounded by a dashed blue box. Dragging the inside moves the shapes. Dragging the white corner handles scales them. Dragging the circle handle on the right edge rotates them.

## Technical Implementation

### The Selection Store (`selectionStore.ts`)
Manages the active selection state.
- Holds a `Set<number>` of selected stroke keys (indices).
- Maintains the `bounds` (`Aabb`) which is the geometric union of all selected strokes' bounding boxes.
- Handles the selection mode (`single`, `rectangle`, `polygon`, `intersectingpath`) and preview state.

### Hit Testing (`hitTest.ts`)
To determine what the user clicked, we transform the screen coordinates into document coordinates.
- We iterate through all `MergedStroke`s in reverse order (top z-order to bottom).
- We check if the point lies within the stroke's AABB.
- **Loosening**: Because a 2px wide line is extremely hard to click, the AABB is artificially expanded by half the stroke's width, clamped to a minimum of 8 document pixels. 

### Transform Engine (`transform.ts`)
Transformations mutate the raw JSON stroke data directly. They are applied incrementally during the mouse-drag event (`lastApplied` tracks the delta so we don't over-apply transforms on successive frames).

There are 3 main operations, mapped individually across 5 stroke types (Brush, Shape, Text, BitmapImage, VectorImage):
1. **Translate (`dx, dy`)**: Adds offsets to points or affine matrix translation components (`aff[6]`, `aff[7]`).
2. **Scale (`sx, sy, pivotX, pivotY`)**: Scales all geometry around a specific pivot point.
3. **Rotate (`angle, cx, cy`)**: Rotates geometry around the center of the bounding box.

## Lessons Learned, Mistakes & Android Considerations

### 1. Affine Matrix Composition
**Mistake**: The original Rust engine represents Shape, Image, and Text transforms as a 9-element 1D array representing a 3x3 affine matrix. When we implemented rotation, we initially treated this array as a **Row-Vector** matrix (`[a0, a1, a2]`, `[a3, a4, a5]`, `[a6, a7, a8]`). 
When we multiplied our rotation matrix against the shape's affine matrix, the shape rotated in the opposite direction of the mouse, and pre-existing rotations were corrupted.
**Fix**: Canvas2D, standard computer graphics math, and the underlying Rust engine treat this as a **Column-Vector** matrix.
The matrix maps as:
```
| a[0]  a[1]  a[6] |    | scaleX   skewX    translateX |
| a[3]  a[4]  a[7] | == | skewY    scaleY   translateY |
| 0     0     1    |    | 0        0        1          |
```
*(Indices `a[2]`, `a[5]`, and `a[8]` are reserved for 3D projective transforms and are ignored for 2D).*
To rotate around a point `(cx, cy)`, we construct the rotation matrix `R_full(theta) = Translate(cx, cy) * Rotate(theta) * Translate(-cx, -cy)` and multiply it against the old affine matrix: `New_Affine = R_full * Old_Affine`.
**Android Tip**: `android.graphics.Matrix` is a 3x3 matrix represented by an array of 9 floats. Its indices (`MSCALE_X`, `MSKEW_X`, `MTRANS_X`) map perfectly to our column-vector logic. Use Android's built-in `matrix.postRotate(angle, cx, cy)` rather than doing the math by hand, but carefully ensure you are writing back to the exact JSON array indices correctly.

### 2. Selection Box Stale Bounds (The "Collapse" Bug)
**Mistake**: When a user rotated an image, the dashed selection box accurately tracked the rotation during the drag. However, upon releasing the mouse, the selection box instantly collapsed back to a non-rotated, axis-aligned state, even though the image itself remained correctly rotated.
**Why it happened**: During the drag, `CanvasStage` manually computed the rotated corners to give instant UI feedback and forcefully called `selectionStore.setBounds()`. On `pointerup`, the tool calls `recomputeBounds()`, which asks the `engine/strokes.ts` to calculate the bounds from scratch based on the mutated stroke data. Our image bounds calculator was naive: it simply took the `cx, cy` and added/subtracted the half-extents, entirely ignoring the rotation components in the affine matrix.
**Fix**: We implemented an `affineRectBounds()` helper that takes the affine matrix, computes the absolute world position of all 4 corners of the local rectangle, and returns the Min/Max X/Y of those 4 points.
**Android Tip**: Bounding boxes for rotated geometry must ALWAYS be calculated by transforming the 4 corners of the local un-rotated AABB through the object's affine matrix, and then finding the min/max of the resulting world-space points. Do not attempt to use radius math.

### 3. Rotation Angle Initialization Jump
**Mistake**: Touching the rotation handle caused shapes to instantly jump and rotate ~45 degrees before snapping back to the mouse.
**Fix**: The state tracking object (`manip`) was shared between Resizing and Rotating. It initialized a tracking variable `lastApplied` to `{ x: 1, y: 1 }`. This makes sense for scaling (Scale starts at 1.0). For rotation, `x` tracks the applied angle in radians. Initializing it to `1` meant the system thought it had already rotated the shape by 1 radian (~57 degrees) and immediately applied a reverse correction delta to the shape. We fixed this by initializing it to `0` for rotation. Always strictly type and separate your tool state metadata.