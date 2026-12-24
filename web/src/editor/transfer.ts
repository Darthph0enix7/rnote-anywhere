// Import and export. Field names of the settings are those of desktop Rnote's settings file.

export type SplitOrder = 'row_major' | 'column_major';

interface CommonExportPrefs {
  with_background: boolean;
  with_pattern: boolean;
  /** Dark strokes on a light background, to save ink. */
  optimize_printing: boolean;
}

export interface DocExportPrefs extends CommonExportPrefs {
  export_format: 'svg' | 'pdf' | 'xopp';
  page_order: SplitOrder;
}

export interface DocPagesExportPrefs extends CommonExportPrefs {
  export_format: 'svg' | 'png' | 'jpeg';
  page_order: SplitOrder;
  bitmap_scalefactor: number;
  jpg_quality: number;
}

export interface SelectionExportPrefs extends CommonExportPrefs {
  export_format: 'svg' | 'png' | 'jpeg';
  bitmap_scalefactor: number;
  jpg_quality: number;
  margin: number;
}

export interface PdfImportPrefs {
  /** Percent of the format width. Not used with adjust_document. */
  page_width_perc: number;
  page_spacing: 'continuous' | 'one_per_document_page';
  pages_type: 'bitmap' | 'vector';
  bitmap_scalefactor: number;
  /** Change format and layout of the document to fit the PDF. */
  adjust_document: boolean;
}

export const DOC_EXPORT_DEFAULTS: DocExportPrefs = {
  with_background: true,
  with_pattern: true,
  optimize_printing: false,
  export_format: 'pdf',
  page_order: 'row_major',
};

export const DOC_PAGES_EXPORT_DEFAULTS: DocPagesExportPrefs = {
  with_background: true,
  with_pattern: true,
  optimize_printing: false,
  export_format: 'svg',
  page_order: 'row_major',
  bitmap_scalefactor: 1.8,
  jpg_quality: 85,
};

export const SELECTION_EXPORT_DEFAULTS: SelectionExportPrefs = {
  with_background: true,
  with_pattern: false,
  optimize_printing: false,
  export_format: 'svg',
  bitmap_scalefactor: 1.8,
  jpg_quality: 85,
  margin: 12,
};

export const PDF_IMPORT_DEFAULTS: PdfImportPrefs = {
  page_width_perc: 50,
  page_spacing: 'continuous',
  pages_type: 'vector',
  bitmap_scalefactor: 1.8,
  adjust_document: false,
};

export const XOPP_IMPORT_DPI = 96;

export interface ExportedFile {
  bytes: Uint8Array;
  mimeType: string;
  /** Without the dot. */
  extension: string;
}

export interface ExportResult {
  /** One file, or one per page. */
  files: ExportedFile[];
  /** Things on the page that could not be exported, in plain words. Empty if all went well. */
  problems: string[];
}

/** `done` of `total` pages are finished. */
export type Progress = (done: number, total: number) => void;

export interface TransferOptions {
  onProgress?: Progress;
  /** Aborting rejects with an AbortError. Nothing is inserted then. */
  signal?: AbortSignal;
}

/** A PDF that was opened, but not inserted yet. */
export interface PdfSource {
  pageCount: number;
  /**
   * Insert pages. `first` and `last` count from 1 and are both included. `at` is a position in the
   * drawing area in CSS pixels, by default near its upper left corner.
   */
  insert(
    prefs: PdfImportPrefs,
    options?: TransferOptions & { first?: number; last?: number; at?: { x: number; y: number } },
  ): Promise<{ inserted: number; problems: string[] }>;
  close(): void;
}

export type TransferErrorCode =
  | 'password-needed'
  | 'password-wrong'
  | 'not-supported'
  | 'damaged'
  | 'too-large'
  | 'nothing-to-export';

/** `message` is written for the user. */
export class TransferError extends Error {
  constructor(
    readonly code: TransferErrorCode,
    message: string,
  ) {
    super(message);
    this.name = 'TransferError';
  }
}

export interface Transfer {
  exportDocument(title: string, prefs: DocExportPrefs, options?: TransferOptions): Promise<ExportResult>;
  exportPages(prefs: DocPagesExportPrefs, options?: TransferOptions): Promise<ExportResult>;
  exportSelection(prefs: SelectionExportPrefs): Promise<ExportResult>;
  /** Insert a PNG, JPEG or SVG file and select it. */
  insertImage(file: { bytes: Uint8Array; name: string }, at?: { x: number; y: number }): Promise<void>;
  openPdf(bytes: Uint8Array, password?: string): Promise<PdfSource>;
  /** Replace the document with the content of a Xournal++ file. Unsaved changes are lost. */
  openXopp(bytes: Uint8Array, dpi: number): Promise<{ problems: string[] }>;
}

const missing = () => Promise.reject(new TransferError('not-supported', 'This is not available yet.'));

/** Stands in until the engine provides these functions. */
export const unavailableTransfer: Transfer = {
  exportDocument: missing,
  exportPages: missing,
  exportSelection: missing,
  insertImage: missing,
  openPdf: missing,
  openXopp: missing,
};
