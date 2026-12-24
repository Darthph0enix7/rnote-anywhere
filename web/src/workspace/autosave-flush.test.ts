// Closing a note waits for flush, so it must always finish and never claim too much.

import { describe, expect, it } from 'vitest';
import { Autosave, FakeTimers } from './autosave';

function setup() {
  const timers = new FakeTimers();
  const running: { resolve: () => void; reject: (e: Error) => void }[] = [];
  let content = 0;
  const written: number[] = [];
  const save = new Autosave({
    timers,
    bytes: () => new Uint8Array([content]),
    write: (bytes) =>
      new Promise<void>((resolve, reject) => {
        running.push({ resolve: () => (written.push(bytes[0]!), resolve()), reject });
      }),
  });
  const change = () => (content++, save.changed());
  const settle = async () => { for (let i = 0; i < 20; i++) await Promise.resolve(); };
  return { save, timers, running, written, change, settle };
}

describe('flush', () => {
  it('also writes what changed while it was writing', async () => {
    const { save, running, written, change, settle } = setup();
    change();
    const done = save.flush();
    await settle();
    change();
    running[0]!.resolve();
    await settle();
    running[1]!.resolve();
    expect(await done).toBe(true);
    expect(written).toEqual([1, 2]);
  });

  it('ends with a failure if a write that was running already and the next one fail', async () => {
    const { save, timers, running, change, settle } = setup();
    change();
    await timers.advance(1000);
    const done = save.flush();
    running[0]!.reject(new Error('disk is full'));
    await settle();
    running[1]!.reject(new Error('disk is full'));
    expect(await done).toBe(false);
    expect(save.getState().kind).toBe('failed');
  });

  it('has nothing to do for a saved note', async () => {
    const { save, running } = setup();
    expect(await save.flush()).toBe(true);
    expect(running).toHaveLength(0);
  });
});
