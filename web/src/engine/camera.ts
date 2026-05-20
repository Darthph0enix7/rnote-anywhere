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

export function clampOffset(offset: Vec2, camera: Camera, doc: Document): Vec2 {
  const z = camera.zoom;
  const layout = doc.config.layout;
  const dx = doc.x;
  const dy = doc.y;
  const dw = doc.width;
  const dh = doc.height;
  const cw = camera.size[0];
  const ch = camera.size[1];

  let minX: number, maxX: number;
  let minY: number, maxY: number;

  if (layout === 'fixed_size' || layout === 'continuous_vertical') {
    minX = dx * z - OVERSHOOT;
    maxX = (dx + dw) * z - cw + OVERSHOOT;
    minY = dy * z - OVERSHOOT;
    maxY = (dy + dh) * z - ch + OVERSHOOT;
  } else if (layout === 'semi_infinite') {
    minX = dx * z - OVERSHOOT;
    maxX = (dx + dw) * z - cw;
    minY = dy * z - OVERSHOOT;
    maxY = (dy + dh) * z - ch;
  } else {
    // infinite: unbounded panning
    minX = -Infinity;
    maxX = Infinity;
    minY = -Infinity;
    maxY = Infinity;
  }

  return {
    x: Math.max(minX, Math.min(offset.x, maxX)),
    y: Math.max(minY, Math.min(offset.y, maxY)),
  };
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