// BitmapImage renderer: decodes base64 RGBA images and draws them to Canvas2D.
// Image data is stored in the shared imageStore to avoid duplicating large strings.

import { imageStore } from '@/store/imageStore';

interface BitmapImageRect {
  cuboid: { half_extents: [number, number] };
  transform: {
    affine: [number, number, number, number, number, number, number, number, number];
  };
}

const imageBitmapCache = new Map<string, ImageBitmap>();

async function getBitmap(key: string, base64: string, w: number, h: number): Promise<ImageBitmap> {
  const cached = imageBitmapCache.get(key);
  if (cached) return cached;

  const binary = atob(base64);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }

  const imageData = new ImageData(
    new Uint8ClampedArray(bytes.buffer, bytes.byteOffset, bytes.byteLength),
    w,
    h,
  );
  const bitmap = await createImageBitmap(imageData);
  imageBitmapCache.set(key, bitmap);
  return bitmap;
}

export function renderBitmapImage(
  ctx: CanvasRenderingContext2D,
  strokeIndex: number,
  data: Record<string, unknown>,
) {
  const rect = data.rectangle as BitmapImageRect | undefined;
  if (!rect) return;

  const hx = rect.cuboid.half_extents[0];
  const hy = rect.cuboid.half_extents[1];

  // Look up image from shared store (extracted on load) or from inline data (legacy)
  const ref = data._imgRef as string | undefined;
  let base64: string | undefined;
  let w: number | undefined;
  let h: number | undefined;

  if (ref) {
    const bmp = imageStore.getBitmap(ref);
    if (bmp) { base64 = bmp.base64_data; w = bmp.pixel_width; h = bmp.pixel_height; }
  } else {
    const img = data.image as Record<string, unknown> | undefined;
    if (img) { base64 = img.base64_data as string ?? img.data as string; w = img.pixel_width as number ?? 0; h = img.pixel_height as number ?? 0; }
  }

  if (!base64 || !w || !h) return;

  const cacheKey = ref ?? `inline_bmp_${strokeIndex}`;
  const bitmap = imageBitmapCache.get(cacheKey);

  if (bitmap) {
    ctx.save();
    const a = rect.transform.affine;
    ctx.transform(a[0], a[3], a[1], a[4], a[6], a[7]);
    ctx.drawImage(bitmap, -hx, -hy, hx * 2, hy * 2);
    ctx.restore();
  } else {
    getBitmap(cacheKey, base64, w, h);
  }
}

export function clearBitmapImageCache() {
  imageBitmapCache.clear();
}
