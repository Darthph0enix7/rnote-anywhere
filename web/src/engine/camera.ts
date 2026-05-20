import type { Camera, Document } from '@/types/engine';
import type { Vec2 } from '@/utils/geometry';

export const ZOOM_MIN = 0.2;
export const ZOOM_MAX = 6.0;
export const ZOOM_DEFAULT = 1.0;
export const OVERSHOOT = 96.0;

export function viewport(camera: Camera): { mins: Vec2; maxs: Vec2 } {
  const z = camera.zoom;
  return {
    mins: { x: camera.offset[0] / z, y: camera.offset[1] / z },
    maxs: {
      x: (camera.offset[0] + camera.size[0]) / z,
      y: (camera.offset[1] + camera.size[1]) / z,
    },
  };
}

export function docToScreen(p: Vec2, camera: Camera): Vec2 {
  const z = camera.zoom;
  return { x: p.x * z - camera.offset[0], y: p.y * z - camera.offset[1] };
}

export function screenToDoc(p: Vec2, camera: Camera): Vec2 {
  const z = camera.zoom;
  return { x: (p.x + camera.offset[0]) / z, y: (p.y + camera.offset[1]) / z };
}

/**
 * Clamp camera offset so the viewport always overlaps the document with
 * OVERSHOOT padding.  Per-layout behaviour:
 *
 *   fixed_size / continuous_vertical
 *     – When the document fits on an axis it is centred (no panning).
 *     – When it overflows the pan on that axis is clamped to the document
 *       bounds ±OVERSHOOT.
 *
 *   semi_infinite
 *     – The document is anchored at the top-left (origin) with a small
 *       margin.  The camera can never pan left of x=doc.x or above
 *       y=doc.y (hard walls).
 *     – Right / bottom panning is clamped to the document bounds.
 *
 *   infinite
 *     – Completely free, no clamping.
 */
export function clampOffset(offset: Vec2, camera: Camera, doc: Document): Vec2 {
  const z = camera.zoom;
  const layout = doc.config.layout;
  const dx = doc.x;
  const dy = doc.y;
  const dw = doc.width;
  const dh = doc.height;
  const cw = camera.size[0];
  const ch = camera.size[1];

  if (layout === 'infinite') {
    return offset;
  }

  // --- horizontal ---
  let clampedX = offset.x;
  const fitsX = dw * z <= cw;

  if (layout === 'fixed_size' || layout === 'continuous_vertical') {
    if (fitsX) {
      clampedX = (dx + dw / 2) * z - cw / 2; // centre
    } else {
      const minX = dx * z - cw - OVERSHOOT;
      const maxX = (dx + dw) * z + OVERSHOOT;
      clampedX = Math.max(minX, Math.min(offset.x, maxX));
    }
  } else if (layout === 'semi_infinite') {
    // origin must stay within OVERSHOOT of the left edge (wall)
    const maxX = dx * z + OVERSHOOT;
    if (fitsX) {
      // anchor top-left with margin
      clampedX = dx * z - OVERSHOOT;
    } else {
      // overflow: can pan right, but still blocked by left wall
      const minX = (dx + dw) * z - cw - OVERSHOOT;
      clampedX = Math.max(minX, Math.min(offset.x, maxX));
    }
  }

  // --- vertical ---
  let clampedY = offset.y;
  const fitsY = dh * z <= ch;

  if (layout === 'fixed_size' || layout === 'continuous_vertical') {
    if (fitsY) {
      clampedY = (dy + dh / 2) * z - ch / 2; // centre
    } else {
      const minY = dy * z - ch - OVERSHOOT;
      const maxY = (dy + dh) * z + OVERSHOOT;
      clampedY = Math.max(minY, Math.min(offset.y, maxY));
    }
  } else if (layout === 'semi_infinite') {
    // origin must stay within OVERSHOOT of the top edge (wall)
    const maxY = dy * z + OVERSHOOT;
    if (fitsY) {
      // anchor top-left with margin
      clampedY = dy * z - OVERSHOOT;
    } else {
      // overflow: can pan down, but still blocked by top wall
      const minY = (dy + dh) * z - ch - OVERSHOOT;
      clampedY = Math.max(minY, Math.min(offset.y, maxY));
    }
  }

  return { x: clampedX, y: clampedY };
}

/**
 * Return the screen point that should stay fixed while zooming.
 *
 *   fixed_size / continuous_vertical (fits)  → viewport centre
 *   semi_infinite              (fits)  → top-left corner (OVERSHOOT,OVERSHOOT)
 *   anything else / overflow            → mouse cursor
 */
export function zoomCenter(
  cursor: Vec2,
  camera: Camera,
  doc: Document,
): Vec2 {
  const layout = doc.config.layout;
  const z = camera.zoom;
  const cw = camera.size[0];
  const ch = camera.size[1];
  const fitsX = doc.width * z <= cw;
  const fitsY = doc.height * z <= ch;

  if (layout === 'fixed_size' || layout === 'continuous_vertical') {
    if (fitsX && fitsY) {
      return { x: cw / 2, y: ch / 2 };
    }
  } else if (layout === 'semi_infinite') {
    if (fitsX && fitsY) {
      return { x: OVERSHOOT, y: OVERSHOOT };
    }
  }

  return cursor;
}

export function clampZoom(zoom: number): number {
  return Math.max(ZOOM_MIN, Math.min(ZOOM_MAX, zoom));
}

export const FORMAT_SIZES_MM: Record<string, [number, number]> = {
  A6: [105, 148],
  A5: [148, 210],
  A4: [210, 297],
  A3: [297, 420],
  A2: [420, 594],
  UsLetter: [215.9, 279.4],
  UsLegal: [215.9, 355.6],
};

export function formatSizePx(
  name: string,
  orientation: 'portrait' | 'landscape',
  dpi: number = 96,
): [number, number] {
  const mm = FORMAT_SIZES_MM[name];
  if (!mm) return [(1123 / 96) * dpi, (1587 / 96) * dpi];
  const px: [number, number] = [(mm[0] / 25.4) * dpi, (mm[1] / 25.4) * dpi];
  if (orientation === 'landscape') return [px[1], px[0]];
  return px;
}
