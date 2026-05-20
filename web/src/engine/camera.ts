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

export function surfaceMinMaxs(camera: Camera, doc: Document): { mins: Vec2; maxs: Vec2 } {
  const z = camera.zoom;
  const layout = doc.config.layout;
  const dx = doc.x;
  const dy = doc.y;
  const dw = doc.width;
  const dh = doc.height;

  let hLower: number, hUpper: number;
  let vLower: number, vUpper: number;

  if (layout === 'fixed_size' || layout === 'continuous_vertical') {
    hLower = dx * z - OVERSHOOT;
    hUpper = (dx + dw) * z + OVERSHOOT;
    vLower = dy * z - OVERSHOOT;
    vUpper = (dy + dh) * z + OVERSHOOT;
  } else if (layout === 'semi_infinite') {
    hLower = dx * z - OVERSHOOT;
    hUpper = (dx + dw) * z;
    vLower = dy * z - OVERSHOOT;
    vUpper = (dy + dh) * z;
  } else {
    hLower = dx * z;
    hUpper = (dx + dw) * z;
    vLower = dy * z;
    vUpper = (dy + dh) * z;
  }

  return {
    mins: { x: hLower, y: vLower },
    maxs: { x: hUpper, y: vUpper },
  };
}

export function clampOffset(offset: Vec2, camera: Camera, doc: Document): Vec2 {
  const bounds = surfaceMinMaxs(camera, doc);
  const maxX = Math.max(bounds.mins.x, bounds.maxs.x - camera.size[0]);
  const maxY = Math.max(bounds.mins.y, bounds.maxs.y - camera.size[1]);
  return {
    x: Math.max(bounds.mins.x, Math.min(offset.x, maxX)),
    y: Math.max(bounds.mins.y, Math.min(offset.y, maxY)),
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

export function formatSizePx(name: string, orientation: 'portrait' | 'landscape'): [number, number] {
  const mm = FORMAT_SIZES_MM[name];
  if (!mm) return [1123, 1587];
  const dpi = 96;
  const px: [number, number] = [(mm[0] / 25.4) * dpi, (mm[1] / 25.4) * dpi];
  if (orientation === 'landscape') return [px[1], px[0]];
  return px;
}