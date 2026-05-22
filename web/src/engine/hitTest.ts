// Hit-testing: find which stroke is at a screen coordinate.
// Iterates strokes from top z-order to bottom (like Rust's stroke_hitboxes_contain_coord).

import type { MergedStroke } from '@/engine/strokes';
import type { Vec2, Aabb } from '@/utils/geometry';

/** Transform a screen point into document space. */
function screenToDoc(screen: Vec2, cameraOffset: Vec2, cameraZoom: number): Vec2 {
  return {
    x: (screen.x + cameraOffset.x) / cameraZoom,
    y: (screen.y + cameraOffset.y) / cameraZoom,
  };
}

/** Check if a document-space point is inside an AABB. */
function aabbContainsPoint(bounds: Aabb, point: Vec2): boolean {
  return (
    point.x >= bounds.mins.x &&
    point.x <= bounds.maxs.x &&
    point.y >= bounds.mins.y &&
    point.y <= bounds.maxs.y
  );
}

/**
 * Find the topmost stroke whose bounding box contains the screen point.
 * Strokes are already sorted bottom→top (draw order); iterate in reverse for top→bottom pick.
 * Returns the stroke index, or null if no stroke is hit.
 */
export function hitTest(
  screenPoint: Vec2,
  strokes: MergedStroke[],
  cameraOffset: Vec2,
  cameraZoom: number,
): number | null {
  if (strokes.length === 0) return null;

  const doc = screenToDoc(screenPoint, cameraOffset, cameraZoom);

  // Iterate reverse (topmost / highest z-order first)
  for (let i = strokes.length - 1; i >= 0; i--) {
    const s = strokes[i];
    if (aabbContainsPoint(s.bounds, doc)) {
      return s.index;
    }
  }

  return null;
}
