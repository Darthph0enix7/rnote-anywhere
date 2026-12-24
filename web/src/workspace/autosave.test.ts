import { describe, expect, it } from 'vitest';
import { Autosave, FakeTimers } from './autosave';
import type { SaveState } from './types';

function setup(options: { delay?: number; interval?: number; retry?: number; maxRetryDelay?: number } = {}) {
  const timers = new FakeTimers();
  const writes: string[] = [];
  let document = 'one';
  let failNext = 0;
  const states: SaveState[] = [];
  const saves = new Autosave({
    timers,
    delay: options.delay ?? 800,
    interval: options.interval ?? 15_000,
    retry: options.retry ?? 2000,
    maxRetryDelay: options.maxRetryDelay ?? 60_000,
    bytes: () => new TextEncoder().encode(document),
    write: async (bytes) => {
      if (failNext > 0) {
        failNext--;
        throw Object.assign(new Error('The storage is full.'), { code: 'no-space' });
      }
      writes.push(new TextDecoder().decode(bytes));
    },
    onState: (state) => states.push(state),
  });
  return {
    timers,
    writes,
    states,
    saves,
    setDocument: (next: string) => {
      document = next;
    },
    failNextWrites: (count: number) => {
      failNext = count;
    },
  };
}

describe('autosave', () => {
  it('writes once after the pause, not on every change', async () => {
    const { timers, writes, saves, setDocument } = setup({ delay: 100 });
    setDocument('a');
    saves.changed();
    await timers.advance(30);
    setDocument('ab');
    saves.changed();
    await timers.advance(30);
    setDocument('abc');
    saves.changed();
    expect(writes).toEqual([]);
    expect(saves.getState().kind).toBe('waiting');
    await timers.advance(100);
    expect(writes).toEqual(['abc']);
    expect(saves.getState()).toEqual({ kind: 'saved' });
  });

  it('writes at the latest after the interval, even when changes keep coming', async () => {
    const { timers, writes, saves, setDocument } = setup({ delay: 100, interval: 500 });
    setDocument('0');
    saves.changed();
    // A change every 80 ms: the pause never passes, but the interval does.
    for (let i = 1; i <= 6; i++) {
      await timers.advance(80);
      setDocument(`${i}`);
      saves.changed();
    }
    // By now 480 ms have passed without a write; 20 ms more reaches the 500 ms
    // interval measured from the first change.
    expect(writes).toEqual([]);
    await timers.advance(20);
    expect(writes).toHaveLength(1);
    await timers.advance(80);
    expect(writes.length).toBeGreaterThanOrEqual(1);
  });

  it('never runs two writes at once, and writes once more when something changed while saving', async () => {
    const timers = new FakeTimers();
    let releaseWrite!: () => void;
    const writes: string[] = [];
    let document = 'first';
    const saves = new Autosave({
      timers,
      delay: 100,
      bytes: () => new TextEncoder().encode(document),
      write: async (bytes) => {
        writes.push(new TextDecoder().decode(bytes));
        // Hold the first write until the test releases it.
        await new Promise<void>((resolve) => {
          releaseWrite = resolve;
        });
      },
    });
    saves.changed();
    await timers.advance(100);
    // The write is running but has not been released yet.
    await Promise.resolve();
    expect(writes).toEqual(['first']);
    expect(saves.getState().kind).toBe('saving');
    // A change while the write runs must not start a second write at once.
    document = 'second';
    saves.changed();
    saves.changed();
    expect(writes).toEqual(['first']);
    releaseWrite();
    await Promise.resolve();
    await Promise.resolve();
    await Promise.resolve();
    // The change is still unsaved; the write after the pause writes it.
    await timers.advance(100);
    expect(writes).toEqual(['first', 'second']);
    releaseWrite();
    await Promise.resolve();
    await Promise.resolve();
    await Promise.resolve();
    await Promise.resolve();
    expect(saves.getState().kind).toBe('saved');
  });

  it('marks the note unsaved on failure and retries with a growing pause', async () => {
    const { timers, writes, states, saves, setDocument, failNextWrites } = setup({ delay: 100, retry: 1000 });
    failNextWrites(2);
    setDocument('lost?');
    saves.changed();
    await timers.advance(100);
    expect(writes).toEqual([]);
    expect(saves.getState()).toMatchObject({ kind: 'failed', code: 'no-space', reason: expect.stringContaining('full') });
    // First retry after 1000 ms: fails again.
    await timers.advance(1000);
    expect(writes).toEqual([]);
    expect(saves.getState().kind).toBe('failed');
    // Second retry after 2000 ms: succeeds.
    await timers.advance(2000);
    expect(writes).toEqual(['lost?']);
    expect(saves.getState()).toEqual({ kind: 'saved' });
    // The state was reported at every step.
    expect(states.some((state) => state.kind === 'failed' && state.code === 'no-space')).toBe(true);
    expect(states[states.length - 1]).toEqual({ kind: 'saved' });
  });

  it('keeps the unsaved mark when a write fails after a change arrived meanwhile', async () => {
    const timers = new FakeTimers();
    const writes: string[] = [];
    let document = 'a';
    let fail = true;
    const saves = new Autosave({
      timers,
      delay: 50,
      retry: 100,
      bytes: () => new TextEncoder().encode(document),
      write: async (bytes) => {
        if (fail) throw new Error('not yet');
        writes.push(new TextDecoder().decode(bytes));
      },
    });
    saves.changed();
    await timers.advance(50);
    expect(saves.getState().kind).toBe('failed');
    document = 'ab';
    fail = false;
    saves.changed();
    await timers.advance(100);
    expect(writes).toEqual(['ab']);
    expect(saves.getState()).toEqual({ kind: 'saved' });
  });

  it('flush writes at once and reports whether it worked', async () => {
    const { timers, writes, saves, setDocument } = setup({ delay: 10_000 });
    setDocument('urgent');
    saves.changed();
    const ok = await saves.flush();
    expect(ok).toBe(true);
    expect(writes).toEqual(['urgent']);
    expect(saves.getState()).toEqual({ kind: 'saved' });
    // Nothing changed, so a second flush writes nothing.
    expect(await saves.flush()).toBe(true);
    expect(writes).toEqual(['urgent']);
    void timers;
  });

  it('flush on failure resolves false and keeps the state failed', async () => {
    const { writes, saves, setDocument, failNextWrites } = setup();
    failNextWrites(1);
    setDocument('no');
    saves.changed();
    expect(await saves.flush()).toBe(false);
    expect(writes).toEqual([]);
    expect(saves.getState().kind).toBe('failed');
  });

  it('sends the bytes produced at the moment of writing, not at the change', async () => {
    const { timers, writes, saves, setDocument } = setup({ delay: 100 });
    setDocument('a');
    saves.changed();
    await timers.advance(50);
    setDocument('final');
    await timers.advance(60);
    expect(writes).toEqual(['final']);
  });

  it('close stops scheduled writes', async () => {
    const { timers, writes, saves, setDocument } = setup({ delay: 100 });
    setDocument('a');
    saves.changed();
    saves.close();
    await timers.advance(10_000);
    expect(writes).toEqual([]);
  });
});
