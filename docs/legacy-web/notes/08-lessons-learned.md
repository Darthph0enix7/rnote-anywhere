# Lessons Learned & Architecture Summary

## Non-Technical Summary
Building a complex, high-performance vector graphics editor in the browser is fundamentally different from building a standard web app, and heavily diverges from how the original Rust/GTK desktop application was built. We had to overcome issues with rendering speed, memory consumption, visual artifacts with transparency, and complex touch/mouse state machines. 

This document serves as a final checklist of the most difficult problems we solved. Any future port (such as native Android) should read this closely to avoid making the same mistakes.

## 1. Rendering Performance & The Static Cache
**The Problem**: A document might contain 5,000 strokes. When the user draws a new line with the Brush tool, the screen must update at 60fps. Redrawing 5,000 complex vector paths every frame is impossible.
**The Web Solution**: 
- We created a "Static Canvas Cache". When a drag gesture begins, we draw the background into Canvas A, and all committed strokes into Canvas B. 
- During the drag, the main screen simply draws Canvas A, Canvas B, and the single live stroke on top. 
- This reduces the per-frame cost from O(N) to O(1).
**Android Application**: You cannot redraw the entire `android.graphics.Canvas` every frame during `MotionEvent.ACTION_MOVE`. You must use a hardware-backed `Bitmap` cache or a specific SurfaceView layer to cache the document state beneath the active ink.

## 2. Memory Exhaustion via Deep Cloning
**The Problem**: To support Undo/Redo, we capture the entire document state on every stroke. In JavaScript, doing a `structuredClone(document)` copies all data, including embedded Base64 strings and SVG blobs. Drawing 10 strokes quickly caused browser tabs to crash due to gigabytes of duplicate image data in the history stack.
**The Web Solution**: 
- **Smart History Clone**: We wrote a custom history cloner. It performs a deep clone on lightweight geometric data (arrays, transforms) but passes image data strings *by reference*. 
- **Lazy Eraser Copy**: In the Eraser tool, we initially copied the stroke array on every mouse movement. We changed it to a "lazy" pattern: the array is only cloned the *first* time a stroke is actually deleted during a drag gesture.
**Android Application**: Do not rely on naive serialization or deep copy data classes for your Undo stack. Store heavy assets in a centralized `ImageStore` and have your history entries reference them via lightweight IDs.

## 3. Alpha Accumulation (The "Dark Seams" Bug)
**The Problem**: "Rough" shapes are filled with sketchy hachure or crosshatch lines. When users applied transparency (e.g., 50% opacity), the intersections where two fill lines crossed became darker (75% opacity). 
**The Web Solution**: 
- The 2D rendering pipeline uses `source-over` compositing by default, which is additive per path. 
- We fixed this by rendering the rough SVG paths at 100% opacity into an offscreen canvas (stripping the alpha channel from the color string), and then using `ctx.globalAlpha = 0.5` to blit the flattened offscreen canvas back to the main view.
- *Dots* fills bypass rough.js completely and use a custom jittered grid to avoid this issue entirely.
**Android Application**: If you draw overlapping `Path` objects into an Android `Canvas` with an alpha `Paint`, you will get the exact same seams. You must use `canvas.saveLayerAlpha()` to group the rough paths into an offscreen hardware layer, draw them opaquely, and composite the layer down with transparency.

## 4. Affine Matrix Math (Row vs. Column Vectors)
**The Problem**: Rotating shapes caused them to spin in the wrong direction and warped their existing orientations.
**The Web Solution**: 
- The raw JSON stores a 9-element 1D array representing a 3x3 matrix.
- We mistakenly applied Row-Vector multiplication math. Canvas2D, standard Computer Graphics, and the original Rust app use **Column-Vector** matrices.
- The translation components `(tx, ty)` reside at indices `6` and `7` of the flat array.
- Rotation composition must be done via `New_Matrix = Transform(c) * Rotate(theta) * Transform(-c) * Old_Matrix`.
**Android Application**: Android's `Matrix` uses an array of 9 floats. Map the JSON array directly into `Matrix.setValues()`. Do not implement the trigonometry by hand; use `matrix.postRotate(degrees, cx, cy)`. Ensure you are converting radians to degrees!

## 5. Bounding Box "Collapse"
**The Problem**: The selection box accurately tracked rotating shapes. When the user released the mouse, the selection box snapped back to a non-rotated, axis-aligned state.
**The Web Solution**: 
- The selection tool dynamically computes bounds during a drag for UI responsiveness. On release, it queries the Engine to provide the final "true" bounds of the stroke. 
- Our Engine bounds calculation for images and text simply took the center point `(cx, cy)` and added the half-extents. It ignored the rotation components of the affine matrix!
- We implemented `affineRectBounds()`, which transforms the 4 local corners of the shape through the affine matrix to get 4 world-space points, and then finds the Min/Max of those points.
**Android Application**: Always calculate bounding boxes of rotated objects by transforming the 4 corners of the local AABB through the object's matrix. 

## 6. The Multi-Phase State Machine
**The Problem**: The Grid tool requires two steps (Draw Cell -> Expand Rows/Cols). The UI locked up after the first step because the mouse was no longer "dragging".
**The Web Solution**: 
- Standard tools operate on a `Down -> Move -> Up` lifecycle. Multi-phase tools break this assumption. 
- We decoupled the `shaperActive` boolean state from the `isDragging` boolean state. We had to explicitly permit the `CanvasStage` to query the tool builder for live previews even when `isDragging == false`.
**Android Application**: Design your `onTouchEvent` router to handle tools that span multiple discrete touches. Do not tie tool execution strictly to `MotionEvent.ACTION_DOWN` -> `ACTION_UP`. Manage a dedicated Tool State Machine that persists across touches until the tool explicitly signals `wantsCommit`.