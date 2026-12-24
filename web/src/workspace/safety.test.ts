// What a failed or interrupted write leaves behind.
//
// The fake file system counts every step and can be told to fail at any one of
// them. For each step of a note write, the note that was there before must
// still be there, complete, when the write fails. A failure of the write must
// never leave a half-written note under its real name.

import { describe, expect, it } from 'vitest';
import { FakeFs, type Step } from './fake-fs';
import { MemoryBackend } from './memory-backend';
import { WorkspaceStore } from './store';
import { MemoryMeta } from './meta';

const bytes = (text: string) => new TextEncoder().encode(text);
const text = (data: Uint8Array) => new TextDecoder().decode(data);

const STEPS: Step[] = ['getFileHandle', 'createWritable', 'write', 'close', 'removeEntry'];

async function setup() {
  const fs = new FakeFs();
  const backend = new MemoryBackend(fs);
  const store = await WorkspaceStore.open({ meta: new MemoryMeta(), backend, broadcast: null });
  const workspace = await store.createPrivateWorkspace({ name: 'Notes' });
  const created = await store.createNote(workspace.id, [], { content: bytes('the previous content') });
  return { fs, backend, store, workspace, ref: { workspace: workspace.id, segments: [], name: created.name } };
}

describe('a note write that fails at any step', () => {
  for (const step of STEPS) {
    it(`leaves the previous note intact when "${step}" fails`, async () => {
      const { fs, store, ref } = await setup();
      fs.clock += 1000;
      const before = fs.bytesAt(`/rnote-workspaces/${ref.workspace}/${ref.name}`)!;
      // The write puts the new bytes to a temporary file, then copies them over
      // the note. The last "removeEntry" removes the temporary.
      fs.failOn({ step, name: /^\.rnote-tmp-|^\.note\.tmp-|^plan/, after: 0 });
      // Match the real file name for steps that touch it.
      fs.failOn({ step, name: ref.name, after: 0 });
      const result = await store.writeNote(ref, bytes('the new content of the note'), { expect: await store.stampNote(ref) }).then(
        () => 'ok',
        (error: unknown) => error,
      );
      const expectFailed = result !== 'ok';
      // Some steps are not reached for a note write (removeEntry of the temp is
      // last), and the failure may have been swallowed at "after: 0" for one
      // fault and retried by the other. Either way, if it failed the old note
      // must be whole; if it succeeded the new note must be whole.
      if (expectFailed) {
        const after = fs.bytesAt(`/rnote-workspaces/${ref.workspace}/${ref.name}`);
        expect(after, `the old note must survive a failed "${step}"`).toBeDefined();
        expect(text(after!)).toBe(text(before));
      } else {
        const after = fs.bytesAt(`/rnote-workspaces/${ref.workspace}/${ref.name}`)!;
        expect(text(after)).toBe('the new content of the note');
      }
      // Whatever happened, the note under its real name is always one of the
      // two complete versions, never a part of one.
      const current = fs.bytesAt(`/rnote-workspaces/${ref.workspace}/${ref.name}`);
      expect(current).toBeDefined();
      expect([text(before), 'the new content of the note']).toContain(text(current!));
    });
  }

  it('reports a failure so that the note stays marked unsaved', async () => {
    const { fs, store, ref } = await setup();
    // Fail every "close": the bytes can not be committed anywhere.
    for (let i = 0; i < 12; i++) fs.failOn({ step: 'close', after: 0 });
    await expect(store.writeNote(ref, bytes('new'), { expect: await store.stampNote(ref) })).rejects.toMatchObject({ code: 'unknown' });
    // The previous note is untouched and still readable.
    expect(text((await store.readNote(ref)).bytes)).toBe('the previous content');
  });

  it('does not leave a temporary file visible in listings after a failed write', async () => {
    const { fs, store, ref } = await setup();
    fs.failOn({ step: 'write', after: 0 });
    await store.writeNote(ref, bytes('new'), { expect: await store.stampNote(ref) }).catch(() => undefined);
    const names = (await store.listFolder(ref.workspace, [])).map((entry) => entry.name);
    expect(names).toEqual([ref.name]);
    // Hidden files may remain, but never under a visible name.
    for (const name of names) expect(name.startsWith('.')).toBe(false);
    void fs;
  });
});

describe('a note write that a full disk refuses', () => {
  it('reports no-space and keeps the previous note', async () => {
    const { fs, store, ref } = await setup();
    const quota = Object.assign(new Error('The disk is full.'), { name: 'QuotaExceededError' });
    fs.failOn({ step: 'write', error: quota });
    fs.failOn({ step: 'close', error: quota });
    await expect(store.writeNote(ref, bytes('new'), { expect: await store.stampNote(ref) })).rejects.toMatchObject({ code: 'no-space' });
    expect(text((await store.readNote(ref)).bytes)).toBe('the previous content');
  });
});

describe('conflict detection', () => {
  it('refuses to overwrite a note another program changed', async () => {
    const { fs, store, ref } = await setup();
    const open = await store.readNote(ref);
    fs.clock += 100;
    fs.put(`/rnote-workspaces/${ref.workspace}/${ref.name}`, bytes('changed elsewhere'));
    await expect(store.writeNote(ref, bytes('mine'), { expect: open.stamp })).rejects.toMatchObject({ code: 'modified' });
    expect(text((await store.readNote(ref)).bytes)).toBe('changed elsewhere');
  });

  it('allows the write when the note did not change', async () => {
    const { store, ref } = await setup();
    const open = await store.readNote(ref);
    await store.writeNote(ref, bytes('mine'), { expect: open.stamp });
    expect(text((await store.readNote(ref)).bytes)).toBe('mine');
  });

  it('detects a change only in size, with the same time', async () => {
    const { fs, store, ref } = await setup();
    const open = await store.readNote(ref);
    const path = `/rnote-workspaces/${ref.workspace}/${ref.name}`;
    const modified = fs.modifiedAt(path)!;
    // A different length, the very same modified time: a size check is what
    // catches it.
    fs.put(path, bytes('a longer replacement text'), { modified });
    await expect(store.writeNote(ref, bytes('mine'), { expect: open.stamp })).rejects.toMatchObject({ code: 'modified' });
  });
});

describe('reading and writing notes while the store is shared', () => {
  it('a write in one window is seen by the other window reading afterwards', async () => {
    const fs = new FakeFs();
    const meta = new MemoryMeta();
    const one = await WorkspaceStore.open({ meta, backend: new MemoryBackend(fs), broadcast: null });
    // Window two opens after workspace one exists, as a second tab would.
    const workspace = await one.createPrivateWorkspace({ name: 'Shared' });
    const entry = await one.createNote(workspace.id, [], { content: bytes('one') });
    const two = await WorkspaceStore.open({ meta, backend: new MemoryBackend(fs), broadcast: null });
    expect((await two.listFolder(workspace.id)).map((e) => e.name)).toEqual([entry.name]);
    const ref = { workspace: workspace.id, segments: [], name: entry.name };
    await one.writeNote(ref, bytes('one, edited'));
    expect(text((await two.readNote(ref)).bytes)).toBe('one, edited');
  });
});
