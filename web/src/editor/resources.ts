// Images, SVGs and text: strokes that need browser features to be drawn.

import { StrokeKind, type WebEngine } from '../engine-pkg/ink_web';
import type { Ctx } from './replay';
import { drawText, type TextStroke } from './text';

type Picture = ImageBitmap | HTMLImageElement;

/** Canvas stores straight alpha, the file format premultiplied alpha. */
export function unpremultiply(pixels: Uint8Array): Uint8ClampedArray<ArrayBuffer> {
  const out = new Uint8ClampedArray(pixels.length);
  for (let i = 0; i < pixels.length; i += 4) {
    const alpha = pixels[i + 3]!;
    const f = alpha === 0 ? 0 : 255 / alpha;
    out[i] = pixels[i]! * f;
    out[i + 1] = pixels[i + 1]! * f;
    out[i + 2] = pixels[i + 2]! * f;
    out[i + 3] = alpha;
  }
  return out;
}

export class StrokeResources {
  private readonly pictures = new Map<bigint, Picture | 'loading' | 'failed'>();

  constructor(
    private readonly engine: WebEngine,
    private readonly onReady: () => void,
  ) {}

  clear(): void {
    for (const key of [...this.pictures.keys()]) this.forget(key);
  }

  forget(key: bigint): void {
    const picture = this.pictures.get(key);
    if (typeof ImageBitmap !== 'undefined' && picture instanceof ImageBitmap) picture.close();
    this.pictures.delete(key);
  }

  draw(ctx: Ctx, key: bigint): void {
    const kind = this.engine.stroke_kind(key);
    if (kind === StrokeKind.Text) return this.drawText(ctx, key);
    const place = this.engine.image_placement(key);
    if (!place) return;
    let picture = this.pictures.get(key);
    if (picture === undefined) {
      picture = 'loading';
      this.pictures.set(key, picture);
      void this.load(key, kind === StrokeKind.Svg, place[8]!, place[9]!);
    }
    const [a, b, c, d, e, f, hw, hh] = place as unknown as number[];
    ctx.save();
    ctx.transform(a!, b!, c!, d!, e!, f!);
    if (typeof picture === 'string') {
      ctx.fillStyle = picture === 'failed' ? 'rgba(200, 60, 60, 0.25)' : 'rgba(128, 128, 128, 0.15)';
      ctx.fillRect(-hw!, -hh!, 2 * hw!, 2 * hh!);
    } else {
      ctx.imageSmoothingQuality = 'high';
      ctx.drawImage(picture, -hw!, -hh!, 2 * hw!, 2 * hh!);
    }
    ctx.restore();
  }

  private async load(key: bigint, svg: boolean, width: number, height: number): Promise<void> {
    let result: Picture | 'failed' = 'failed';
    try {
      result = svg ? await this.loadSvg(key) : await this.loadBitmap(key, width, height);
    } catch (error) {
      console.warn('An image in this document could not be shown.', error);
    }
    // The stroke may have changed or disappeared in the meantime
    if (this.pictures.get(key) !== 'loading') return;
    this.pictures.set(key, result);
    this.onReady();
  }

  private async loadBitmap(key: bigint, width: number, height: number): Promise<Picture> {
    const pixels = this.engine.bitmap_pixels(key);
    if (!pixels) throw new Error('damaged bitmap data');
    return createImageBitmap(new ImageData(unpremultiply(pixels), width, height));
  }

  private async loadSvg(key: bigint): Promise<Picture> {
    const data = this.engine.svg_data(key);
    if (data === undefined) throw new Error('missing SVG data');
    const url = URL.createObjectURL(new Blob([data], { type: 'image/svg+xml' }));
    try {
      // Browsers do not run scripts or load external files for SVGs used as an image
      const image = new Image();
      image.src = url;
      await image.decode();
      return image;
    } finally {
      URL.revokeObjectURL(url);
    }
  }

  private drawText(ctx: Ctx, key: bigint): void {
    const json = this.engine.text_data(key);
    if (json) drawText(ctx, JSON.parse(json) as TextStroke);
  }
}
