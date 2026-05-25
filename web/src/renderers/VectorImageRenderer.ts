// VectorImage renderer: draws embedded SVG images to Canvas2D.
// SVG data is stored in the shared imageStore to avoid duplicating large strings.

import { imageStore } from '@/store/imageStore';

interface VectorImageRect {
  cuboid: { half_extents: [number, number] };
  transform: {
    affine: [number, number, number, number, number, number, number, number, number];
  };
}

const imageCache = new Map<string, HTMLImageElement>();

async function loadSvg(key: string, svgData: string): Promise<HTMLImageElement> {
  const cached = imageCache.get(key);
  if (cached) return cached;

  const img = new Image();
  const blob = new Blob([svgData], { type: 'image/svg+xml' });
  const url = URL.createObjectURL(blob);

  return new Promise((resolve, reject) => {
    img.onload = () => {
      imageCache.set(key, img);
      URL.revokeObjectURL(url);
      resolve(img);
    };
    img.onerror = () => {
      URL.revokeObjectURL(url);
      reject(new Error('Failed to load SVG'));
    };
    img.src = url;
  });
}

export function renderVectorImage(
  ctx: CanvasRenderingContext2D,
  strokeIndex: number,
  data: Record<string, unknown>,
) {
  const rect = data.rectangle as VectorImageRect | undefined;
  if (!rect) return;

  let hx = rect.cuboid.half_extents[0];
  let hy = rect.cuboid.half_extents[1];

  // Look up SVG from shared store (extracted on load) or from inline data (legacy)
  const ref = data._imgRef as string | undefined;
  let svgData: string | undefined;
  let intrinsicSize: [number, number] | undefined;

  if (ref) {
    const vec = imageStore.getVector(ref);
    if (vec) { svgData = vec.svg_data; intrinsicSize = vec.intrinsic_size; }
  } else {
    svgData = data.svg_data as string | undefined;
    intrinsicSize = data.intrinsic_size as [number, number] | undefined;
  }

  if (!svgData) return;

  // Fallback to intrinsic_size if half_extents is 0/missing
  if (hx < 0.5) hx = (intrinsicSize?.[0] ?? 0) / 2;
  if (hy < 0.5) hy = (intrinsicSize?.[1] ?? 0) / 2;

  const cacheKey = ref ?? `inline_vec_${strokeIndex}`;
  const img = imageCache.get(cacheKey);

  if (img) {
    ctx.save();
    const a = rect.transform.affine;
    ctx.transform(a[0], a[3], a[1], a[4], a[6], a[7]);
    ctx.drawImage(img, -hx, -hy, hx * 2, hy * 2);
    ctx.restore();
  } else {
    loadSvg(cacheKey, svgData);
  }
}

export function clearVectorImageCache() {
  imageCache.clear();
}
