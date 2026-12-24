// Moving, renaming and copying must never lose content, whatever the storage can do itself.

import { describe, expect, it } from 'vitest';
import { FakeFs, type Step } from './fake-fs';
import { fsaHooks } from './fsa-hooks';
import { opfsHooks } from './opfs-hooks';
import { copyEntryTo, moveEntry, renameEntry, trashEntry, type DirHandle, type StoreHooks } from './tree';

const bytes = (text: string) => new TextEncoder().encode(text);

function setup() {
  const fs = new FakeFs();
  for (const dir of ['/a', '/a/book', '/a/book/inner', '/b']) fs.mkdirPath(dir);
  fs.put('/a/note.rnote', bytes('note'));
  fs.put('/a/book/one.rnote', bytes('one'));
  fs.put('/a/book/.hidden', bytes('hidden'));
  fs.put('/a/book/inner/two.rnote', bytes('two'));
  return fs;
}

const dir = (fs: FakeFs, name: string) => fs.root.getDirectoryHandle(name);

/** The original content of every note that still exists somewhere. */
function survivors(fs: FakeFs): string[] {
  const found = fs.paths().filter((p) => !p.endsWith('/')).map((p) => fs.textAt(p.replace(/ \(\d+ bytes\)$/, '')) ?? '');
  return ['note', 'one', 'two', 'hidden'].filter((text) => found.includes(text));
}

/** Like Chrome for folders and real files: the function exists, but is refused. */
function refusingMove(hooks: StoreHooks): StoreHooks {
  const refuse = <T extends object>(handle: T): T =>
    new Proxy(handle, {
      get(target, key) {
        if (key === 'move') return () => Promise.reject(new Error('not supported'));
        const value = Reflect.get(target, key, target) as unknown;
        if (key === 'children') return async () => (await (target as unknown as DirHandle).children()).map(refuse);
        if (key === 'getFileHandle') {
          return async (...args: [string]) => refuse(await (target as unknown as DirHandle).getFileHandle(...args));
        }
        return typeof value === 'function' ? (value.bind(target) as unknown) : value;
      },
    });
  return {
    ...hooks,
    store: (from, name, to, ...rest) => hooks.store(refuse(from), name, refuse(to), ...rest),
    move: (from, name, to, ...rest) => {
      const source = refuse(from);
      return hooks.move(source, name, from === to ? source : refuse(to), ...rest);
    },
  };
}

const kinds: [string, () => StoreHooks][] = [
  ['private storage', () => opfsHooks(1e9)],
  ['a real folder without renaming', () => fsaHooks(1e9)],
  ['a real folder that refuses renaming', () => refusingMove(fsaHooks(1e9))],
];

for (const [kind, make] of kinds) {
  describe(kind, () => {
    it('moves a note with its content', async () => {
      const fs = setup();
      await moveEntry(make(), await dir(fs, 'a'), 'note.rnote', await dir(fs, 'b'));
      expect(fs.textAt('/b/note.rnote')).toBe('note');
      expect(fs.textAt('/a/note.rnote')).toBeUndefined();
    });

    it('renames a note and a folder with their content', async () => {
      const fs = setup();
      const a = await dir(fs, 'a');
      await renameEntry(make(), a, 'note.rnote', 'new.rnote');
      await renameEntry(make(), a, 'book', 'Book');
      expect(fs.textAt('/a/new.rnote')).toBe('note');
      expect(fs.textAt('/a/Book/inner/two.rnote')).toBe('two');
      expect(fs.namesAt('/a')).toEqual(['Book', 'new.rnote']);
    });

    it('moves a folder with everything in it, hidden files too', async () => {
      const fs = setup();
      await moveEntry(make(), await dir(fs, 'a'), 'book', await dir(fs, 'b'));
      expect(fs.namesAt('/b/book')).toEqual(['.hidden', 'inner', 'one.rnote']);
      expect(survivors(fs)).toHaveLength(4);
      expect(fs.namesAt('/a')).toEqual(['note.rnote']);
    });

    it('refuses to put a folder inside itself', async () => {
      const fs = setup();
      const a = await dir(fs, 'a');
      const book = await a.getDirectoryHandle('book');
      for (const target of [book, await book.getDirectoryHandle('inner')]) {
        await expect(moveEntry(make(), a, 'book', target)).rejects.toMatchObject({ code: 'invalid-move' });
        await expect(copyEntryTo(make(), a, 'book', target)).rejects.toMatchObject({ code: 'invalid-move' });
      }
      expect(survivors(fs)).toHaveLength(4);
    });

    const steps: Step[] = ['getFileHandle', 'createWritable', 'write', 'close', 'getFile', 'getDirectoryHandle', 'removeEntry'];
    it('loses nothing if any single step fails', async () => {
      const actions: [string, (h: StoreHooks, a: DirHandle, b: DirHandle) => Promise<unknown>][] = [
        ['move note', (h, a, b) => moveEntry(h, a, 'note.rnote', b)],
        ['move folder', (h, a, b) => moveEntry(h, a, 'book', b)],
        ['rename note', (h, a) => renameEntry(h, a, 'note.rnote', 'new.rnote')],
        ['rename folder', (h, a) => renameEntry(h, a, 'book', 'other')],
        ['trash folder', (h, a, b) => trashEntry(h, a, 'book', [], b)],
      ];
      let failures = 0;
      for (const [name, action] of actions) {
        for (const step of steps) {
          for (let after = 0; after < 12; after++) {
            const fs = setup();
            const [a, b] = [await dir(fs, 'a'), await dir(fs, 'b')];
            fs.failOn({ step, after });
            await action(make(), a, b).catch(() => failures++);
            expect(survivors(fs), `${name}, ${step} number ${after}`).toHaveLength(4);
            const empty = fs.paths().filter((p) => p.endsWith('(0 bytes)') && !p.includes('/.rnote-tmp-'));
            expect(empty, `${name}, ${step} number ${after}`).toEqual([]);
          }
        }
      }
      expect(failures).toBeGreaterThan(20);
    });
  });
}
