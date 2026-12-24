// Access to the worker that reads and writes documents. It is shared by all open notes.

import type { DocumentParts, Reply, Request } from './document-worker';

type Call = { resolve: (reply: Reply) => void; reject: (error: Error) => void };

/** The worker could not be used. The page has to do the work itself then. */
class WorkerUnavailable extends Error {}

let worker: Worker | null = null;
let nextId = 0;
const waiting = new Map<number, Call>();

function stop(error: Error): void {
  worker?.terminate();
  worker = null;
  for (const { reject } of waiting.values()) reject(error);
  waiting.clear();
}

function start(): Worker {
  const created = new Worker(new URL('./document-worker.ts', import.meta.url), { type: 'module' });
  created.onmessage = ({ data }: MessageEvent<Reply>) => {
    const call = waiting.get(data.id);
    waiting.delete(data.id);
    if (data.error === undefined) call?.resolve(data);
    else {
      console.info('Document worker:', data.error);
      call?.reject(new Error('The file is damaged, or not an Rnote file.'));
    }
    // Others may only have been waiting behind the file that caused it
    if (data.crashed) stop(new WorkerUnavailable('The worker stopped.'));
  };
  created.onerror = () => stop(new WorkerUnavailable('The worker could not start.'));
  return created;
}

function call(request: Omit<Request, 'id'>, transfer: Transferable[]): Promise<Reply> {
  return new Promise((resolve, reject) => {
    const id = nextId++;
    waiting.set(id, { resolve, reject });
    worker ??= start();
    worker.postMessage({ id, ...request }, transfer);
  });
}

/** A document that was read, but is not shown yet. */
export type ReadDocument = { parts: DocumentParts } | { whole: Uint8Array };

/** Rejects if the file is damaged. */
export async function readDocument(bytes: Uint8Array): Promise<ReadDocument> {
  try {
    const { parts } = await call({ type: 'split', bytes } as Omit<Request, 'id'>, []);
    return parts ? { parts } : { whole: bytes };
  } catch (error) {
    if (error instanceof WorkerUnavailable) return { whole: bytes };
    throw error;
  }
}

/** Returns null if the worker failed. The page has to write the document itself then. */
export async function writeDocument(parts: DocumentParts): Promise<Uint8Array | null> {
  try {
    const transfer = [parts.light, ...parts.images.map((i) => i.pixels)].map((b) => b.buffer as ArrayBuffer);
    return (await call({ type: 'join', parts } as Omit<Request, 'id'>, transfer)).bytes ?? null;
  } catch (error) {
    console.warn('The document could not be written in the background.', error);
    return null;
  }
}
