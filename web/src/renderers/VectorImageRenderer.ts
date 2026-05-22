// VectorImage renderer: draws embedded SVG images to Canvas2D.
// Uses Blob URL + Image element for SVG rendering.

interface VectorImageRect {
  cuboid: { half_extents: [number, number] };
  transform: {
    affine: [number, number, number, number, number, number, number, number, number];
  };
}

export interface VectorImageData {
  svg_data: string;
  intrinsic_size: [number, number];
  rectangle: VectorImageRect;
}

const imageCache = new Map<number, HTMLImageElement>();

async function decodeVectorImage(index: number, svgData: string): Promise<HTMLImageElement> {
  const cached = imageCache.get(index);
  if (cached) return cached;

  const img = new Image();
  const blob = new Blob([svgData], { type: 'image/svg+xml' });
  const url = URL.createObjectURL(blob);

  return new Promise((resolve, reject) => {
    img.onload = () => {
      imageCache.set(index, img);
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
  index: number,
  data: VectorImageData,
) {
  const rect = data.rectangle;
  if (!rect) return;

  const hx = rect.cuboid.half_extents[0];
  const hy = rect.cuboid.half_extents[1];

  const img = imageCache.get(index);

  if (img) {
    ctx.save();
    const a = rect.transform.affine;
    ctx.transform(a[0], a[3], a[1], a[4], a[6], a[7]);
    ctx.drawImage(img, -hx, -hy, hx * 2, hy * 2);
    ctx.restore();
  } else {
    decodeVectorImage(index, data.svg_data);
  }
}

export function clearVectorImageCache() {
  imageCache.clear();
}
