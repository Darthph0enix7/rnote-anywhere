// Autosave for the note being edited.
//
// The editor calls `changed()` whenever the document changes. Autosave writes
// the bytes after a short pause and at the latest after a longer interval, so
// continuous drawing does not write on every stroke and a long drawing session
// still gets saved. It never runs two writes at once; a change that arrives
// while a write runs causes one more write afterwards. A failed write leaves
// the note marked unsaved and is retried with a growing pause.
//
// The class knows nothing about documents or storage: the caller gives it a
// function that produces the bytes and a function that writes them, which may
// reject with a `modified` error when someone else changed the note.

import { isWorkspaceError } from './errors';
import type { SaveState } from './types';

export interface AutosaveOptions {
  /** Produces the bytes to write. Called once per write attempt. */
  bytes: () => Uint8Array | Promise<Uint8Array>;
  /** Writes the bytes. Throwing keeps the note unsaved. */
  write: (bytes: Uint8Array) => Promise<unknown>;
  /** Pause after the last change before writing, in milliseconds. Default 800. */
  delay?: number;
  /** Longest the autosave waits after the first unsaved change, in milliseconds. Default 15000. */
  interval?: number;
  /** Pause before the first retry after a failure; doubles each time, up to `maxRetryDelay`. Default 2000. */
  retry?: number;
  /** Longest pause between retries, in milliseconds. Default 60000. */
  maxRetryDelay?: number;
  /** The timers to use; the browser's by default, controllable in tests. */
  timers?: { now(): number; setTimeout(callback: () => void, ms: number): number; clearTimeout(handle: number): void };
  /** Called whenever the state changes. */
  onState?: (state: SaveState) => void;
}

function systemTimers() {
  return {
    now: () => Date.now(),
    setTimeout: (callback: () => void, ms: number) => setTimeout(callback, ms) as unknown as number,
    clearTimeout: (handle: number) => clearTimeout(handle as unknown as ReturnType<typeof setTimeout>),
  };
}

export class Autosave {
  private readonly options: AutosaveOptions;
  private readonly timers: { now(): number; setTimeout(callback: () => void, ms: number): number; clearTimeout(handle: number): void };
  private timer: number | null = null;
  private state: SaveState = { kind: 'saved' };
  /** A change is not yet in a completed write. */
  private changedSinceWrite = false;
  /** When the oldest unsaved change arrived, or 0. */
  private firstChangeAt = 0;
  private lastChangeAt = 0;
  private writing = false;
  /** A write must follow the one running, because something changed meanwhile. */
  private writeAgain = false;
  private failed = false;
  private failureReason: string | undefined;
  private failureCode: string | undefined;
  private retries = 0;
  private closed = false;
  /** The latest write. Never rejects. */
  private current: Promise<boolean> = Promise.resolve(true);

  constructor(options: AutosaveOptions) {
    this.options = options;
    this.timers = options.timers ?? systemTimers();
  }

  /** The current state: saved, waiting, saving, or failed with a reason. */
  getState(): SaveState {
    return this.state;
  }

  /** The caller changed the document: mark it unsaved and schedule a write. */
  changed(): void {
    if (this.closed) return;
    const now = this.timers.now();
    if (!this.changedSinceWrite) this.firstChangeAt = now;
    this.lastChangeAt = now;
    this.changedSinceWrite = true;
    if (this.writing) {
      this.writeAgain = true;
      return;
    }
    this.schedule();
  }

  /**
   * Writes now and waits until nothing is unsaved. Used before closing a note
   * or a tab. Resolves false if a write failed, or if the document kept
   * changing all the time; the note is still unsaved then.
   */
  async flush(): Promise<boolean> {
    for (let attempt = 0; attempt < 5; attempt++) {
      if (this.writing) await this.current;
      this.cancelTimer();
      if (!this.changedSinceWrite) return true;
      if (!(await this.writeNow())) return false;
    }
    return !this.changedSinceWrite;
  }

  /** A write failed: let the retry wait run out now. */
  async retryNow(): Promise<boolean> {
    this.cancelTimer();
    if (!this.changedSinceWrite || this.writing) return this.state.kind === 'saved';
    return this.writeNow();
  }

  /** Stops the timers. A write already running is finished. */
  close(): void {
    this.closed = true;
    this.cancelTimer();
  }

  private setState(state: SaveState): void {
    this.state = state;
    this.options.onState?.(state);
  }

  private schedule(): void {
    if (this.closed) return;
    this.cancelTimer();
    const now = this.timers.now();
    const delay = this.options.delay ?? 800;
    const interval = this.options.interval ?? 15_000;
    let wait: number;
    let kind: 'waiting' = 'waiting';
    if (this.failed) {
      const base = this.options.retry ?? 2000;
      const max = this.options.maxRetryDelay ?? 60_000;
      wait = Math.min(max, base * 2 ** Math.max(0, this.retries - 1));
      this.setState({ kind: 'failed', reason: this.failureReason ?? 'Could not save.', code: this.failureCode, at: now });
    } else {
      // Write `delay` after the last change, but never later than `interval`
      // after the first unsaved change.
      const fromLast = this.lastChangeAt + delay - now;
      const fromFirst = this.firstChangeAt + interval - now;
      wait = Math.max(0, Math.min(fromLast, fromFirst));
      this.setState({ kind });
    }
    this.timer = this.timers.setTimeout(() => {
      this.timer = null;
      void this.writeNow();
    }, wait);
  }

  private cancelTimer(): void {
    if (this.timer !== null) {
      this.timers.clearTimeout(this.timer);
      this.timer = null;
    }
  }

  private writeNow(): Promise<boolean> {
    if (this.writing) this.writeAgain = true;
    else this.current = this.write();
    return this.current;
  }

  private async write(): Promise<boolean> {
    this.writing = true;
    this.writeAgain = false;
    this.cancelTimer();
    this.setState({ kind: 'saving' });
    let ok = false;
    try {
      const bytes = await this.options.bytes();
      // A change that arrived while producing the bytes is not in them.
      await this.options.write(bytes);
      // Only clear the unsaved mark when nothing changed while writing.
      if (!this.writeAgain) {
        this.changedSinceWrite = false;
        this.failed = false;
        this.failureReason = undefined;
        this.failureCode = undefined;
        this.retries = 0;
      }
      ok = true;
    } catch (error) {
      this.failed = true;
      this.retries += 1;
      this.failureReason = error instanceof Error ? error.message : String(error);
      this.failureCode = isWorkspaceError(error) ? error.code : typeof error === 'object' && error !== null && 'code' in error ? String((error as { code: unknown }).code) : undefined;
      this.changedSinceWrite = true;
      ok = false;
    } finally {
      this.writing = false;
      if (this.closed) {
        // Nobody listens any more
      } else if (this.writeAgain || (ok && this.changedSinceWrite)) {
        // Something changed while writing: write once more after the pause.
        this.writeAgain = false;
        this.schedule();
      } else if (this.failed) {
        this.schedule();
      } else {
        this.setState({ kind: 'saved' });
      }
    }
    return ok;
  }
}

/** A timer set for the tests: time only moves when the test says so. */
export class FakeTimers {
  private time = 0;
  private next = 1;
  private pending = new Map<number, { at: number; callback: () => void }>();

  now = (): number => this.time;
  setTimeout = (callback: () => void, ms: number): number => {
    const id = this.next++;
    this.pending.set(id, { at: this.time + Math.max(0, ms), callback });
    return id;
  };
  clearTimeout = (id: number): void => {
    this.pending.delete(id);
  };

  /** Waits `ms` milliseconds: runs every timer due in that span, in order. */
  async advance(ms: number): Promise<void> {
    const target = this.time + ms;
    for (;;) {
      await Promise.resolve();
      let earliest: { id: number; at: number; callback: () => void } | null = null;
      for (const [id, entry] of this.pending) {
        if (entry.at <= target && (!earliest || entry.at < earliest.at || (entry.at === earliest.at && id < earliest.id))) {
          earliest = { id, ...entry };
        }
      }
      if (!earliest) break;
      this.pending.delete(earliest.id);
      this.time = earliest.at;
      earliest.callback();
      await Promise.resolve();
    }
    this.time = target;
  }

  /** Runs everything that is pending, however far away. */
  async runAll(): Promise<void> {
    for (let guard = 0; guard < 10_000 && this.pending.size > 0; guard++) {
      let earliest: { id: number; at: number; callback: () => void } | null = null;
      for (const [id, entry] of this.pending) {
        if (!earliest || entry.at < earliest.at) earliest = { id, ...entry };
      }
      if (!earliest) break;
      this.pending.delete(earliest.id);
      this.time = earliest.at;
      earliest.callback();
      await Promise.resolve();
    }
  }

  /** Timers still waiting. */
  get size(): number {
    return this.pending.size;
  }
}
