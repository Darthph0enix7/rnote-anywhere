// Keeps a copy of unsaved work in private browser storage, separately for every open window.

import type { Copy, Request } from './recovery-worker';

export interface UnsavedDocument {
  id: string;
  /** When the copy was written, in milliseconds since 1970. */
  time: number;
  /** What the editor was told to store with it, or an empty text. */
  label: string;
}

const lockName = (id: string) => `rnote-recovery-${id}`;

export class Recovery {
  /** Images that are stored already. They never change, so each is written once. */
  readonly images = new Set<string>();
  private counter = 0;
  private nextId = 0;
  private id = '';
  private release = () => {};
  private readonly waiting = new Map<number, { resolve: (v: unknown) => void; reject: (e: Error) => void }>();

  static async open(): Promise<Recovery | null> {
    if (!window.isSecureContext || !navigator.storage?.getDirectory || !navigator.locks) return null;
    const worker = new Worker(new URL('./recovery-worker.ts', import.meta.url), { type: 'module' });
    const recovery = new Recovery(worker);
    try {
      await recovery.call({ type: 'list' });
      await recovery.begin();
      return recovery;
    } catch (error) {
      console.warn('Private storage is not available, so unsaved work can not be recovered.', error);
      worker.terminate();
      return null;
    }
  }

  private constructor(private readonly worker: Worker) {
    worker.onmessage = (event: MessageEvent<{ id: number; result?: unknown; error?: string }>) => {
      const { id, result, error } = event.data;
      const call = this.waiting.get(id);
      this.waiting.delete(id);
      if (error === undefined) call?.resolve(result);
      else call?.reject(new Error(error));
    };
    worker.onerror = (event) => {
      for (const call of this.waiting.values()) call.reject(new Error(event.message));
      this.waiting.clear();
    };
  }

  private call(request: Request): Promise<unknown> {
    return new Promise((resolve, reject) => {
      const id = this.nextId++;
      this.waiting.set(id, { resolve, reject });
      this.worker.postMessage({ id, request });
    });
  }

  /** Start a new directory. The lock tells other windows that it is in use, and ends with this one. */
  private async begin(): Promise<void> {
    this.release();
    this.images.clear();
    this.counter = 0;
    this.id = crypto.randomUUID();
    await new Promise<void>((held) => {
      void navigator.locks.request(lockName(this.id), () => {
        held();
        return new Promise<void>((release) => (this.release = release));
      });
    });
  }

  async write(document: Uint8Array, images: { name: string; pixels: Uint8Array }[], label: string): Promise<void> {
    const id = this.id;
    const counter = ++this.counter;
    await this.call({ type: 'write', id, counter, time: Date.now(), label, document, images });
    if (id === this.id) for (const image of images) this.images.add(image.name);
  }

  /** The document is saved or replaced, so its copy is not needed any more. */
  async clear(): Promise<void> {
    if (this.counter === 0) return;
    const old = this.id;
    await this.begin();
    await this.call({ type: 'remove', id: old });
  }

  async find(): Promise<UnsavedDocument[]> {
    const all = (await this.call({ type: 'list' })) as UnsavedDocument[];
    const used = new Set((await navigator.locks.query()).held?.map((lock) => lock.name));
    const free = all.filter(({ id }) => !used.has(lockName(id)));
    for (const { id, time } of free) if (time === 0) void this.discard(id);
    return free.filter(({ time }) => time !== 0).sort((a, b) => b.time - a.time);
  }

  async read(id: string): Promise<{ document: Uint8Array; images: Map<string, Uint8Array> }> {
    const result = (await this.call({ type: 'read', id })) as { copies: Copy[]; images: Map<string, Uint8Array> };
    const newest = result.copies[0];
    if (!newest) throw new Error('The recovery copy is damaged.');
    return { document: newest.document, images: result.images };
  }

  async discard(id: string): Promise<void> {
    await this.call({ type: 'remove', id });
  }

  close(): void {
    this.release();
    this.worker.terminate();
  }
}
