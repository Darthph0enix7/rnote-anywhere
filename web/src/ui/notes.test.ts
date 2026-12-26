import { beforeEach, describe, expect, it } from 'vitest';
import type { Editor, EditorState } from '../editor/editor';
import { WorkspaceStore, type NoteRef } from '../workspace';
import { FakeFs } from '../workspace/fake-fs';
import { MemoryBackend } from '../workspace/memory-backend';
import { Notes, type Note } from './notes.svelte';

const encode = (text: string) => new TextEncoder().encode(text);
const decode = (bytes: Uint8Array) => new TextDecoder().decode(bytes);

/** Holds a text instead of a drawing. */
class FakeEditor {
  content = '';
  modified = false;
  revision = 0;
  recoveryLabel = '';
  busy = false;
  config = {};
  active = true;
  static copies = new Map<string, { content: string; label: string }>();
  private listener: (s: EditorState) => void = () => {};
  get state() { return { modified: this.modified } as EditorState; }
  draw(text: string) { this.content += text; this.touch(); }
  touch() { this.modified = true; this.revision++; this.listener(this.state); }
  async prepareSave() {
    const { revision } = this;
    return { bytes: encode(this.content), markSaved: () => { if (revision === this.revision) this.clean(); } };
  }
  private clean() { this.modified = false; this.listener(this.state); }
  async discardChanges() { this.clean(); }
  open(document: { whole: Uint8Array }) { this.content = decode(document.whole); this.revision++; this.clean(); }
  newDocument() { this.content = ''; this.clean(); }
  subscribe(l: (s: EditorState) => void) { this.listener = l; l(this.state); return () => { this.listener = () => {}; }; }
  setActive(a: boolean) { this.active = a; }
  async findUnsaved() { return [...FakeEditor.copies].map(([id, c]) => ({ id, time: 1, label: c.label })); }
  async restoreUnsaved(id: string) { this.content = FakeEditor.copies.get(id)!.content; this.touch(); FakeEditor.copies.delete(id); return 0; }
  async discardUnsaved(id: string) { FakeEditor.copies.delete(id); }
}

let store: WorkspaceStore;
let notes: Notes;
let messages: string[];
let autosave: boolean;
let workspace: string;

/** What the component of a tab does. */
function mount(): void {
  for (const note of notes.list) if (!note.editor) notes.attach(note, new FakeEditor() as unknown as Editor);
}
const editorOf = (note: Note) => note.editor as unknown as FakeEditor;
const ref = (name: string, ...segments: string[]): NoteRef => ({ workspace, segments, name });
const read = async (r: NoteRef) => decode((await store.readNote(r)).bytes);

/** Mounts new tabs until the work is done. */
async function mounting<T>(work: Promise<T>): Promise<T> {
  const timer = setInterval(mount, 1);
  return work.finally(() => clearInterval(timer));
}

const open = async (name: string): Promise<Note> => (await mounting(notes.openRef(ref(name))))!;

beforeEach(async () => {
  FakeEditor.copies.clear();
  messages = [];
  autosave = true;
  store = await WorkspaceStore.inMemory({ backend: new MemoryBackend(new FakeFs()) });
  workspace = (await store.createPrivateWorkspace({ name: 'Test' })).id;
  await store.createNote(workspace, [], { name: 'a.rnote', content: encode('A') });
  await store.createNote(workspace, [], { name: 'b.rnote', content: encode('B') });
  notes = new Notes({
    store: () => store,
    read: async (whole) => {
      if (decode(whole) === 'broken') throw new Error('The file is damaged.');
      return { whole };
    },
    autosave: () => ({ enabled: autosave, intervalMs: 120_000 }),
    message: (text) => messages.push(text),
  });
  notes.add();
  mount();
});

describe('opening', () => {
  it('uses an empty tab, then new ones, and never opens a note twice', async () => {
    const a = await open('a.rnote');
    expect(notes.list).toHaveLength(1);
    const b = await open('b.rnote');
    expect(notes.list).toHaveLength(2);
    expect(await open('a.rnote')).toBe(a);
    expect(notes.active).toBe(a);
    expect([a.title, b.title]).toEqual(['a', 'b']);
    expect([editorOf(a).active, editorOf(b).active]).toEqual([true, false]);
  });

  it('makes a note in a folder that is a complete file', async () => {
    editorOf(notes.active!).content = 'empty page';
    await mounting(notes.createIn(workspace, []));
    expect(notes.active!.ref).toEqual(ref('note.rnote'));
    expect(await read(ref('note.rnote'))).toBe('empty page');
    await mounting(notes.createIn(workspace, []));
    expect(notes.list).toHaveLength(2);
    expect(notes.active!.ref).toEqual(ref('note - 1.rnote'));
  });

  it('opens an empty file as an empty note', async () => {
    await store.createNote(workspace, [], { name: 'nothing.rnote' });
    expect((await open('nothing.rnote')).ref).toEqual(ref('nothing.rnote'));
    expect(messages).toEqual([]);
  });

  it('does not replace a drawing', async () => {
    editorOf(notes.active!).draw('mine');
    await open('a.rnote');
    expect(notes.list).toHaveLength(2);
    expect(editorOf(notes.list[0]!).content).toBe('mine');
  });

  it('shows a file from the computer again instead of opening it twice', async () => {
    const openFile = (name: string, content: string) => mounting(notes.openFile(name, encode(content), null));
    const one = await openFile('a.rnote', 'A');
    const other = await openFile('b.rnote', 'B');
    expect(await openFile('a.rnote', 'A')).toBe(one);
    expect(notes.active).toBe(one);
    expect(notes.list).toHaveLength(2);
    // The same name with other content is another file
    const changed = await openFile('a.rnote', 'changed');
    expect([one, other]).not.toContain(changed);
    expect(notes.list).toHaveLength(3);
  });

  it('keeps what is open if a file is damaged', async () => {
    editorOf(notes.active!).draw('mine');
    const work = notes.openFile('x.rnote', encode('broken'), null);
    mount();
    expect(await work).toBeNull();
    expect(notes.list).toHaveLength(1);
    expect(messages[0]).toContain('damaged');
  });
});

describe('saving and closing', () => {
  it('writes a changed note when it is closed', async () => {
    const a = await open('a.rnote');
    editorOf(a).draw('2');
    expect(await notes.close(a.id)).toBe(true);
    expect(await read(ref('a.rnote'))).toBe('A2');
  });

  it('asks before closing if it can not save', async () => {
    const fresh = notes.active!;
    editorOf(fresh).draw('new');
    expect(await notes.close(fresh.id)).toBe(false);
    expect(await notes.save(fresh)).toBe('needs-place');
    expect(await notes.saveToNotebook(fresh, workspace, [], 'a')).toBe(true);
    expect(fresh.unsaved).toBe(false);
    expect(fresh.fileName).not.toBe('a.rnote');
    expect(await read(ref('a.rnote'))).toBe('A');
    expect(await read(fresh.ref!)).toBe('new');
  });

  it('only writes on request if autosave is off', async () => {
    autosave = false;
    const a = await open('a.rnote');
    editorOf(a).draw('2');
    expect(await notes.close(a.id)).toBe(false);
    expect(await read(ref('a.rnote'))).toBe('A');
    expect(await notes.save(a)).toBe('saved');
    expect(await read(ref('a.rnote'))).toBe('A2');
  });

  it('discards only when told to', async () => {
    const a = await open('a.rnote');
    editorOf(a).draw('2');
    await notes.discard(a.id);
    expect(await read(ref('a.rnote'))).toBe('A');
    expect(notes.list).toHaveLength(1);
    expect(notes.active!.untouched).toBe(true);
  });
});

describe('changes from outside', () => {
  async function conflict(): Promise<Note> {
    const a = await open('a.rnote');
    editorOf(a).draw('mine');
    await store.writeNote(ref('a.rnote'), encode('from elsewhere'));
    expect(await notes.close(a.id)).toBe(false);
    expect(a.conflict).toBe(true);
    expect(await read(ref('a.rnote'))).toBe('from elsewhere');
    return a;
  }

  it('can keep the own version', async () => {
    const a = await conflict();
    expect(await notes.solveConflict(a, 'mine')).toBe(true);
    expect(await read(ref('a.rnote'))).toBe('Amine');
    expect([a.conflict, a.unsaved]).toEqual([false, false]);
  });

  it('can take the other version', async () => {
    const a = await conflict();
    expect(await notes.solveConflict(a, 'theirs')).toBe(true);
    expect(editorOf(a).content).toBe('from elsewhere');
  });

  it('can keep both', async () => {
    const a = await conflict();
    expect(await notes.solveConflict(a, 'copy')).toBe(true);
    expect(await read(ref('a.rnote'))).toBe('from elsewhere');
    expect(await read(a.ref!)).toBe('Amine');
  });

  it('notices a change of an unchanged note', async () => {
    const a = await open('a.rnote');
    await notes.checkFiles();
    expect(a.conflict).toBe(false);
    await store.writeNote(ref('a.rnote'), encode('from elsewhere'));
    await notes.checkFiles();
    expect(a.conflict).toBe(true);
  });

  it('follows a renamed note and a moved folder', async () => {
    const a = await open('a.rnote');
    await store.renameEntry(workspace, [], 'a.rnote', 'c.rnote');
    await notes.followMove(ref('a.rnote'), ref('c.rnote'));
    editorOf(a).draw('2');
    await notes.save(a);
    expect(a.title).toBe('c');
    expect(await read(ref('c.rnote'))).toBe('A2');

    await store.createFolder(workspace, [], 'one');
    await store.createFolder(workspace, [], 'two');
    await store.moveEntry(ref('c.rnote'), { workspace, segments: ['one'] });
    await notes.followMove(ref('c.rnote'), ref('c.rnote', 'one'));
    await store.moveEntry(ref('one'), { workspace, segments: ['two'] });
    await notes.followMove(ref('one'), ref('one', 'two'));
    editorOf(a).draw('3');
    await notes.save(a);
    expect(await read(ref('c.rnote', 'two', 'one'))).toBe('A23');
  });

  it('keeps an open note whose file was deleted', async () => {
    const a = await open('a.rnote');
    await store.trashEntry(workspace, [], 'a.rnote');
    notes.forget(ref('a.rnote'));
    expect([a.ref, a.unsaved, a.title]).toEqual([null, true, 'a']);
    expect(await notes.close(a.id)).toBe(false);
  });
});

describe('files on the computer', () => {
  /** A file that other programs can change. */
  function fakeFile(content: string) {
    let [text, time, there] = [content, 1, true];
    const handle = {
      name: 'x.rnote',
      isSameEntry: async (other: unknown) => other === handle,
      getFile: async () => {
        if (!there) throw new DOMException('gone', 'NotFoundError');
        return { size: text.length, lastModified: time, arrayBuffer: async () => encode(text).buffer };
      },
      createWritable: async () => {
        let next = '';
        return { write: async (b: Uint8Array) => void (next = decode(b)), close: async () => handle.change(next), abort: async () => {} };
      },
      change: (next: string) => { text = next; time++; },
      remove: () => { there = false; },
      text: () => text,
    };
    return handle;
  }
  async function openFile(content = 'X') {
    const file = fakeFile(content);
    const note = (await notes.openFile('x.rnote', encode(content), file as unknown as FileSystemFileHandle))!;
    return { file, note };
  }

  it('are saved again and again without a question', async () => {
    const { file, note } = await openFile();
    for (const text of ['1', '2']) {
      editorOf(note).draw(text);
      expect(await notes.save(note)).toBe('saved');
      await notes.checkFiles();
    }
    expect([file.text(), note.conflict, note.unsaved]).toEqual(['X12', false, false]);
  });

  it('are not overwritten if another program changed them', async () => {
    const { file, note } = await openFile();
    editorOf(note).draw('mine');
    file.change('desktop');
    expect(await notes.save(note)).toBe('failed');
    expect([file.text(), note.conflict, note.unsaved]).toEqual(['desktop', true, true]);
    expect(await notes.solveConflict(note, 'mine')).toBe(true);
    expect([file.text(), note.conflict]).toEqual(['Xmine', false]);
  });

  it('can be loaded again, or kept beside the other version', async () => {
    const { file, note } = await openFile();
    file.change('desktop');
    await notes.checkFiles();
    expect(note.conflict).toBe(true);
    expect(await notes.solveConflict(note, 'theirs')).toBe(true);
    expect([editorOf(note).content, note.unsaved]).toEqual(['desktop', false]);

    editorOf(note).draw('+');
    file.change('again');
    await notes.checkFiles();
    expect(await notes.solveConflict(note, 'copy')).toBe(false);
    expect([note.handle, note.unsaved, file.text()]).toEqual([null, true, 'again']);
    expect(await notes.save(note)).toBe('needs-place');
  });

  it('that were deleted leave the note open and unsaved', async () => {
    const { file, note } = await openFile();
    file.remove();
    await notes.checkFiles();
    expect([note.handle, note.unsaved]).toEqual([null, true]);
  });
});

describe('recovery', () => {
  const crash = async (r: NoteRef, content: string) => {
    const { stamp } = await store.readNote(r);
    FakeEditor.copies.set('1', { content, label: JSON.stringify({ name: r.name, ref: r, stamp }) });
  };

  it('puts a note back to its place', async () => {
    await crash(ref('a.rnote'), 'A and more');
    expect((await notes.findUnsaved())[0]!.title).toBe('a');
    expect(await notes.restore('1')).toBe(true);
    expect(await notes.save(notes.active!)).toBe('saved');
    expect(await read(ref('a.rnote'))).toBe('A and more');
  });

  it('does not overwrite a newer file', async () => {
    await crash(ref('a.rnote'), 'A and more');
    await store.writeNote(ref('a.rnote'), encode('newer'));
    await notes.restore('1');
    expect(notes.active!.conflict).toBe(true);
    expect(await notes.close(notes.active!.id)).toBe(false);
    expect(await read(ref('a.rnote'))).toBe('newer');
    expect(editorOf(notes.active!).content).toBe('A and more');
  });

  it('restores a note that never had a place', async () => {
    FakeEditor.copies.set('2', { content: 'lost', label: 'not json' });
    expect(await notes.restore('2')).toBe(true);
    expect([notes.active!.fileName, notes.active!.unsaved]).toEqual([null, true]);
  });
});
