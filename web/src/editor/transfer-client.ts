// Import and export through a worker. Every operation gets a new worker, so that a crash or a
// cancelled operation can never affect another one.

import { cjk_files_for, type WebEngine } from '../engine-pkg/ink_web';
import type { Actions, Output, Picture, Reply, Request } from './transfer-worker';
import {
  TransferError,
  type DocExportPrefs,
  type DocPagesExportPrefs,
  type ExportResult,
  type PdfImportPrefs,
  type PdfSource,
  type SelectionExportPrefs,
  type Transfer,
  type TransferErrorCode,
  type TransferOptions,
} from './transfer';

export interface TransferHost {
  engine: WebEngine;
  fontUrls: string[];
  /** Large fonts by file name, which the worker only loads when they are needed. */
  cjkUrls: Record<string, string>;
  /** Fonts the user added. */
  extraFonts: Uint8Array[];
  /** Position in the document for a position in the drawing area. */
  toDocument(x: number, y: number): [number, number];
  /** Show what a call to the engine changed. */
  apply(bits: number): void;
  /** Replace the document. It counts as changed, because no .rnote file exists for it. */
  replaceDocument(bytes: Uint8Array): void;
}

/** Distance of inserted files from the upper left corner of the drawing area. */
const INSERT_OFFSET = 32;

const TYPES: Record<string, { mimeType: string; extension: string }> = {
  svg: { mimeType: 'image/svg+xml', extension: 'svg' },
  pdf: { mimeType: 'application/pdf', extension: 'pdf' },
  xopp: { mimeType: 'application/x-xopp', extension: 'xopp' },
  png: { mimeType: 'image/png', extension: 'png' },
  jpeg: { mimeType: 'image/jpeg', extension: 'jpg' },
};

const MESSAGES: Record<TransferErrorCode, string> = {
  'password-needed': 'This PDF is protected. Enter its password.',
  'password-wrong': 'The password is not correct.',
  'not-supported': 'This kind of file can not be read.',
  damaged: 'The file is damaged or uses something that is not supported.',
  'too-large': 'This is too large. Try a smaller scale.',
  'nothing-to-export': 'Nothing is selected.',
};

/** Errors of the engine start with a code, followed by a colon. */
export function toTransferError(message: string, crashed: boolean): Error {
  if (crashed) return new TransferError('damaged', MESSAGES.damaged);
  const [, code, detail] = /^([a-z-]+): ([^]*)$/.exec(message) ?? [];
  if (code !== undefined && code in MESSAGES) {
    const text = MESSAGES[code as TransferErrorCode];
    return new TransferError(code as TransferErrorCode, detail && code === 'damaged' ? `${text} (${detail})` : text);
  }
  return new Error(message);
}

class Session {
  private readonly worker = new Worker(new URL('./transfer-worker.ts', import.meta.url), { type: 'module' });
  private readonly waiting = new Map<number, { resolve: (v: unknown) => void; reject: (e: unknown) => void }>();
  private nextId = 0;
  private failure: unknown = null;

  constructor() {
    this.worker.onmessage = ({ data }: MessageEvent<Reply>) => {
      const call = this.waiting.get(data.id);
      this.waiting.delete(data.id);
      if (data.error === undefined) call?.resolve(data.result);
      else {
        const error = toTransferError(data.error, data.crashed === true);
        call?.reject(error);
        if (data.crashed) this.end(error);
      }
    };
    this.worker.onerror = () => this.end(toTransferError('', true));
  }

  call<K extends keyof Actions>(name: K, args: Parameters<Actions[K]>, transfer: Transferable[] = []): Promise<Awaited<ReturnType<Actions[K]>>> {
    if (this.failure !== null) return Promise.reject(this.failure);
    return new Promise((resolve, reject) => {
      const id = this.nextId++;
      this.waiting.set(id, { resolve: resolve as (v: unknown) => void, reject });
      this.worker.postMessage({ id, name, args } satisfies Request, transfer);
    });
  }

  end(reason: unknown): void {
    if (this.failure !== null) return;
    this.failure = reason;
    this.worker.terminate();
    for (const { reject } of this.waiting.values()) reject(reason);
    this.waiting.clear();
  }
}

export class TransferClient implements Transfer {
  constructor(private readonly host: TransferHost) {}

  private async open(signal?: AbortSignal): Promise<Session> {
    signal?.throwIfAborted();
    const session = new Session();
    signal?.addEventListener('abort', () => session.end(signal.reason), { once: true });
    await session.call('start', [this.host.fontUrls, this.host.extraFonts, this.host.cjkUrls]);
    return session;
  }

  private async run<T>(work: (session: Session) => Promise<T>, signal?: AbortSignal): Promise<T> {
    const session = await this.open(signal);
    try {
      return await work(session);
    } finally {
      session.end(new Error('This operation is finished.'));
    }
  }

  private async openDocument(session: Session): Promise<void> {
    await session.call('needFonts', [this.host.engine.cjk_files(true)]);
    const bytes = this.host.engine.save_for_transfer();
    await session.call('openDocument', [bytes], [bytes.buffer as ArrayBuffer]);
  }

  exportDocument(title: string, prefs: DocExportPrefs, options: TransferOptions = {}): Promise<ExportResult> {
    return this.run(async (session) => {
      options.onProgress?.(0, 1);
      await this.openDocument(session);
      const result = await session.call('exportDocument', [title, JSON.stringify(prefs)]);
      options.onProgress?.(1, 1);
      return collect([result], prefs.export_format);
    }, options.signal);
  }

  exportPages(prefs: DocPagesExportPrefs, options: TransferOptions = {}): Promise<ExportResult> {
    return this.run(async (session) => {
      await this.openDocument(session);
      const count = await session.call('pageCount', [prefs.page_order]);
      const pages: Output[] = [];
      for (let i = 0; i < count; i++) {
        options.onProgress?.(i, count);
        pages.push(await session.call('exportPage', [i, JSON.stringify(prefs)]));
      }
      options.onProgress?.(count, count);
      return collect(pages, prefs.export_format);
    }, options.signal);
  }

  async exportSelection(prefs: SelectionExportPrefs): Promise<ExportResult> {
    const content = this.host.engine.selection_for_export();
    if (content === undefined) throw new TransferError('nothing-to-export', MESSAGES['nothing-to-export']);
    return this.run(async (session) => {
      await session.call('needFonts', [this.host.engine.cjk_files(true)]);
      return collect([await session.call('exportSelection', [content, JSON.stringify(prefs)])], prefs.export_format);
    });
  }

  async insertImage(file: { bytes: Uint8Array; name: string }, at?: { x: number; y: number }): Promise<void> {
    const svg = /\.svgz?$/i.test(file.name) || /^\s*<(\?xml|!doctype svg|!--|svg)/i.test(new TextDecoder().decode(file.bytes.subarray(0, 200)));
    const picture = await this.run(async (session) => {
      if (svg) await session.call('needFonts', [cjk_files_for(new TextDecoder().decode(file.bytes))]);
      return session.call(svg ? 'readSvg' : 'readImage', [file.bytes]);
    });
    const { engine } = this.host;
    const [x, y] = this.position(at);
    const ratio = engine.fit_ratio(picture.width, picture.height, x, y);
    engine.import_cancel();
    this.add(picture, x, y, picture.width * ratio, picture.height * ratio, false);
    this.host.apply(engine.import_finish(false, performance.now()));
  }

  async openPdf(bytes: Uint8Array, password?: string): Promise<PdfSource> {
    const session = await this.open();
    let pageCount: number;
    try {
      pageCount = await session.call('openPdf', [bytes, password]);
    } catch (error) {
      session.end(error);
      throw error;
    }
    return {
      pageCount,
      insert: (prefs, options = {}) => this.insertPdf(session, pageCount, prefs, options),
      close: () => session.end(new Error('The PDF is closed.')),
    };
  }

  private async insertPdf(
    session: Session,
    pageCount: number,
    prefs: PdfImportPrefs,
    options: NonNullable<Parameters<PdfSource['insert']>[1]>,
  ): Promise<{ inserted: number; problems: string[] }> {
    const { engine } = this.host;
    const first = Math.min(Math.max(options.first ?? 1, 1), pageCount);
    const last = Math.min(Math.max(options.last ?? pageCount, first), pageCount);
    const [x, y] = this.position(options.at);
    const { format } = JSON.parse(engine.document_config()) as { format: { width: number; height: number } };
    const places = await session.call('placePdf', [JSON.stringify(prefs), first - 1, last, x, y, format.width, format.height]);
    const pages: { picture: Picture; place: (typeof places)[number] }[] = [];
    const problems: string[] = [];
    for (const [i, place] of places.entries()) {
      options.signal?.throwIfAborted();
      options.onProgress?.(i, places.length);
      try {
        const picture = await (prefs.pages_type === 'vector'
          ? session.call('pdfPageSvg', [place.page])
          : session.call('pdfPageBitmap', [place.page, place.width, prefs.bitmap_scalefactor]));
        pages.push({ picture, place });
      } catch (error) {
        // After a crash, the pages that were read so far are still usable
        problems.push(`Page ${place.page + 1} was left out. ${error instanceof Error ? error.message : ''}`.trim());
      }
    }
    options.signal?.throwIfAborted();
    options.onProgress?.(places.length, places.length);
    if (pages.length === 0) throw new TransferError('damaged', MESSAGES.damaged);
    // All at once, so that it is a single step for undo
    engine.import_cancel();
    for (const { picture, place } of pages) this.add(picture, place.x, place.y, place.width, place.height, true);
    this.host.apply(engine.import_finish(prefs.adjust_document, performance.now()));
    return { inserted: pages.length, problems };
  }

  async openXopp(bytes: Uint8Array, dpi: number): Promise<{ problems: string[] }> {
    const result = await this.run((session) => session.call('openXopp', [bytes, dpi]));
    this.host.replaceDocument(result.bytes);
    return { problems: result.problems };
  }

  private position(at?: { x: number; y: number }): [number, number] {
    if (at) return this.host.toDocument(at.x, at.y);
    const [x, y] = this.host.toDocument(INSERT_OFFSET, INSERT_OFFSET);
    const bounds = this.host.engine.document_bounds();
    return [Math.max(x, bounds[0]!), Math.max(y, bounds[1]!)];
  }

  private add(picture: Picture, x: number, y: number, width: number, height: number, isPage: boolean): void {
    const { engine } = this.host;
    if (picture.kind === 'svg') {
      engine.import_svg(picture.svg, picture.width, picture.height, x, y, width, height, isPage);
    } else {
      engine.import_bitmap(picture.pixels, picture.width, picture.height, x, y, width, height, isPage);
    }
  }
}

function collect(outputs: Output[], format: string): ExportResult {
  const problems = outputs.flatMap((o, i) => (outputs.length > 1 ? o.problems.map((p) => `Page ${i + 1}: ${p}`) : o.problems));
  return { files: outputs.map((o) => ({ bytes: o.bytes, ...TYPES[format]! })), problems };
}
