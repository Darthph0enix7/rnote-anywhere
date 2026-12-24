// File helpers used by the dialogs: save an export to disk, or show the
// browser's print dialog for a PDF made by the exporter.
import { download } from './files';

export const XOPP_IMPORT_DPI = 96;

/** A plain message for a failed import or export. */
export function transferErrorText(error: unknown): string {
  if (error && typeof error === 'object' && 'message' in error) {
    const message = String((error as { message: unknown }).message ?? '');
    if (message) return message.endsWith('.') ? message : message + '.';
  }
  return 'Please try again.';
}

/** Sends one exported file to the downloads of the browser. */
export function saveExportedFile(file: { bytes: Uint8Array; mimeType: string; extension: string }, baseName: string): void {
  const name = baseName.toLowerCase().endsWith('.' + file.extension) ? baseName : baseName + '.' + file.extension;
  const blob = new Blob([file.bytes as unknown as BlobPart], { type: file.mimeType || 'application/octet-stream' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = name;
  a.style.display = 'none';
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
}

/** Opens a PDF in a hidden frame so the browser can print it. */
export function printPdf(bytes: Uint8Array, mimeType = 'application/pdf'): Promise<void> {
  const blob = new Blob([bytes as unknown as BlobPart], { type: mimeType });
  const url = URL.createObjectURL(blob);
  return new Promise((resolve) => {
    const frame = document.createElement('iframe');
    frame.style.position = 'fixed';
    frame.style.right = '0';
    frame.style.bottom = '0';
    frame.style.width = '0';
    frame.style.height = '0';
    frame.style.border = '0';
    frame.src = url;
    frame.onload = () => {
      setTimeout(() => {
        try {
          frame.contentWindow?.focus();
          frame.contentWindow?.print();
        } catch {
          // A blocked print is reported by the browser itself.
        }
        resolve();
      }, 300);
    };
    document.body.append(frame);
    setTimeout(() => {
      URL.revokeObjectURL(url);
      frame.remove();
    }, 60_000);
  });
}

/** Kept for callers that used the old helper. */
export function exportBaseName(title: string): string {
  return (title || 'Rnote').replace(/[\\/:*?"<>|]/g, ' ').trim() || 'Rnote';
}

void download;
