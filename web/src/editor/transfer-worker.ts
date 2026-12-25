// Runs import and export. It has its own copy of the engine: a damaged file can crash it, and then
// only this worker is lost, not the open document.

import init, {
  add_font,
  decode_image,
  export_selection,
  Exporter,
  import_xopp,
  normalize_svg,
  PdfFile,
} from '../engine-pkg/ink_web_transfer';
import wasmUrl from '../engine-pkg/ink_web_transfer_bg.wasm?url';

export interface Placed {
  page: number;
  x: number;
  y: number;
  width: number;
  height: number;
}

export type Picture =
  | { kind: 'svg'; svg: string; width: number; height: number }
  | { kind: 'bitmap'; pixels: Uint8Array; width: number; height: number };

export interface Output {
  bytes: Uint8Array;
  problems: string[];
}

let exporter: Exporter | null = null;
let pdf: PdfFile | null = null;

function opened<T>(value: T | null): T {
  if (value === null) throw new Error('Nothing is open.');
  return value;
}

const output = (o: { bytes: Uint8Array; problems: string[] }): Output => ({ bytes: o.bytes, problems: o.problems });

/** Large fonts by file name, until they are loaded. */
const cjkUrls = new Map<string, string>();

const actions = {
  async start(fontUrls: string[], fonts: Uint8Array[], largeFonts: Record<string, string>): Promise<void> {
    await init({ module_or_path: wasmUrl });
    for (const [file, url] of Object.entries(largeFonts)) cjkUrls.set(file, url);
    const files = await Promise.allSettled(
      fontUrls.map(async (url) => {
        const response = await fetch(url);
        if (!response.ok) throw new Error(`${url}: ${response.status}`);
        return new Uint8Array(await response.arrayBuffer());
      }),
    );
    for (const file of files) if (file.status === 'fulfilled') add_font(file.value);
    for (const font of fonts) add_font(font);
  },
  /** Without the font, the export goes on and has boxes. */
  async needFonts(files: string[]): Promise<void> {
    for (const file of files) {
      const url = cjkUrls.get(file);
      if (!url) continue;
      try {
        const response = await fetch(url);
        if (!response.ok) throw new Error(`${response.status}`);
        add_font(new Uint8Array(await response.arrayBuffer()));
        cjkUrls.delete(file);
      } catch (error) {
        console.warn(`The font ${file} could not be loaded.`, error);
      }
    }
  },
  openDocument(bytes: Uint8Array): void {
    exporter = new Exporter(bytes);
  },
  exportDocument: (title: string, prefs: string): Output => output(opened(exporter).document(title, prefs)),
  pageCount: (order: string): number => opened(exporter).select_pages(order),
  exportPage: (index: number, prefs: string): Output => output(opened(exporter).page(index, prefs)),
  exportSelection: (content: string, prefs: string): Output => output(export_selection(content, prefs)),
  openPdf(bytes: Uint8Array, password: string | undefined): number {
    pdf = new PdfFile(bytes, password);
    return pdf.page_count();
  },
  /** `first` and `last` count from 0, `last` is not included. */
  placePdf(prefs: string, first: number, last: number, x: number, y: number, width: number, height: number): Placed[] {
    const n = opened(pdf).place(prefs, first, last, x, y, width, height);
    return Array.from({ length: n.length / 5 }, (_, i) => {
      const [page, px, py, w, h] = n.subarray(i * 5) as unknown as [number, number, number, number, number];
      return { page, x: px, y: py, width: w, height: h };
    });
  },
  pdfPageSvg(page: number): Picture {
    const { svg, width, height } = opened(pdf).page_svg(page);
    return { kind: 'svg', svg, width, height };
  },
  pdfPageBitmap(page: number, placedWidth: number, scale: number): Picture {
    const { pixels, width, height } = opened(pdf).page_bitmap(page, placedWidth, scale);
    return { kind: 'bitmap', pixels, width, height };
  },
  readImage(bytes: Uint8Array): Picture {
    const { pixels, width, height } = decode_image(bytes);
    return { kind: 'bitmap', pixels, width, height };
  },
  readSvg(bytes: Uint8Array): Picture {
    const { svg, width, height } = normalize_svg(new TextDecoder('utf-8', { fatal: true }).decode(bytes));
    return { kind: 'svg', svg, width, height };
  },
  openXopp: (bytes: Uint8Array, dpi: number): Output => output(import_xopp(bytes, dpi)),
};

export type Actions = typeof actions;

export interface Request {
  id: number;
  name: keyof Actions;
  args: unknown[];
}

export interface Reply {
  id: number;
  result?: unknown;
  error?: string;
  /** The engine in this worker can not be used any more. */
  crashed?: boolean;
}

function buffers(value: unknown): Transferable[] {
  if (value instanceof Uint8Array) return [value.buffer as ArrayBuffer];
  if (typeof value !== 'object' || value === null) return [];
  return Object.values(value).flatMap((v) => (v instanceof Uint8Array ? [v.buffer as ArrayBuffer] : []));
}

let queue: Promise<void> = Promise.resolve();
self.onmessage = (event: MessageEvent<Request>) => {
  const { id, name, args } = event.data;
  queue = queue.then(async () => {
    try {
      const result: unknown = await (actions[name] as (...a: unknown[]) => unknown)(...args);
      self.postMessage({ id, result } satisfies Reply, { transfer: buffers(result) });
    } catch (error) {
      const crashed = error instanceof WebAssembly.RuntimeError || error instanceof RangeError;
      const message = error instanceof Error ? error.message : String(error);
      self.postMessage({ id, error: message, crashed } satisfies Reply);
    }
  });
};
