// Capability table detection for the probe page. Every check is wrapped so a
// missing feature becomes null / false with a note, never a thrown error.

import type { CapabilitySnapshot } from '../lib/report';

/** Run `fn`, returning null on any error. */
function safe<T>(fn: () => T): T | null {
  try {
    return fn();
  } catch {
    return null;
  }
}

/** Measure the display refresh rate over a short burst of animation frames. */
export async function measureRefreshRate(sampleMs = 600): Promise<number | null> {
  if (typeof requestAnimationFrame !== 'function') return null;
  try {
    const deltas: number[] = [];
    let last = performance.now();
    const start = last;
    await new Promise<void>((resolve) => {
      const tick = (now: number) => {
        deltas.push(now - last);
        last = now;
        if (now - start >= sampleMs) resolve();
        else requestAnimationFrame(tick);
      };
      requestAnimationFrame(tick);
    });
    const usable = deltas.filter((d) => d > 0 && d < 200).sort((a, b) => a - b);
    if (usable.length === 0) return null;
    const median = usable[Math.floor(usable.length / 2)]!;
    return median > 0 ? Math.round((1000 / median) * 10) / 10 : null;
  } catch {
    return null;
  }
}

function probePointerRawUpdate(): boolean | null {
  if (typeof window === 'undefined') return null;
  return 'onpointerrawupdate' in window || 'onpointerrawupdate' in HTMLElement.prototype;
}

function probeCoalescedEvents(): boolean | null {
  if (typeof PointerEvent === 'undefined') return null;
  return typeof PointerEvent.prototype.getCoalescedEvents === 'function';
}

function probePredictedEvents(): boolean | null {
  if (typeof PointerEvent === 'undefined') return null;
  return typeof PointerEvent.prototype.getPredictedEvents === 'function';
}

function probeFilePickers(): boolean | null {
  if (typeof window === 'undefined') return null;
  const w = window as unknown as Record<string, unknown>;
  return typeof w.showOpenFilePicker === 'function' && typeof w.showSaveFilePicker === 'function';
}

/**
 * Actually write a small file to private origin storage (OPFS) and read it
 * back, so the result reflects real access rather than mere API presence.
 */
export async function probePrivateFileStorage(): Promise<{ ok: boolean | null; note: string }> {
  try {
    const storage = (navigator as unknown as { storage?: StorageManager }).storage;
    if (!storage || typeof storage.getDirectory !== 'function') {
      return { ok: null, note: 'navigator.storage.getDirectory is not available' };
    }
    const root = await storage.getDirectory();
    const name = 'rnote-probe-write-test.bin';
    const payload = new Uint8Array([0x52, 0x4e, 0x4f, 0x54, 0x45]); // "RNOTE"
    const handle = await root.getFileHandle(name, { create: true });
    const writable = await handle.createWritable();
    await writable.write(payload);
    await writable.close();

    const readBack = await handle.getFile();
    const bytes = new Uint8Array(await readBack.arrayBuffer());
    const matches =
      bytes.length === payload.length && bytes.every((b, i) => b === payload[i]);
    await root.removeEntry(name).catch(() => undefined);
    return {
      ok: matches,
      note: matches
        ? `wrote and read back ${payload.length} bytes in OPFS`
        : `read back ${bytes.length} bytes but contents did not match`,
    };
  } catch (err) {
    return { ok: false, note: `OPFS failed: ${String(err)}` };
  }
}

/** Check whether OffscreenCanvas 2D works inside a worker (quick probe). */
function probeOffscreenWorker(): Promise<boolean | null> {
  if (typeof Worker === 'undefined' || typeof OffscreenCanvas === 'undefined' || typeof Blob === 'undefined') {
    return Promise.resolve(null);
  }
  return new Promise((resolve) => {
    let worker: Worker;
    try {
      const source = `
        try {
          const c = new OffscreenCanvas(8, 8);
          const ctx = c.getContext('2d');
          self.postMessage({ ok: !!ctx && typeof ctx.fillRect === 'function' });
        } catch (e) { self.postMessage({ ok: false, error: String(e) }); }
      `;
      const url = URL.createObjectURL(new Blob([source], { type: 'text/javascript' }));
      worker = new Worker(url);
      const timer = setTimeout(() => {
        worker.terminate();
        URL.revokeObjectURL(url);
        resolve(null);
      }, 3000);
      worker.onmessage = (event: MessageEvent<{ ok?: boolean }>) => {
        clearTimeout(timer);
        worker.terminate();
        URL.revokeObjectURL(url);
        resolve(event.data?.ok === true);
      };
      worker.onerror = () => {
        clearTimeout(timer);
        worker.terminate();
        URL.revokeObjectURL(url);
        resolve(false);
      };
    } catch {
      resolve(null);
    }
  });
}

/** Gather the whole capability snapshot. Never throws. */
export async function gatherCapabilities(
  desynchronizedRequested: boolean,
  desynchronizedReported: boolean | null,
): Promise<CapabilitySnapshot> {
  const privateStorage = await probePrivateFileStorage();
  const refresh = await measureRefreshRate();
  const offscreenWorker = await probeOffscreenWorker();
  const nav = navigator as unknown as Record<string, unknown>;
  const screenInfo = safe(() => ({
    width: screen.width,
    height: screen.height,
  }));

  return {
    isSecureContext: safe(() => window.isSecureContext) ?? null,
    canvasDesynchronizedRequested: desynchronizedRequested,
    canvasDesynchronizedReported: desynchronizedReported,
    pointerrawupdate: probePointerRawUpdate(),
    coalescedEvents: probeCoalescedEvents(),
    predictedEvents: probePredictedEvents(),
    navigatorInk: safe(() => typeof nav.ink !== 'undefined'),
    offscreenCanvas2DInWorker: offscreenWorker,
    privateFileStorage: privateStorage.ok,
    privateFileStorageNote: privateStorage.note,
    filePickers: probeFilePickers(),
    devicePixelRatio: safe(() => window.devicePixelRatio) ?? null,
    screenSize: screenInfo,
    measuredRefreshRateHz: refresh,
    hardwareConcurrency: safe(() => navigator.hardwareConcurrency) ?? null,
    deviceMemory: safe(() => (nav.deviceMemory as number | undefined) ?? null),
    userAgent: safe(() => navigator.userAgent) ?? null,
  };
}

/** Human-readable rendering of a tri-state value for the capability table. */
export function formatTri(value: boolean | null | undefined): string {
  if (value === true) return 'yes';
  if (value === false) return 'no';
  return 'not available';
}
