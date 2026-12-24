// File access: open and save a .rnote file, using the file picker where the
// browser has one and an upload or download otherwise.

export const EXTENSION = '.rnote';
export const MAX_FILE_BYTES = 400 * 1024 * 1024;
const MAX_NAME = 80;

interface PickerOptions {
  multiple?: boolean;
  excludeAcceptAllOption?: boolean;
  types?: Array<{ description: string; accept: Record<string, string[]> }>;
  mode?: 'read' | 'readwrite';
  suggestedName?: string;
}

interface WindowWithPickers extends Window {
  showOpenFilePicker?: (options: PickerOptions) => Promise<FileSystemFileHandle[]>;
  showSaveFilePicker?: (options: PickerOptions) => Promise<FileSystemFileHandle>;
}

export interface OpenedFile {
  name: string;
  bytes: Uint8Array;
  /** To save to the same file again. Null if the browser gave none. */
  handle: FileSystemFileHandle | null;
}

export interface SavedFile {
  /** The file handle to save to again, or null after a download. */
  handle: FileSystemFileHandle | null;
  /** How the file was written, for the message to the user. */
  how: 'picker' | 'download';
  name: string;
}

export type OpenResult = { status: 'ok'; file: OpenedFile } | { status: 'cancelled' };

const RTYPES = [{ description: 'Rnote note', accept: { 'application/octet-stream': [EXTENSION] } }];

function pickers(): WindowWithPickers {
  return window as WindowWithPickers;
}

export function hasOpenPicker(): boolean {
  return typeof pickers().showOpenFilePicker === 'function';
}

export function hasSavePicker(): boolean {
  return typeof pickers().showSaveFilePicker === 'function';
}

/** True when the user closed a picker or a dialog on purpose. */
export function isCancelled(error: unknown): boolean {
  return error instanceof DOMException && error.name === 'AbortError';
}

export function defaultFileName(): string {
  return `note${EXTENSION}`;
}

/** A safe .rnote name: the browser appends the extension in the picker. */
export function cleanFileName(name: string): string {
  const base = name.replace(/[\\/:*?"<>|\u0000-\u001f]/g, ' ').trim() || 'note';
  return base.slice(0, MAX_NAME);
}

export function withExtension(name: string): string {
  const base = cleanFileName(name);
  return base.toLowerCase().endsWith(EXTENSION) ? base : base + EXTENSION;
}

function checkSize(file: { size: number; name: string }): void {
  if (file.size > MAX_FILE_BYTES) {
    throw new Error(`${file.name} is too large to open here (${Math.round(file.size / 1024 / 1024)} MB).`);
  }
}

export async function openWithPicker(): Promise<OpenResult> {
  const show = pickers().showOpenFilePicker;
  if (!show) throw new Error('This browser has no file picker.');
  let picked: FileSystemFileHandle[];
  try {
    picked = await show({ multiple: false, excludeAcceptAllOption: true, types: RTYPES, mode: 'read' });
  } catch (error) {
    if (isCancelled(error)) return { status: 'cancelled' };
    try {
      // Some browsers refuse the type, for example on a sandboxed page.
      picked = await show({ multiple: false, excludeAcceptAllOption: false, mode: 'read' });
    } catch (retry) {
      if (isCancelled(retry)) return { status: 'cancelled' };
      throw retry;
    }
  }
  const first = picked[0];
  if (!first) return { status: 'cancelled' };
  const file = await first.getFile();
  checkSize(file);
  return { status: 'ok', file: { name: file.name, bytes: new Uint8Array(await file.arrayBuffer()), handle: first } };
}

/** After a cancelled picker, a download would close the page; return it instead. */
export function pickWithInput(input: HTMLInputElement): Promise<File | null> {
  return new Promise((resolve) => {
    const done = (file: File | null) => {
      input.removeEventListener('change', onChange);
      input.removeEventListener('cancel', onCancel);
      resolve(file);
    };
    const onChange = () => done(input.files?.[0] ?? null);
    const onCancel = () => done(null);
    input.addEventListener('change', onChange);
    input.addEventListener('cancel', onCancel);
    input.value = '';
    input.click();
  });
}

export async function readPicked(file: File): Promise<OpenedFile> {
  checkSize(file);
  return { name: file.name, bytes: new Uint8Array(await file.arrayBuffer()), handle: null };
}

export async function saveWithPicker(bytes: Uint8Array, name: string, handle: FileSystemFileHandle | null): Promise<SavedFile> {
  const suggested = withExtension(name || defaultFileName());
  let target = handle;
  let how: SavedFile['how'] = 'picker';
  if (!target) {
    const show = pickers().showSaveFilePicker;
    if (!show) throw new Error('This browser has no file picker.');
    target = await show({ suggestedName: suggested, excludeAcceptAllOption: true, types: RTYPES, mode: 'readwrite' });
  }
  const writable = await target.createWritable();
  try {
    await writable.write(bytes as unknown as BlobPart);
    await writable.close();
  } catch (error) {
    await writable.abort().catch(() => undefined);
    throw error;
  }
  return { handle: target, how, name: target.name || suggested };
}

export function download(bytes: Uint8Array, name: string): SavedFile {
  const fileName = withExtension(name || defaultFileName());
  const blob = new Blob([bytes as unknown as BlobPart], { type: 'application/octet-stream' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = fileName;
  a.style.display = 'none';
  document.body.append(a);
  a.click();
  a.remove();
  // Keep the link alive long enough for the download to start.
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
  return { handle: null, how: 'download', name: fileName };
}
