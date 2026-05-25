// Registry for large immutable image data (base64, SVG).
// Extracted from stroke_components on load to reduce memory pressure.
// Each image is stored once and referenced by an opaque string key.

export interface BitmapData {
  base64_data: string;
  pixel_width: number;
  pixel_height: number;
}

export interface VectorData {
  svg_data: string;
  intrinsic_size: [number, number];
}

export type ImageRef = string; // "bitmap_0", "vector_1", etc.

function createImageStore() {
  const bitmaps = new Map<string, BitmapData>();
  const vectors = new Map<string, VectorData>();
  let nextId = 0;

  return {
    storeBitmap(data: BitmapData): ImageRef {
      const ref = `bmp_${nextId++}`;
      bitmaps.set(ref, data);
      return ref;
    },

    storeVector(data: VectorData): ImageRef {
      const ref = `vec_${nextId++}`;
      vectors.set(ref, data);
      return ref;
    },

    getBitmap(ref: ImageRef): BitmapData | undefined {
      return bitmaps.get(ref);
    },

    getVector(ref: ImageRef): VectorData | undefined {
      return vectors.get(ref);
    },

    clear() {
      bitmaps.clear();
      vectors.clear();
      nextId = 0;
    },
  };
}

export type ImageStore = ReturnType<typeof createImageStore>;

export const imageStore = createImageStore();
