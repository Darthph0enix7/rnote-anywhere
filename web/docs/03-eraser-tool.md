# Eraser Tool

## Non-Technical Summary
The Eraser tool removes ink from the canvas. It has a configurable width (indicated by a red square following the cursor) and operates in two distinct modes:
- **Trash Mode**: If the eraser touches any part of a stroke, the *entire* stroke is deleted immediately.
- **Split Mode**: The eraser cuts a path through brush strokes, deleting only the ink it touches and splitting the original stroke into multiple smaller fragments. Note that geometric shapes (rectangles, grids) cannot be split; they are always deleted entirely if touched.

## Technical Implementation

### Hit Testing (`hitTest.ts` & `eraser.ts`)
The eraser generates a square Axis-Aligned Bounding Box (AABB) based on the cursor position and eraser width.
1. **Broad Phase**: Iterate through all merged strokes from highest z-order to lowest. Check if the stroke's AABB intersects the eraser's AABB.
2. **Narrow Phase**: For `trash` mode on brush strokes, we check if the eraser AABB intersects the AABB of any individual *segment* of the path. If true, the stroke is marked for deletion.

### Trash Mode (`trashCollidingStrokes`)
This is a straightforward filter operation. Any stroke that passes the narrow hit test is removed from the `stroke_components` array (by setting its slot to `null`). 

### Split Mode (`splitCollidingStrokes`)
Splitting is highly complex. When a brush stroke intersects the eraser:
1. We collect the indices of all hit segments.
2. We deep-clone the original stroke.
3. We truncate the original stroke to end just before the first hit segment.
4. For segments *after* the eraser path, we create entirely new stroke objects (fragments) and insert them into the document.
5. Chrono counters (z-index sorting) are updated so the new fragments maintain the exact same rendering order as the original stroke.

## Lessons Learned & Android Considerations
1. **Array Copying Overhead**: Early in development, the eraser would copy the entire `stroke_components` array on every `pointermove` event, even if nothing was erased. For documents with 10,000+ strokes, this caused severe frame drops. We implemented a **lazy-copy** pattern: the array is only cloned on the *first* actual deletion within a single drag gesture. Android should avoid allocating new collections on every motion event.
2. **Viewport Culling**: Checking 10,000 strokes against the eraser AABB is slow. We optimize this by only hit-testing strokes whose AABBs fall within the visible camera viewport (plus a 100px margin). 
3. **Split Mode Cloning**: Splitting a stroke requires deep-cloning it to create the fragments. In JS, we used `structuredClone()`. This is inefficient if the stroke contains embedded images, though currently, we don't split images. On Android, implement a highly efficient deep-copy mechanism for brush paths that shares common data where possible.
4. **Shape Strokes Cannot Be Split**: Geometric shapes are defined mathematically (e.g., center + extents). Splitting a rectangle makes it no longer a rectangle. Therefore, in `split` mode, if the eraser hits a shape stroke, it falls back to `trash` mode behavior and deletes the entire shape. Keep this logical distinction in Android.