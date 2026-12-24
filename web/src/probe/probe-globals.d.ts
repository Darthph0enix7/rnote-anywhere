// Ambient types for the probe page. Plain TypeScript, no Svelte.

export {};

declare global {
  interface Navigator {
    /** Not in standard lib.dom: the experimental Ink API. */
    ink?: unknown;
    /** Not in standard lib.dom yet: Chromium-only device hints. */
    deviceMemory?: number;
    /** File System Access pickers. */
    showOpenFilePicker?: (options?: unknown) => Promise<FileSystemFileHandle[]>;
    showSaveFilePicker?: (options?: unknown) => Promise<FileSystemFileHandle>;
  }

  interface PointerEvent {
    /** Chromium exposes the raw pointer update event when pointerrawupdate is used. */
    getCoalescedEvents?: () => PointerEvent[];
    getPredictedEvents?: () => PointerEvent[];
  }

  interface DocumentEventMap {
    pointerrawupdate: PointerEvent;
  }

  interface Window {
    __rnoteProbe?: unknown;
  }
}

// Worker-side postMessage shapes shared by the probe and its tile worker.
export interface TileBenchRequest {
  type: 'bench';
  seed: number;
  tiles: number;
  strokesPerTile: number;
  samplesPerStroke: number;
  tileSize: number;
  batches: number;
}

export interface TileBenchTimings {
  type: 'timings';
  samples: number[];
  totalMs: number;
  drawMs: number;
}

export interface TileBenchDone {
  type: 'done';
}

export interface TileBenchUnavailable {
  type: 'unavailable';
  note: string;
}

export type TileBenchWorkerMessage = TileBenchTimings | TileBenchDone | TileBenchUnavailable;
