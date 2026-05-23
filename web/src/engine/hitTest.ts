// Hit-testing: find which stroke is at a screen coordinate.
// Iterates strokes from top z-order to bottom (like Rust's stroke_hitboxes_contain_coord).

import type { MergedStroke } from '@/engine/strokes';
import type { Vec2 } from '@/utils/geometry';

/** Transform a screen point into document space. */
function screenToDoc(screen: Vec2, cameraOffset: Vec2, cameraZoom: number): Vec2 {
  return {
    x: (screen.x + cameraOffset.x) / cameraZoom,
    y: (screen.y + cameraOffset.y) / cameraZoom,
  };
}

/** Extract stroke width from style data, returns 0 if not found. */
function getStrokeWidth(data: MergedStroke['data']): number {
  const tags = ['brushstroke', 'shapestroke'];
  for (const tag of tags) {
    const s = (data as Record<string, unknown>)[tag] as Record<string, unknown> | undefined;
    if (!s) continue;
    const st = s.style as Record<string, unknown> | undefined;
    if (!st) continue;
    const stTag = Object.keys(st)[0];
    const opts = (st as Record<string, unknown>)[stTag] as Record<string, unknown> | undefined;
    if (opts?.stroke_width && typeof opts.stroke_width === 'number') {
      return opts.stroke_width;
    }
  }
  return 0;
}

/**
 * Find the topmost stroke whose bounding box (expanded by stroke width) contains the screen point.
 */
export function hitTest(
  screenPoint: Vec2,
  strokes: MergedStroke[],
  cameraOffset: Vec2,
  cameraZoom: number,
): number | null {
  if (strokes.length === 0) return null;

  const doc = screenToDoc(screenPoint, cameraOffset, cameraZoom);

  for (let i = strokes.length - 1; i >= 0; i--) {
    const s = strokes[i];
    const halfW = Math.max(getStrokeWidth(s.data) * 0.5, 8); // min 8px clickable radius
    if (
      doc.x >= s.bounds.mins.x - halfW &&
      doc.x <= s.bounds.maxs.x + halfW &&
      doc.y >= s.bounds.mins.y - halfW &&
      doc.y <= s.bounds.maxs.y + halfW
    ) {
      return s.index;
    }
  }

  return null;
}
