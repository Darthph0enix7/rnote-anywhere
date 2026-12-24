// Reads and writes .rnote files away from the page, so that large documents do not freeze it.
//
// Pixels make up most of a document. They are passed on separately, because the rest is small enough
// for the page to read and write in a moment.

import init, { DocumentFile, type WebEngine } from '../engine-pkg/ink_web';
import wasmUrl from '../engine-pkg/ink_web_bg.wasm?url';

export interface DocumentParts {
  /** The document as a file, with images that have no pixels. */
  light: Uint8Array;
  images: { key: bigint; pixels: Uint8Array }[];
}

export type Request = { id: number } & ({ type: 'split'; bytes: Uint8Array } | { type: 'join'; parts: DocumentParts });

export interface Reply {
  id: number;
  /** For `split`. Null if an image is damaged, which only the whole file can represent. */
  parts?: DocumentParts | null;
  /** For `join`. */
  bytes?: Uint8Array;
  error?: string;
  /** This worker can not be used any more. */
  crashed?: boolean;
}

export function takeParts(engine: WebEngine): DocumentParts | null {
  const images: DocumentParts['images'] = [];
  for (const key of engine.bitmap_keys()) {
    const pixels = engine.bitmap_pixels(key);
    if (!pixels) return null;
    images.push({ key, pixels });
  }
  return { light: engine.save_for_recovery(), images };
}

export function putParts(engine: WebEngine, { light, images }: DocumentParts): void {
  engine.load(light);
  for (const { key, pixels } of images) {
    if (!engine.restore_pixels(key, pixels)) throw new Error('An image does not fit into the document.');
  }
}

function work(request: Request): Omit<Reply, 'id'> {
  const file = new DocumentFile(request.type === 'split' ? request.bytes : request.parts.light);
  try {
    if (request.type === 'split') {
      const keys = file.take_pixels();
      if (!keys) return { parts: null };
      const images = Array.from(keys, (key, i) => ({ key, pixels: file.taken(i)! }));
      return { parts: { light: file.save(), images } };
    }
    for (const { key, pixels } of request.parts.images) {
      if (!file.put_pixels(key, pixels)) throw new Error('An image does not fit into the document.');
    }
    return { bytes: file.save() };
  } finally {
    file.free();
  }
}

// The page imports the functions above as well
if (typeof window === 'undefined' && typeof self !== 'undefined') {
  const ready = init({ module_or_path: wasmUrl });
  self.onmessage = async (event: MessageEvent<Request>) => {
    const { id } = event.data;
    try {
      await ready;
      const reply = work(event.data);
      const buffers = [reply.bytes, reply.parts?.light, ...(reply.parts?.images.map((i) => i.pixels) ?? [])];
      const transfer = buffers.flatMap((b) => (b ? [b.buffer as ArrayBuffer] : []));
      self.postMessage({ id, ...reply } satisfies Reply, { transfer });
    } catch (error) {
      const crashed = error instanceof WebAssembly.RuntimeError || error instanceof RangeError;
      self.postMessage({ id, error: error instanceof Error ? error.message : String(error), crashed } satisfies Reply);
    }
  };
}
