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
 * Returns the allowed surface-coordinate range for the camera offset.
 * Matches Rnote's `Camera::surface_mins_maxs()`.
 */
function surfaceMinsMaxs(camera: Camera, doc: Document): {
  minsX: number; maxsX: number;
  minsY: number; maxsY: number;
} {
  const z = camera.zoom;
  const dx = doc.x;
  const dy = doc.y;
  const dw = doc.width;
  const dh = doc.height;
  const layout = doc.config.layout;

  let minsX: number, maxsX: number;
  let minsY: number, maxsY: number;

  if (layout === 'fixed_size' || layout === 'continuous_vertical') {
    minsX = dx * z - OVERSHOOT;
    maxsX = (dx + dw) * z + OVERSHOOT;
    minsY = dy * z - OVERSHOOT;
    maxsY = (dy + dh) * z + OVERSHOOT;
  } else if (layout === 'semi_infinite') {
    minsX = dx * z - OVERSHOOT;
    maxsX = (dx + dw) * z;           // no overshoot on right
    minsY = dy * z - OVERSHOOT;
    maxsY = (dy + dh) * z;           // no overshoot on bottom
  } else {
    // infinite: no bounds at all (handled before calling us)
    minsX = -Infinity;
    maxsX = Infinity;
    minsY = -Infinity;
    maxsY = Infinity;
  }

  return { minsX, maxsX, minsY, maxsY };
}

/** Matches Rnote's `Camera::set_offset()`. */
export function clampOffset(offset: Vec2, camera: Camera, doc: Document): Vec2 {
  if (doc.config.layout === 'infinite') {
    return offset;
  }

  const { minsX, maxsX, minsY, maxsY } = surfaceMinsMaxs(camera, doc);

  const offsetMaxsX = Math.max(maxsX - camera.size[0], minsX);
  const offsetMaxsY = Math.max(maxsY - camera.size[1], minsY);

  let x = Math.max(minsX, Math.min(offset.x, offsetMaxsX));
  let y = Math.max(minsY, Math.min(offset.y, offsetMaxsY));

  // Viewer-specific: centre the document when it fits on screen
  if (doc.config.layout === 'fixed_size' || doc.config.layout === 'continuous_vertical') {
    const z = camera.zoom;
    if (doc.width * z <= camera.size[0]) {
      x = (doc.x + doc.width / 2) * z - camera.size[0] / 2;
    }
    if (doc.height * z <= camera.size[1]) {
      y = (doc.y + doc.height / 2) * z - camera.size[1] / 2;
    }
  }

  return { x, y };
}

/**
 * Return the screen point that should stay fixed while zooming.
 *
 *   fixed_size / continuous_vertical (fits)  → viewport centre
 *   semi_infinite              (fits)  → (OVERSHOOT, OVERSHOOT) top-left corner
 *   otherwise                           → mouse cursor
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
