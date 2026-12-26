import { describe, expect, it } from 'vitest';
import { FakeFs } from './fake-fs';
import { MemoryBackend } from './memory-backend';
import { WorkspaceStore } from './store';
import { MemoryMeta } from './meta';
import { isWorkspaceError } from './errors';
import type { Workspace, WorkspaceChange } from './index';

const bytes = (text: string) => new TextEncoder().encode(text);
const text = (data: Uint8Array) => new TextDecoder().decode(data);

async function setup(options: { meta?: MemoryMeta; fs?: FakeFs } = {}) {
  const fs = options.fs ?? new FakeFs();
  const meta = options.meta ?? new MemoryMeta();
  const backend = new MemoryBackend(fs);
  const store = await WorkspaceStore.open({ meta, backend, broadcast: null });
  return { fs, meta, backend, store };
}

async function privateWorkspace(store: WorkspaceStore, name = 'School'): Promise<Workspace> {
  return store.createPrivateWorkspace({ name, color: '#ff00aa', icon: 'book' });
}

/** A second store on the same file system and list, as another window would have. */
async function secondWindow(meta: MemoryMeta, fs: FakeFs): Promise<WorkspaceStore> {
  return WorkspaceStore.open({ meta, backend: new MemoryBackend(fs), broadcast: null });
}

describe('workspaces in private storage', () => {
  it('creates, edits, reorders and lists them', async () => {
    const { store, meta } = await setup();
    const a = await privateWorkspace(store, 'Math');
    const b = await privateWorkspace(store, 'Physics');
    expect(a).toMatchObject({ name: 'Math', color: '#ff00aa', icon: 'book', kind: 'private', permission: 'private' });
    expect((await store.listWorkspaces()).map((w) => w.name)).toEqual(['Math', 'Physics']);

    await store.updateWorkspace(a.id, { name: 'Mathematics', color: '#00ff00', icon: 'star' });
    expect((await store.getWorkspace(a.id)).name).toBe('Mathematics');

    await store.reorderWorkspace(b.id, 0);
    expect((await store.listWorkspaces()).map((w) => w.name)).toEqual(['Physics', 'Mathematics']);

    // Saved to the list, readable by a new window.
    const other = await secondWindow(meta, new FakeFs());
    expect((await other.listWorkspaces()).map((w) => w.name)).toEqual(['Physics', 'Mathematics']);
    expect((await other.getWorkspace(a.id)).color).toBe('#00ff00');
  });

  it('refuses duplicate workspace names, ignoring case', async () => {
    const { store } = await setup();
    await privateWorkspace(store, 'Math');
    await expect(privateWorkspace(store, 'math')).rejects.toMatchObject({ code: 'name-taken' });
  });

  it('renames a workspace without clashing with itself', async () => {
    const { store } = await setup();
    const a = await privateWorkspace(store, 'Math');
    await expect(store.updateWorkspace(a.id, { name: 'Math' })).resolves.toMatchObject({ name: 'Math' });
  });

  it('reports what removing a private workspace deletes, and deletes only when told', async () => {
    const { store, fs } = await setup();
    const w = await privateWorkspace(store);
    await store.createFolder(w.id, [], 'term 1');
    const note = await store.createNote(w.id, ['term 1']);
    await store.writeNote({ workspace: w.id, segments: ['term 1'], name: note.name }, bytes('x'));
    await store.createNote(w.id, []);
    fs.put(`/rnote-workspaces/${w.id}/other.pdf`, bytes('pdf'));

    const preview = await store.deletionPreview(w.id);
    expect(preview).toEqual({ notes: 2, others: 1, folders: 1 });

    // Forgotten without deleting: the directory is still there.
    await store.removeWorkspace(w.id);
    expect(await store.listWorkspaces()).toEqual([]);
    expect(fs.namesAt('/rnote-workspaces')).toContain(w.id);

    // Another workspace, deleted with its notes.
    const second = await privateWorkspace(store, 'Other');
    await store.createNote(second.id, []);
    expect(await store.deletionPreview(second.id)).toMatchObject({ notes: 1 });
    expect(await store.removeWorkspace(second.id, { deleteNotes: true })).toMatchObject({ notes: 1 });
    expect(fs.namesAt('/rnote-workspaces')).not.toContain(second.id);
  });
});

describe('notes and folders', () => {
  it('creates nested folders and lists them folders first, natural order', async () => {
    const { store } = await setup();
    const w = await privateWorkspace(store);
    await store.createFolder(w.id, [], 'terms');
    await store.createFolder(w.id, ['terms'], 'term 10');
    await store.createFolder(w.id, ['terms'], 'term 2');
    await store.createNote(w.id, ['terms'], { content: bytes('b') });
    await store.createNote(w.id, ['terms'], { content: bytes('a') });
    await store.createNote(w.id, ['terms'], { name: 'z', content: bytes('z') });
    await store.createNote(w.id, ['terms'], { name: 'z', content: bytes('z2') });

    const root = await store.listFolder(w.id);
    expect(root.map((entry) => [entry.kind, entry.name])).toEqual([['folder', 'terms']]);
    const inside = await store.listEntries(w.id, ['terms'], 'all');
    expect(inside.map((entry) => entry.name)).toEqual(['term 2', 'term 10', 'note - 1.rnote', 'note.rnote', 'z - 1.rnote', 'z.rnote']);
    expect(inside.every((entry) => entry.workspace === w.id && entry.segments.length === 1)).toBe(true);
    expect(inside.find((entry) => entry.kind === 'note')!.size).toBe(1);

    expect((await store.listEntries(w.id, ['terms'], 'folders')).map((entry) => entry.name)).toEqual(['term 2', 'term 10']);
    expect((await store.listEntries(w.id, ['terms'], 'notes'))).toHaveLength(4);
    expect(await store.listEntries(w.id, ['terms'], 'other')).toEqual([]);
  });

  it('reports other files listed for import, recognised by extension', async () => {
    const { store, fs } = await setup();
    const w = await privateWorkspace(store);
    fs.put(`/rnote-workspaces/${w.id}/scan.pdf`, bytes('pdf'));
    fs.put(`/rnote-workspaces/${w.id}/photo.PNG`, bytes('png'));
    fs.put(`/rnote-workspaces/${w.id}/page.svg`, bytes('svg'));
    fs.put(`/rnote-workspaces/${w.id}/ink.xopp`, bytes('xopp'));
    fs.put(`/rnote-workspaces/${w.id}/todo.txt`, bytes('txt'));
    fs.put(`/rnote-workspaces/${w.id}/note.rnote`, bytes('rnote'));
    fs.put(`/rnote-workspaces/${w.id}/.hidden`, bytes('h'));
    fs.put(`/rnote-workspaces/${w.id}/.rnote-tmp-abc`, bytes('tmp'));

    const all = await store.listFolder(w.id);
    expect(all.map((entry) => entry.name)).toEqual(['note.rnote', 'ink.xopp', 'page.svg', 'photo.PNG', 'scan.pdf', 'todo.txt']);
    expect(all.filter((entry) => entry.kind === 'other')).toHaveLength(5);
    expect(all.filter((entry) => entry.kind === 'note')).toHaveLength(1);
  });

  it('reads and writes a note, and refuses to overwrite without asking', async () => {
    const { store } = await setup();
    const w = await privateWorkspace(store);
    const created = await store.createNote(w.id, [], { content: bytes('first') });
    const ref = { workspace: w.id, segments: [], name: created.name };
    const open = await store.readNote(ref);
    expect(text(open.bytes)).toBe('first');
    expect(open.stamp).toEqual({ size: 5, modified: created.modified });

    const saved = await store.writeNote(ref, bytes('second'), { expect: open.stamp });
    expect(saved.size).toBe(6);
    expect(text((await store.readNote(ref)).bytes)).toBe('second');

    // A strict creator: name already exists, replace is off.
    await expect(store.writeNote(ref, bytes('third'), { replace: false })).rejects.toMatchObject({ code: 'name-taken' });
  });

  it('reports a conflict when someone else changed the note since it was read', async () => {
    const { store, fs } = await setup();
    const w = await privateWorkspace(store);
    const created = await store.createNote(w.id, [], { content: bytes('mine') });
    const ref = { workspace: w.id, segments: [], name: created.name };
    const open = await store.readNote(ref);

    // Another program changes the file.
    fs.clock += 5000;
    fs.put(`/rnote-workspaces/${w.id}/${created.name}`, bytes('theirs!'));
    await expect(store.writeNote(ref, bytes('mine, newer'), { expect: open.stamp })).rejects.toMatchObject({ code: 'modified' });
    expect(text((await store.readNote(ref)).bytes)).toBe('theirs!');

    // Without a stamp the write is allowed (the caller decided to overwrite).
    await store.writeNote(ref, bytes('replaced'));
    expect(text((await store.readNote(ref)).bytes)).toBe('replaced');
  });

  it('renames without overwriting what is there, also ignoring case', async () => {
    const { store } = await setup();
    const w = await privateWorkspace(store);
    const a = await store.createNote(w.id, [], { content: bytes('a') });
    await store.createNote(w.id, [], { name: 'B', content: bytes('b') });
    await expect(store.renameEntry(w.id, [], a.name, 'b.rnote')).rejects.toMatchObject({ code: 'name-taken' });
    await expect(store.renameEntry(w.id, [], a.name, '')).rejects.toMatchObject({ code: 'invalid-name' });
    await expect(store.renameEntry(w.id, [], a.name, 'a/b')).rejects.toMatchObject({ code: 'invalid-name' });

    const renamed = await store.renameEntry(w.id, [], a.name, 'D');
    expect(renamed.name).toBe('D');
    expect((await store.listFolder(w.id)).map((e) => e.name)).toEqual(['B.rnote', 'D']);

    // Changing only the case of a name of the same entry is allowed.
    const cased = await store.renameEntry(w.id, [], 'D', 'd');
    expect(cased.name).toBe('d');
    // A file name is its own content: a note is recognised by the extension.
    expect((await store.listFolder(w.id)).map((e) => e.name)).toEqual(['B.rnote', 'd']);
  });

  it('renames and duplicates folders with their content', async () => {
    const { store } = await setup();
    const w = await privateWorkspace(store);
    await store.createFolder(w.id, [], 'book');
    await store.createNote(w.id, ['book'], { content: bytes('one') });
    await store.createFolder(w.id, ['book'], 'inner');

    const duplicated = await store.duplicateEntry(w.id, [], 'book');
    expect(duplicated.name).toBe('book - 1');
    expect((await store.listFolder(w.id, ['book - 1'])).map((e) => e.name)).toEqual(['inner', 'note.rnote']);
    expect((await store.listFolder(w.id, ['book - 1', 'inner'])).length).toBe(0);

    const renamed = await store.renameEntry(w.id, [], 'book', 'notebook');
    expect(renamed.name).toBe('notebook');
    expect((await store.listFolder(w.id, ['notebook'])).map((e) => e.name)).toEqual(['inner', 'note.rnote']);
    expect((await store.listFolder(w.id)).map((e) => e.name)).toEqual(['book - 1', 'notebook']);
  });

  it('duplicates a note under the next free duplicate name', async () => {
    const { store } = await setup();
    const w = await privateWorkspace(store);
    // Rename the first note to a name that is already a duplicate name.
    const first = await store.createNote(w.id, []);
    await store.renameEntry(w.id, [], first.name, 'note - 1.rnote');
    const dup = await store.duplicateEntry(w.id, [], 'note - 1.rnote');
    expect(dup.name).toBe('note - 2.rnote');
    const again = await store.duplicateEntry(w.id, [], 'note - 1.rnote');
    expect(again.name).toBe('note - 3.rnote');
  });

  it('moves and copies entries between folders and workspaces', async () => {
    const { store, fs } = await setup();
    const a = await privateWorkspace(store, 'A');
    const b = await privateWorkspace(store, 'B');
    await store.createFolder(a.id, [], 'src');
    await store.createFolder(b.id, [], 'dst');
    const note = await store.createNote(a.id, ['src'], { name: 'plan', content: bytes('plan') });

    // Move within a workspace.
    const moved = await store.moveEntry({ workspace: a.id, segments: ['src'], name: note.name }, { workspace: a.id, segments: [] });
    expect(moved.name).toBe('plan.rnote');
    expect(moved.segments).toEqual([]);
    expect((await store.listFolder(a.id, ['src'])).length).toBe(0);
    expect(text(fs.bytesAt(`/rnote-workspaces/${a.id}/plan.rnote`)!)).toBe('plan');

    // Copy to another workspace: the source stays, the copy lands in dst.
    const copied = await store.copyEntry({ workspace: a.id, segments: [], name: 'plan.rnote' }, { workspace: b.id, segments: ['dst'] });
    expect(copied).toMatchObject({ workspace: b.id, segments: ['dst'], name: 'plan.rnote' });
    expect(text((await store.readNote({ workspace: a.id, segments: [], name: 'plan.rnote' })).bytes)).toBe('plan');
    expect(text((await store.readNote({ workspace: b.id, segments: ['dst'], name: 'plan.rnote' })).bytes)).toBe('plan');

    // A copy into a folder that already has the name gets a duplicate name.
    const again = await store.copyEntry({ workspace: a.id, segments: [], name: 'plan.rnote' }, { workspace: b.id, segments: ['dst'] });
    expect(again.name).toBe('plan - 1.rnote');
    expect(text((await store.readNote({ workspace: b.id, segments: ['dst'], name: 'plan - 1.rnote' })).bytes)).toBe('plan');

    // A move into a folder with the same name: the source keeps its name when
    // the name is free there, and gets a duplicate name when it is taken.
    await store.createNote(a.id, ['src'], { name: 'plan', content: bytes('second') });
    const clash = await store.moveEntry({ workspace: b.id, segments: ['dst'], name: 'plan.rnote' }, { workspace: a.id, segments: ['src'] });
    expect(clash).toMatchObject({ workspace: a.id, segments: ['src'], name: 'plan - 1.rnote' });
    expect(text((await store.readNote({ workspace: a.id, segments: ['src'], name: 'plan - 1.rnote' })).bytes)).toBe('plan');
    // The earlier copy stays behind in the source folder; only the moved note left.
    expect((await store.listFolder(b.id, ['dst'])).map((entry) => entry.name)).toEqual(['plan - 1.rnote']);
    expect((await store.listFolder(a.id, ['src'])).map((entry) => entry.name)).toEqual(['plan - 1.rnote', 'plan.rnote']);
  });

  it('moves folders and refuses to move a folder into itself', async () => {
    const { store } = await setup();
    const w = await privateWorkspace(store);
    await store.createFolder(w.id, [], 'outer');
    await store.createFolder(w.id, ['outer'], 'inner');
    await store.createNote(w.id, [], { content: bytes('x') });

    await expect(
      store.moveEntry({ workspace: w.id, segments: [], name: 'outer' }, { workspace: w.id, segments: ['outer', 'inner'] }),
    ).rejects.toMatchObject({ code: 'invalid-move' });
    await expect(
      store.moveEntry({ workspace: w.id, segments: [], name: 'outer' }, { workspace: w.id, segments: ['outer'] }),
    ).rejects.toMatchObject({ code: 'invalid-move' });

    // A folder moved to the root keeps its content and its name.
    await store.moveEntry({ workspace: w.id, segments: ['outer'], name: 'inner' }, { workspace: w.id, segments: [] });
    expect((await store.listFolder(w.id)).map((e) => e.name)).toEqual(['inner', 'outer', 'note.rnote']);
    expect((await store.listFolder(w.id, ['inner'])).map((e) => e.name)).toEqual([]);
    // A note moved between those folders.
    await store.createNote(w.id, ['inner'], { content: bytes('y') });
    const moved = await store.moveEntry({ workspace: w.id, segments: ['inner'], name: 'note.rnote' }, { workspace: w.id, segments: ['outer'] });
    expect(moved.segments).toEqual(['outer']);
    expect((await store.listFolder(w.id, ['outer'])).map((e) => e.name)).toEqual(['note.rnote']);
    expect((await store.listFolder(w.id, ['inner'])).map((e) => e.name)).toEqual([]);
  });

  it('moves a note onto an existing note only when asked to replace', async () => {
    const { store } = await setup();
    const w = await privateWorkspace(store);
    await store.createFolder(w.id, [], 'from');
    await store.createFolder(w.id, [], 'to');
    await store.createNote(w.id, ['from'], { name: 'same', content: bytes('new') });
    await store.createNote(w.id, ['to'], { name: 'same', content: bytes('old') });

    const moved = await store.moveEntry(
      { workspace: w.id, segments: ['from'], name: 'same.rnote' },
      { workspace: w.id, segments: ['to'] },
      { replace: true },
    );
    expect(moved.name).toBe('same.rnote');
    expect(text((await store.readNote({ workspace: w.id, segments: ['to'], name: 'same.rnote' })).bytes)).toBe('new');
    expect(await store.listFolder(w.id, ['from'])).toEqual([]);
  });

  it('deletes an entry for good', async () => {
    const { store, fs } = await setup();
    const w = await privateWorkspace(store);
    await store.createFolder(w.id, [], 'gone');
    await store.createNote(w.id, ['gone'], { content: bytes('x') });
    await store.deleteEntry(w.id, [], 'gone');
    expect(fs.namesAt(`/rnote-workspaces/${w.id}`)).toEqual([]);
  });
});

describe('the trash', () => {
  it('moves entries to the trash and restores them to their folder', async () => {
    const { store, fs } = await setup();
    const w = await privateWorkspace(store);
    await store.createFolder(w.id, [], 'term');
    await store.createNote(w.id, ['term'], { name: 'lecture', content: bytes('lecture') });

    const trashed = await store.trashEntry(w.id, ['term'], 'lecture.rnote');
    expect(trashed).toMatchObject({ workspace: w.id, name: 'lecture.rnote', kind: 'note' });
    expect(await store.listFolder(w.id, ['term'])).toEqual([]);
    expect((await store.listTrash(w.id)).map((item) => item.name)).toEqual(['lecture.rnote']);

    const restored = await store.restoreFromTrash(w.id, 'lecture.rnote');
    expect(restored).toMatchObject({ name: 'lecture.rnote', kind: 'note', segments: ['term'] });
    expect(text((await store.readNote({ workspace: w.id, segments: ['term'], name: 'lecture.rnote' })).bytes)).toBe('lecture');
    expect(await store.listTrash(w.id)).toEqual([]);
    expect(fs.namesAt(`/rnote-workspaces/${w.id}/.trash`)).toEqual([]);
  });

  it('keeps same-name entries in the trash and restores them under free names', async () => {
    const { store } = await setup();
    const w = await privateWorkspace(store);
    const first = await store.createNote(w.id, [], { content: bytes('one') });
    await store.trashEntry(w.id, [], first.name);
    const second = await store.createNote(w.id, [], { content: bytes('two') });
    expect(second.name).toBe('note.rnote');
    const again = await store.trashEntry(w.id, [], 'note.rnote');
    expect(again.name).toBe('note - 1.rnote');
    expect((await store.listTrash(w.id)).map((item) => item.name).sort()).toEqual(['note - 1.rnote', 'note.rnote']);

    // A new note takes the name again; restoring puts the old ones beside it.
    await store.createNote(w.id, [], { content: bytes('three') });
    const restored = await store.restoreFromTrash(w.id, 'note.rnote');
    expect(restored.name).toBe('note - 1.rnote');
    const restoredAgain = await store.restoreFromTrash(w.id, 'note - 1.rnote');
    expect(restoredAgain.name).toBe('note - 2.rnote');
    expect((await store.listFolder(w.id)).map((e) => e.name)).toEqual(['note - 1.rnote', 'note - 2.rnote', 'note.rnote']);
  });

  it('restores entries from folders that are gone to the workspace root', async () => {
    const { store } = await setup();
    const w = await privateWorkspace(store);
    await store.createFolder(w.id, [], 'project');
    await store.createNote(w.id, ['project'], { content: bytes('x') });
    await store.trashEntry(w.id, ['project'], 'note.rnote');
    await store.deleteEntry(w.id, [], 'project');
    const restored = await store.restoreFromTrash(w.id, 'note.rnote');
    // The folder is recreated on the way back, as when a folder was renamed
    // and is now missing; the note returns to the place it came from.
    expect(restored).toMatchObject({ name: 'note.rnote', segments: ['project'] });
  });

  it('trashes and restores folders with their content', async () => {
    const { store } = await setup();
    const w = await privateWorkspace(store);
    await store.createFolder(w.id, [], 'book');
    await store.createNote(w.id, ['book'], { content: bytes('p1') });
    const trashed = await store.trashEntry(w.id, [], 'book');
    expect(trashed).toMatchObject({ kind: 'folder', name: 'book' });
    expect(await store.listFolder(w.id)).toEqual([]);
    const restored = await store.restoreFromTrash(w.id, 'book');
    expect(restored).toMatchObject({ kind: 'folder', name: 'book', segments: [] });
    expect(text((await store.readNote({ workspace: w.id, segments: ['book'], name: 'note.rnote' })).bytes)).toBe('p1');
  });

  it('deletes one trash entry or empties the trash', async () => {
    const { store, fs } = await setup();
    const w = await privateWorkspace(store);
    await store.createNote(w.id, [], { content: bytes('1') });
    await store.createNote(w.id, [], { content: bytes('2') });
    await store.trashEntry(w.id, [], 'note.rnote');
    await store.trashEntry(w.id, [], 'note - 1.rnote');
    await store.deleteFromTrash(w.id, 'note.rnote');
    expect((await store.listTrash(w.id)).map((item) => item.name)).toEqual(['note - 1.rnote']);
    await store.emptyTrash(w.id);
    expect(await store.listTrash(w.id)).toEqual([]);
    expect(fs.namesAt(`/rnote-workspaces/${w.id}/.trash`)).toEqual([]);
  });

  it('does not list hidden bookkeeping files', async () => {
    const { store, fs } = await setup();
    const w = await privateWorkspace(store);
    await store.createNote(w.id, [], { content: bytes('x') });
    await store.trashEntry(w.id, [], 'note.rnote');
    // The origin record is hidden.
    const names = fs.namesAt(`/rnote-workspaces/${w.id}/.trash`)!;
    expect(names).toContain('note.rnote.origin.json');
    expect((await store.listTrash(w.id)).map((item) => item.name)).toEqual(['note.rnote']);
  });
});

describe('search', () => {
  it('finds entries by name through all folders, ignoring case', async () => {
    const { store } = await setup();
    const a = await privateWorkspace(store, 'A');
    const b = await privateWorkspace(store, 'B');
    await store.createFolder(a.id, [], 'Notes 2024');
    await store.createNote(a.id, ['Notes 2024'], { name: 'grocery', content: bytes('milk') });
    await store.createFolder(a.id, ['Notes 2024'], 'grocery list');
    await store.createNote(b.id, [], { name: 'GROCERY', content: bytes('bread') });
    await store.createNote(b.id, [], { name: 'unrelated', content: bytes('x') });

    const inA = await store.search('grocery', a.id);
    expect(inA.map((hit) => [hit.segments.join('/'), hit.entry.kind, hit.entry.name])).toEqual([
      ['Notes 2024', 'folder', 'grocery list'],
      ['Notes 2024', 'note', 'grocery.rnote'],
    ]);
    const all = await store.search('GROCERY');
    expect(all.map((hit) => hit.entry.name).sort()).toEqual(['GROCERY.rnote', 'grocery list', 'grocery.rnote']);
    expect(await store.search('')).toEqual([]);
    expect(await store.search('nothing')).toEqual([]);
  });

  it('does not find trashed entries', async () => {
    const { store } = await setup();
    const w = await privateWorkspace(store);
    await store.createNote(w.id, [], { name: 'trash me', content: bytes('x') });
    expect(await store.search('trash')).toHaveLength(1);
    await store.trashEntry(w.id, [], 'trash me.rnote');
    expect(await store.search('trash me')).toEqual([]);
  });
});

describe('change notifications', () => {
  it('reports what changed, where', async () => {
    const { store } = await setup();
    const seen: WorkspaceChange[] = [];
    store.onChange((change) => seen.push(change));
    const w = await privateWorkspace(store);
    await store.createFolder(w.id, [], 'f');
    const note = await store.createNote(w.id, ['f']);
    await store.writeNote({ workspace: w.id, segments: ['f'], name: note.name }, bytes('1'));
    await store.moveEntry({ workspace: w.id, segments: ['f'], name: note.name }, { workspace: w.id, segments: [] });
    await store.trashEntry(w.id, [], note.name);
    await store.restoreFromTrash(w.id, note.name);

    expect(seen.map((change) => change.action)).toEqual([
      'workspaces',
      'created',
      'created',
      'changed',
      'moved',
      'created',
      'trashed',
      'restored',
    ]);
    expect(seen.find((change) => change.action === 'moved')).toMatchObject({ workspace: w.id, segments: ['f'], entry: note.name });
  });

  it('a change made in one window is visible to another store on the same files', async () => {
    const { store, meta, fs } = await setup();
    const w = await privateWorkspace(store);
    const other = await secondWindow(meta, fs);
    expect((await other.listFolder(w.id)).length).toBe(0);
    await store.createNote(w.id, [], { content: bytes('hello') });
    expect((await other.listFolder(w.id)).map((e) => e.name)).toEqual(['note.rnote']);
    await store.writeNote({ workspace: w.id, segments: [], name: 'note.rnote' }, bytes('hello again'));
    expect(text((await other.readNote({ workspace: w.id, segments: [], name: 'note.rnote' })).bytes)).toBe('hello again');
  });
});

describe('folder workspaces', () => {
  it('only forgets a real folder when removed', async () => {
    const { store, fs } = await setup();
    const handle = { name: 'My folder' } as unknown as FileSystemDirectoryHandle;
    const w = await store.addFolderWorkspace(handle, { name: 'Disk' });
    expect(w).toMatchObject({ name: 'Disk', kind: 'folder', permission: 'granted' });
    await store.createNote(w.id, [], { content: bytes('x') });
    expect(await store.deletionPreview(w.id)).toEqual({ notes: 0, others: 0, folders: 0 });
    await store.removeWorkspace(w.id, { deleteNotes: true });
    expect(fs.namesAt('/rnote-workspaces')).toContain(w.id);
  });

  it('reports a lost permission as needs-permission and can ask again', async () => {
    const { store, backend } = await setup();
    const handle = { name: 'My folder' } as unknown as FileSystemDirectoryHandle;
    const w = await store.addFolderWorkspace(handle, { name: 'Disk' });
    backend.handle(w.id, 'prompt');
    await expect(store.listFolder(w.id)).rejects.toMatchObject({ code: 'needs-permission' });
    backend.handle(w.id, 'granted');
    expect(await store.listFolder(w.id)).toEqual([]);
  });

  it('switches an empty private workspace to a folder and keeps nothing behind', async () => {
    const { store, fs } = await setup();
    const w = await privateWorkspace(store, 'School');
    expect(await store.isEmptyWorkspace(w.id)).toBe(true);
    // An empty trash is still empty.
    await store.emptyTrash(w.id);
    expect(await store.isEmptyWorkspace(w.id)).toBe(true);
    const handle = { name: 'School folder' } as unknown as FileSystemDirectoryHandle;
    const switched = await store.setWorkspaceFolder(w.id, handle);
    expect(switched).toMatchObject({ id: w.id, name: 'School', kind: 'folder', permission: 'granted' });
    expect(store.folderNameOf(w.id)).toBe('School folder');
    // The private directory of the old private workspace is gone; its notes are in the folder now.
    expect(fs.namesAt('/rnote-workspaces')).not.toContain(w.id);
    const note = await store.createNote(w.id, [], { content: bytes('x') });
    expect(note.name).toBe('note.rnote');
    expect((await store.listFolder(w.id)).map((e) => e.name)).toEqual(['note.rnote']);
  });

  it('keeps a private workspace with notes, files, folders or a used trash from being switched', async () => {
    const { store } = await setup();
    const handle = { name: 'Elsewhere' } as unknown as FileSystemDirectoryHandle;

    const withNote = await privateWorkspace(store, 'With note');
    await store.createNote(withNote.id, [], { content: bytes('x') });
    expect(await store.isEmptyWorkspace(withNote.id)).toBe(false);
    await expect(store.setWorkspaceFolder(withNote.id, handle)).rejects.toMatchObject({ code: 'not-empty' });
    expect((await store.getWorkspace(withNote.id)).kind).toBe('private');
    expect((await store.listFolder(withNote.id)).map((e) => e.name)).toEqual(['note.rnote']);

    const withFolder = await privateWorkspace(store, 'With folder');
    await store.createFolder(withFolder.id, [], 'empty folder');
    expect(await store.isEmptyWorkspace(withFolder.id)).toBe(false);

    const withFile = await privateWorkspace(store, 'With file');
    const dir = await store.workspaceDirectory(withFile.id, true);
    const file = await dir.getFileHandle('picture.png', { create: true });
    const writable = await (file as unknown as { createWritable(): Promise<{ write(b: Uint8Array): Promise<void>; close(): Promise<void> }> }).createWritable();
    await writable.write(bytes('png'));
    await writable.close();
    expect(await store.isEmptyWorkspace(withFile.id)).toBe(false);

    const withTrash = await privateWorkspace(store, 'With trash');
    await store.createNote(withTrash.id, [], { content: bytes('x') });
    await store.trashEntry(withTrash.id, [], 'note.rnote');
    expect(await store.isEmptyWorkspace(withTrash.id)).toBe(false);
    await expect(store.setWorkspaceFolder(withTrash.id, handle)).rejects.toMatchObject({ code: 'not-empty' });

    // Once the trash is emptied the workspace is empty again.
    await store.emptyTrash(withTrash.id);
    expect(await store.isEmptyWorkspace(withTrash.id)).toBe(true);
  });

  it('finds the workspace that already holds a folder, comparing handles', async () => {
    const { store } = await setup();
    const a = { name: 'Photos', isSameEntry: async function (other: unknown) { return other === a; } } as unknown as FileSystemDirectoryHandle;
    const b = { name: 'Photos', isSameEntry: async function (other: unknown) { return other === b; } } as unknown as FileSystemDirectoryHandle;
    expect(await store.workspaceForFolder(a)).toBeNull();
    const w = await store.addFolderWorkspace(a, { name: 'Gallery' });
    expect((await store.workspaceForFolder(a))?.id).toBe(w.id);
    expect(await store.workspaceForFolder(b)).toBeNull();
  });

  it('asks the browser for a folder and reports a cancel as cancelled', async () => {
    const { store } = await setup();
    const handle = { name: 'Picked' } as unknown as FileSystemDirectoryHandle;
    const original = globalThis.window;
    const setPicker = (picker: unknown) => {
      (globalThis as unknown as { window?: unknown }).window = { showDirectoryPicker: picker };
    };
    try {
      setPicker(async () => handle);
      expect(await store.chooseFolder()).toBe(handle);
      setPicker(async () => { throw new DOMException('closed', 'AbortError'); });
      await expect(store.chooseFolder()).rejects.toMatchObject({ code: 'cancelled' });
      setPicker(undefined);
      await expect(store.chooseFolder()).rejects.toMatchObject({ code: 'unsupported' });
    } finally {
      if (original === undefined) delete (globalThis as unknown as { window?: unknown }).window;
      else (globalThis as unknown as { window?: unknown }).window = original;
    }
  });
});

describe('errors are typed', () => {
  it('uses codes the interface can branch on', async () => {
    const { store } = await setup();
    const w = await privateWorkspace(store);
    await expect(store.listFolder('nope')).rejects.toMatchObject({ code: 'workspace-not-found' });
    await expect(store.listFolder(w.id, ['missing'])).rejects.toMatchObject({ code: 'folder-not-found' });
    await expect(store.readNote({ workspace: w.id, segments: [], name: 'missing.rnote' })).rejects.toMatchObject({ code: 'file-not-found' });
    await expect(store.createFolder(w.id, [], 'bad/name')).rejects.toMatchObject({ code: 'invalid-name' });
    await expect(store.createFolder(w.id, [], 'con')).rejects.toMatchObject({ code: 'reserved-name' });
    const error = await store.readNote({ workspace: w.id, segments: [], name: 'missing.rnote' }).catch((e: unknown) => e);
    expect(isWorkspaceError(error, 'file-not-found')).toBe(true);
    expect((error as Error).message).toContain('missing.rnote');
  });
});
