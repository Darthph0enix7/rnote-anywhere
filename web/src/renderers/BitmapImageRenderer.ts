// BitmapImage renderer: decodes base64 RGBA images and draws them to Canvas2D.
// Uses ImageBitmap for GPU-accelerated rendering with affine transform support.

interface BitmapImageRect {
  cuboid: { half_extents: [number, number] };
  transform: {
    affine: [number, number, number, number, number, number, number, number, number];
  };
}

interface BitmapImageData {
  image: {
    data: string;              // base64-encoded RGBA8-premultiplied pixels
    pixel_width: number;
    pixel_height: number;
    memory_format: string;
  };
  rectangle: BitmapImageRect;
}

const imageBitmapCache = new Map<number, ImageBitmap>();

async function decodeBitmapImage(index: number, data: BitmapImageData): Promise<ImageBitmap> {
  const cached = imageBitmapCache.get(index);
  if (cached) return cached;

  const base64 = data.image.data;
  const w = data.image.pixel_width;
  const h = data.image.pixel_height;

  // atob-based base64 decode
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
  imageBitmapCache.set(index, bitmap);
  return bitmap;
}

export function renderBitmapImage(
  ctx: CanvasRenderingContext2D,
  index: number,
  data: BitmapImageData,
) {
  const rect = data.rectangle;
  if (!rect) return;

  const hx = rect.cuboid.half_extents[0];
  const hy = rect.cuboid.half_extents[1];

  // Try cached bitmap
  const bitmap = imageBitmapCache.get(index);

  if (bitmap) {
    ctx.save();

    // Apply the rectangle's affine transform (position + rotation + scale)
    const a = rect.transform.affine;
    ctx.transform(a[0], a[3], a[1], a[4], a[6], a[7]);

    ctx.drawImage(bitmap, -hx, -hy, hx * 2, hy * 2);

    ctx.restore();
  } else {
    // Initiate async decode; it will appear on next frame
    decodeBitmapImage(index, data);
  }
}

/** Clear the image cache (called when document is unloaded). */
export function clearBitmapImageCache() {
  imageBitmapCache.clear();
}
