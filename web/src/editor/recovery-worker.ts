// File access for crash recovery. Runs in a worker, because only there every browser offers
// direct writing to private storage.
//
// Each window has a directory with two copies of the document, written in turn, so that a crash
// while writing leaves the other one intact. The first bytes hold a counter and the length. They
// are written last.

/** Only exists in workers, so the type definitions for pages do not include it. */
interface SyncAccessHandle {
  truncate(size: number): void;
  write(data: Uint8Array, options: { at: number }): number;
  flush(): void;
  close(): void;
}

const ROOT = 'recovery';
const HEADER = 24;
const COPIES = ['document-a', 'document-b'];
const LABEL = 'label';

export type Request =
  | { type: 'list' }
  | { type: 'write'; id: string; counter: number; time: number; label: string; document: Uint8Array; images: { name: string; pixels: Uint8Array }[] }
  | { type: 'read'; id: string }
  | { type: 'remove'; id: string };

export interface Copy {
  counter: number;
  time: number;
  document: Uint8Array;
}

const root = async () => (await navigator.storage.getDirectory()).getDirectoryHandle(ROOT, { create: true });

async function writeFile(dir: FileSystemDirectoryHandle, name: string, data: Uint8Array, header?: Float64Array) {
  const file = await dir.getFileHandle(name, { create: true });
  const access = await (
    file as unknown as { createSyncAccessHandle(): Promise<SyncAccessHandle> }
  ).createSyncAccessHandle();
  try {
    const start = header ? HEADER : 0;
    access.truncate(0);
    if (access.write(data, { at: start }) !== data.length) throw new Error('storage is full');
    access.flush();
    if (header) {
      access.write(new Uint8Array(header.buffer as ArrayBuffer), { at: 0 });
      access.flush();
    }
  } finally {
    access.close();
  }
}

async function readBytes(dir: FileSystemDirectoryHandle, name: string): Promise<Uint8Array | null> {
  try {
    return new Uint8Array(await (await (await dir.getFileHandle(name)).getFile()).arrayBuffer());
  } catch {
    return null;
  }
}

/** Complete copies, newest first. */
async function copies(dir: FileSystemDirectoryHandle): Promise<Copy[]> {
  const found: Copy[] = [];
  for (const name of COPIES) {
    const bytes = await readBytes(dir, name);
    if (!bytes || bytes.length <= HEADER) continue;
    const [counter, time, length] = new Float64Array(bytes.slice(0, HEADER).buffer);
    if (counter && length === bytes.length - HEADER) {
      found.push({ counter, time: time!, document: bytes.slice(HEADER) });
    }
  }
  return found.sort((a, b) => b.counter - a.counter);
}

async function handle(request: Request): Promise<unknown> {
  const base = await root();
  if (request.type === 'list') {
    const out: { id: string; time: number; label: string }[] = [];
    for await (const [id, entry] of base as unknown as AsyncIterable<[string, FileSystemHandle]>) {
      if (entry.kind !== 'directory') continue;
      const newest = (await copies(entry as FileSystemDirectoryHandle))[0];
      const label = await readBytes(entry as FileSystemDirectoryHandle, LABEL);
      out.push({ id, time: newest?.time ?? 0, label: new TextDecoder().decode(label ?? undefined) });
    }
    return out;
  }
  if (request.type === 'remove') {
    await base.removeEntry(request.id, { recursive: true }).catch(() => {});
    return null;
  }
  if (request.type === 'read') {
    const dir = await base.getDirectoryHandle(request.id);
    const images = new Map<string, Uint8Array>();
    for await (const [name] of dir as unknown as AsyncIterable<[string, FileSystemHandle]>) {
      const pixels = name.startsWith('image-') ? await readBytes(dir, name) : null;
      if (pixels) images.set(name.slice('image-'.length), pixels);
    }
    return { copies: await copies(dir), images };
  }
  const dir = await base.getDirectoryHandle(request.id, { create: true });
  // Images first, so that a complete document never refers to a missing one
  for (const { name, pixels } of request.images) await writeFile(dir, `image-${name}`, pixels);
  await writeFile(dir, LABEL, new TextEncoder().encode(request.label));
  const { counter, time, document } = request;
  await writeFile(dir, COPIES[counter % 2]!, document, new Float64Array([counter, time, document.length]));
  return null;
}

// One request after the other
let queue: Promise<void> = Promise.resolve();
self.onmessage = (event: MessageEvent<{ id: number; request: Request }>) => {
  const { id, request } = event.data;
  queue = queue.then(async () => {
    try {
      self.postMessage({ id, result: await handle(request) });
    } catch (error) {
      self.postMessage({ id, error: error instanceof Error ? error.message : String(error) });
    }
  });
};
