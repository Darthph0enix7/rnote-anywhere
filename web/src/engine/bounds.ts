import type { Camera } from '@/types/engine';
import type { Aabb } from '@/utils/geometry';
import { aabbIntersects } from '@/utils/geometry';

export function viewportToAabb(camera: Camera): Aabb {
  const z = camera.zoom;
  return {
    mins: { x: camera.offset[0] / z, y: camera.offset[1] / z },
    maxs: {
      x: (camera.offset[0] + camera.size[0]) / z,
      y: (camera.offset[1] + camera.size[1]) / z,
    },
  };
}

export function isStrokeVisible(strokeBounds: Aabb, camera: Camera): boolean {
  const vp = viewportToAabb(camera);
  return aabbIntersects(strokeBounds, vp);
}

export function docBoundsFromDoc(doc: { x: number; y: number; width: number; height: number }): Aabb {
  return {
    mins: { x: doc.x, y: doc.y },
    maxs: { x: doc.x + doc.width, y: doc.y + doc.height },
  };
}