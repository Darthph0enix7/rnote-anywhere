export { colorToRgba, colorToHex, COLOR_DEFAULTS } from '@/utils/color';
export type { Vec2, Aabb } from '@/utils/geometry';
export {
  vec2, v2add, v2sub, v2scale, v2componentmul, v2lerp, v2magnitude, v2zeros,
  aabbNew, aabbFromCenterHalfExtents, aabbWidth, aabbHeight, aabbCenter,
  aabbContainsPoint, aabbIntersects, aabbMerge, aabbExtend,
} from '@/utils/geometry';
export {
  ZOOM_MIN, ZOOM_MAX, ZOOM_DEFAULT, OVERSHOOT,
  viewport, docToScreen, screenToDoc, clampOffset, clampZoom, formatSizePx,
} from '@/engine/camera';
export { defaultDocument, defaultCamera, documentStore } from '@/store/documentStore';
export { cameraStore } from '@/store/cameraStore';