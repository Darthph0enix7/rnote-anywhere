// The open notes of this window: opening, saving, closing, conflicts and recovery.
//
// Whether a note is unsaved is only known by its editor. Unsaved work is also kept by the editor, as
// a recovery copy. This module decides where a note is written and when, and never throws away
// changes without being told to.

import type { Editor, EditorState, EngineConfig, ReadDocument } from '../editor/editor';
import { Autosave, isWorkspaceError, type NoteRef, type NoteStamp, type WorkspaceStore } from '../workspace';
import { saveWithPicker, download, hasSavePicker, withExtension } from './files';
import { titleFor, type TabView } from './types';

/** The part of the editor used here, so that tests can replace it. */
export type NoteEditor = Pick<
  Editor,
  | 'prepareSave' | 'discardChanges' | 'open' | 'newDocument' | 'subscribe' | 'state' | 'config' | 'setActive'
  | 'recoveryLabel' | 'touch' | 'busy' | 'findUnsaved' | 'restoreUnsaved' | 'discardUnsaved'
>;

export interface NotesOptions {
  /** Reads a file without showing it. Rejects if it is damaged. */
  read(bytes: Uint8Array): Promise<ReadDocument>;
  store(): WorkspaceStore | null;
  autosave(): { enabled: boolean; intervalMs: number };
  message(text: string, kind?: 'info' | 'error'): void;
  /** The list of notes, their names or places changed. */
  changed?(): void;
}

export interface UnsavedNote {
  id: string;
  time: number;
  title: string;
}

/** What is stored with a recovery copy. */
interface Label {
  name: string | null;
  ref: NoteRef | null;
  stamp: NoteStamp | null;
}

/** Notes that take long to save are saved less often. The recovery copy covers the time. */
const SAVE_PAUSE_MIN_MS = 3000;
const SAVE_PAUSE_MAX_MS = 60_000;
const SAVE_PAUSE_FACTOR = 10;

/** FNV-1a. Only compared together with the name and the length. */
function checksum(bytes: Uint8Array): number {
  let hash = 0x811c9dc5;
  for (const byte of bytes) hash = Math.imul(hash ^ byte, 0x01000193);
  return hash >>> 0;
}

export class Note implements TabView {
  fileName = $state<string | null>(null);
  ref = $state.raw<NoteRef | null>(null);
  handle = $state.raw<FileSystemFileHandle | null>(null);
  dirty = $state(false);
  saveState = $state<TabView['saveState']>('saved');
  failure = $state<string | null>(null);
  /** The file was changed by someone else since it was read. Nothing is written until this is solved. */
  conflict = $state(false);
  active = $state(false);
  editor = $state.raw<Editor | null>(null);
  state = $state.raw<EditorState | null>(null);
  config = $state.raw<EngineConfig | null>(null);

  stamp: NoteStamp | null = null;
  /** Recognises a file that is opened again, where the browser gives no access to the file itself. */
  source: string | null = null;
  autosave: Autosave | null = null;
  /** Gives the note free for other windows. */
  release: (() => void) | null = null;
  unsubscribe: (() => void) | null = null;
  saveDuration = 0;

  readonly ready: Promise<NoteEditor>;
  resolveReady!: (editor: NoteEditor) => void;
  rejectReady!: (error: Error) => void;

  constructor(readonly id: number) {
    this.ready = new Promise((resolve, reject) => {
      this.resolveReady = resolve;
      this.rejectReady = reject;
    });
    // Reported by whoever waits for the editor
    this.ready.catch(() => undefined);
  }

  get title(): string {
    return titleFor(this.fileName);
  }

  get kind(): TabView['kind'] {
    if (this.fileName !== null) return 'note';
    return this.dirty ? 'unsaved' : 'empty';
  }

  /** Asks the editor, because `dirty` follows one frame later. */
  get unsaved(): boolean {
    return this.editor?.state.modified ?? this.dirty;
  }

  get untouched(): boolean {
    return this.fileName === null && this.ref === null && !this.unsaved;
  }
}

const pathOf = (ref: NoteRef): string[] => [ref.workspace, ...ref.segments, ref.name];
const keyOf = (ref: NoteRef): string => JSON.stringify(pathOf(ref));
const sameStamp = (a: NoteStamp, b: NoteStamp): boolean => a.size === b.size && a.modified === b.modified;

/** Size and time of a file on the computer. */
async function stampOfFile(handle: FileSystemFileHandle): Promise<NoteStamp> {
  const { size, lastModified } = await handle.getFile();
  return { size, modified: lastModified };
}

/** Mark the note as open here. Returns null if another window has it. */
function claim(ref: NoteRef): Promise<(() => void) | null> {
  const locks = globalThis.navigator?.locks;
  if (!locks) return Promise.resolve(() => undefined);
  return new Promise((resolve, reject) => {
    locks
      .request(`rnote-note-${keyOf(ref)}`, { ifAvailable: true }, (lock) => {
        if (!lock) return resolve(null);
        return new Promise<void>((release) => resolve(release));
      })
      .catch(reject);
  });
}

function parseLabel(text: string): Label {
  try {
    const { name, ref, stamp } = JSON.parse(text) as Partial<Label>;
    return { name: name ?? null, ref: ref ?? null, stamp: stamp ?? null };
  } catch {
    return { name: null, ref: null, stamp: null };
  }
}

export class Notes {
  list = $state<Note[]>([]);
  activeId = $state(0);
  private nextId = 1;
  private readonly opening = new Map<string, Promise<Note | null>>();

  constructor(private readonly options: NotesOptions) {}

  get active(): Note | null {
    return this.list.find((n) => n.id === this.activeId) ?? null;
  }

  // Tabs

  add(): Note {
    const note = new Note(this.nextId++);
    this.list.push(note);
    this.activate(note.id);
    return note;
  }

  activate(id: number): void {
    const next = this.list.find((n) => n.id === id);
    if (!next) return;
    const before = this.active;
    if (before && before !== next) {
      // Pens are the same for all notes
      if (before.config && next.editor) this.setConfig(next, before.config);
      if (before.autosave && before.unsaved && this.options.autosave().enabled) void before.autosave.flush();
    }
    this.activeId = id;
    for (const note of this.list) {
      note.active = note.id === id;
      note.editor?.setActive(note.active);
    }
    this.options.changed?.();
  }

  move(id: number, delta: number): void {
    const from = this.list.findIndex((n) => n.id === id);
    const to = from + delta;
    if (from < 0 || to < 0 || to >= this.list.length) return;
    const [note] = this.list.splice(from, 1);
    this.list.splice(to, 0, note!);
    this.options.changed?.();
  }

  setConfig(note: Note, config: EngineConfig): void {
    if (!note.editor) return;
    note.editor.config = config;
    note.config = note.editor.config;
  }

  /** Called once the drawing area of a note exists. */
  attach(note: Note, editor: Editor): void {
    note.editor = editor;
    editor.setActive(note.active);
    this.updateLabel(note);
    note.unsubscribe = editor.subscribe((state) => {
      note.state = state;
      // The same object as long as nothing changed, so that the interface is not updated for nothing
      const config = editor.config;
      if (JSON.stringify(config) !== JSON.stringify(note.config)) note.config = config;
      note.dirty = state.modified;
      if (!state.modified) return;
      if (note.saveState === 'saved') note.saveState = 'waiting';
      if (!note.conflict && this.options.autosave().enabled) note.autosave?.changed();
    });
    note.resolveReady(editor);
  }

  /** Called when the drawing area is gone. */
  detach(note: Note): void {
    note.unsubscribe?.();
    note.unsubscribe = null;
    note.editor = null;
  }

  private updateLabel(note: Note): void {
    const label: Label = { name: note.fileName, ref: note.ref, stamp: note.stamp };
    if (note.editor) note.editor.recoveryLabel = JSON.stringify(label);
  }

  private place(note: Note, place: { fileName: string | null; ref?: NoteRef; handle?: FileSystemFileHandle | null; stamp?: NoteStamp }): void {
    note.fileName = place.fileName;
    note.ref = place.ref ?? null;
    note.handle = place.handle ?? null;
    note.stamp = place.stamp ?? null;
    note.source = null;
    note.conflict = false;
    note.failure = null;
    this.stopAutosave(note);
    if (note.ref) note.autosave = this.createAutosave(note);
    this.updateLabel(note);
    this.options.changed?.();
  }

  private stopAutosave(note: Note): void {
    note.autosave?.close();
    note.autosave = null;
    note.saveState = note.unsaved ? 'waiting' : 'saved';
  }

  private giveFree(note: Note): void {
    note.release?.();
    note.release = null;
  }

  private createAutosave(note: Note): Autosave {
    const settings = this.options.autosave;
    let pending: Awaited<ReturnType<NoteEditor['prepareSave']>> | null = null;
    const autosave: Autosave = new Autosave({
      get delay() {
        return Math.min(SAVE_PAUSE_MAX_MS, Math.max(SAVE_PAUSE_MIN_MS, note.saveDuration * SAVE_PAUSE_FACTOR));
      },
      get interval() {
        return settings().intervalMs;
      },
      bytes: async () => {
        // Never in the middle of a stroke
        while (note.editor?.busy) await new Promise((resolve) => setTimeout(resolve, 100));
        if (!note.editor) throw new Error('The note is closed.');
        const start = performance.now();
        pending = await note.editor.prepareSave();
        note.saveDuration = performance.now() - start;
        return pending.bytes;
      },
      write: async (bytes) => {
        const store = this.options.store();
        const { ref } = note;
        if (!store || !ref) throw new Error('The notebook is not available.');
        const written = await store.writeNote(ref, bytes, { expect: note.stamp ?? undefined });
        note.stamp = { size: written.size, modified: written.modified };
        this.updateLabel(note);
        pending?.markSaved();
      },
      onState: (state) => {
        if (note.autosave !== autosave) return;
        const failedBefore = note.saveState === 'failed';
        note.saveState = state.kind;
        note.failure = state.kind === 'failed' ? state.reason : null;
        if (state.kind !== 'failed') return;
        if (state.code === 'modified') this.setConflict(note);
        else if (!failedBefore) this.options.message(`${note.title} could not be saved. ${state.reason}`, 'error');
      },
    });
    return autosave;
  }

  // Opening

  findOpen(ref: NoteRef): Note | undefined {
    return this.list.find((n) => n.ref && keyOf(n.ref) === keyOf(ref));
  }

  /** The current tab if nothing is in it, otherwise a new one. */
  private emptyTab(): Note {
    return this.active?.untouched ? this.active : this.add();
  }

  /** Open a note from the notebook. Returns null if that failed; the user was told then. */
  openRef(ref: NoteRef, quiet = false): Promise<Note | null> {
    const open = this.findOpen(ref);
    if (open) {
      this.activate(open.id);
      return Promise.resolve(open);
    }
    const key = keyOf(ref);
    let work = this.opening.get(key);
    if (!work) {
      work = this.readRef(ref, quiet).finally(() => this.opening.delete(key));
      this.opening.set(key, work);
    }
    return work;
  }

  private async readRef(ref: NoteRef, quiet: boolean): Promise<Note | null> {
    const message = (text: string) => (quiet ? console.warn(text) : this.options.message(text, 'error'));
    const store = this.options.store();
    if (!store) {
      message('The notebook is not available.');
      return null;
    }
    const release = await claim(ref);
    if (!release) {
      message(`${titleFor(ref.name)} is already open in another window.`);
      return null;
    }
    try {
      const { bytes, stamp } = await store.readNote(ref);
      const note = await this.show(bytes, { fileName: ref.name, ref: { ...ref, segments: [...ref.segments] }, stamp });
      note.release = release;
      return note;
    } catch (error) {
      release();
      message(`${titleFor(ref.name)} could not be opened. ${reason(error)}`);
      return null;
    }
  }

  /** Open a file from the computer. */
  async openFile(name: string, bytes: Uint8Array, handle: FileSystemFileHandle | null): Promise<Note | null> {
    if (handle) {
      for (const note of this.list) {
        if (note.handle && (await note.handle.isSameEntry(handle).catch(() => false))) {
          this.activate(note.id);
          return note;
        }
      }
    }
    const source = handle ? null : `${name} ${bytes.length} ${checksum(bytes)}`;
    const opened = source && this.list.find((note) => note.source === source);
    if (opened) {
      this.activate(opened.id);
      return opened;
    }
    try {
      const stamp = handle ? await stampOfFile(handle) : undefined;
      const note = await this.show(bytes, { fileName: name, handle, stamp });
      note.source = source;
      return note;
    } catch (error) {
      this.options.message(`${name} could not be opened. ${reason(error)}`, 'error');
      return null;
    }
  }

  private async show(bytes: Uint8Array, place: Parameters<Notes['place']>[1]): Promise<Note> {
    // First, so that a damaged file does not open a tab. An empty file is a note nothing was written to yet.
    const document = bytes.length > 0 ? await this.options.read(bytes) : null;
    for (;;) {
      const note = this.emptyTab();
      const editor = await note.ready;
      // The user can have started drawing in the meantime
      if (!note.untouched) continue;
      if (document) editor.open(document);
      else editor.newDocument();
      this.place(note, place);
      return note;
    }
  }

  // Saving

  /** `needs-place`: the note was never saved, so the user has to choose where to. */
  async save(note: Note): Promise<'saved' | 'failed' | 'needs-place'> {
    if (note.conflict) return 'failed';
    if (note.autosave) {
      if (note.unsaved) note.autosave.changed();
      return (await note.autosave.flush()) ? 'saved' : 'failed';
    }
    if (!note.handle) return 'needs-place';
    return (await this.saveToComputer(note, note.fileName ?? '', note.handle)) ? 'saved' : 'failed';
  }

  /** Returns false if it failed or the user changed their mind. */
  async saveToComputer(note: Note, name: string, handle: FileSystemFileHandle | null = null): Promise<boolean> {
    if (!note.editor) return false;
    const before = note.saveState;
    try {
      // Another program can have changed the file since it was read
      if (handle && handle === note.handle && note.stamp && !sameStamp(await stampOfFile(handle), note.stamp)) {
        this.setConflict(note);
        return false;
      }
      note.saveState = 'saving';
      const { bytes, markSaved } = await note.editor.prepareSave();
      const file = handle || hasSavePicker() ? await saveWithPicker(bytes, name, handle) : download(bytes, name);
      const stamp = file.handle ? await stampOfFile(file.handle) : undefined;
      markSaved();
      if (note.ref) this.giveFree(note);
      this.place(note, { fileName: file.name, handle: file.handle, stamp });
      this.options.message(file.how === 'download' ? `Saved as a download named ${file.name}.` : `Saved ${file.name}.`);
      return true;
    } catch (error) {
      note.saveState = before;
      if (error instanceof DOMException && error.name === 'AbortError') return false;
      this.options.message(`The file could not be saved. ${reason(error)}`, 'error');
      return false;
    }
  }

  /** Save as a new note in the notebook. An existing one is never replaced. */
  async saveToNotebook(note: Note, workspace: string, segments: string[], name: string): Promise<boolean> {
    const store = this.options.store();
    if (!store || !note.editor) return false;
    let release: (() => void) | null = null;
    try {
      const { bytes, markSaved } = await note.editor.prepareSave();
      const entry = await store.createNote(workspace, segments, { name: withExtension(name), content: bytes });
      const ref = { workspace, segments: [...segments], name: entry.name };
      release = await claim(ref);
      markSaved();
      this.giveFree(note);
      note.release = release;
      this.place(note, { fileName: entry.name, ref, stamp: { size: entry.size, modified: entry.modified } });
      return true;
    } catch (error) {
      release?.();
      this.options.message(`The note could not be saved. ${reason(error)}`, 'error');
      return false;
    }
  }

  /** Make a new note in a folder of the notebook and show it. It is a complete file at once, so that desktop can open it too. */
  async createIn(workspace: string, segments: string[]): Promise<void> {
    const note = this.emptyTab();
    await note.ready;
    await this.saveToNotebook(note, workspace, segments, 'note');
  }

  /** Write everything that has a place. For when the window is hidden. */
  async flushAll(): Promise<void> {
    if (!this.options.autosave().enabled) return;
    await Promise.all(this.list.map((n) => (n.unsaved && !n.conflict ? n.autosave?.flush() : undefined)));
  }

  // Closing

  /** Returns false if the note is unsaved and the user has to decide. */
  async close(id: number): Promise<boolean> {
    const note = this.list.find((n) => n.id === id);
    if (!note) return true;
    if (note.unsaved) {
      const automatic = note.autosave && !note.conflict && this.options.autosave().enabled;
      if (!automatic || !(await note.autosave!.flush()) || note.unsaved) return false;
    }
    this.remove(note);
    return true;
  }

  /** Close without saving. */
  async discard(id: number): Promise<void> {
    const note = this.list.find((n) => n.id === id);
    if (!note) return;
    this.stopAutosave(note);
    await note.editor?.discardChanges();
    this.remove(note);
  }

  private remove(note: Note): void {
    const index = this.list.indexOf(note);
    if (index < 0) return;
    note.autosave?.close();
    note.autosave = null;
    this.giveFree(note);
    this.list.splice(index, 1);
    if (this.list.length === 0) this.add();
    else if (note.id === this.activeId) this.activate(this.list[Math.min(index, this.list.length - 1)]!.id);
    this.options.changed?.();
  }

  // Changes from outside

  private setConflict(note: Note): void {
    if (note.conflict) return;
    this.stopAutosave(note);
    note.conflict = true;
    note.saveState = 'failed';
  }

  /** Look for files that other programs or windows changed. */
  async checkFiles(): Promise<void> {
    const store = this.options.store();
    for (const note of [...this.list]) {
      const { ref, handle, stamp } = note;
      if (!stamp || note.conflict || note.saveState === 'saving') continue;
      // Our own writes change the file as well, also while it is looked at
      const same = () => note.ref === ref && note.handle === handle && note.stamp === stamp && note.saveState !== 'saving';
      try {
        const now = ref ? await store?.stampNote(ref) : handle && (await stampOfFile(handle));
        if (now && same() && !sameStamp(now, stamp)) this.setConflict(note);
      } catch (error) {
        const gone = isWorkspaceError(error, 'file-not-found') || (error instanceof DOMException && error.name === 'NotFoundError');
        if (gone && same()) this.lost(note);
      }
    }
  }

  /**
   * `mine` replaces the file, `theirs` loads it and drops the changes made here, `copy` keeps both.
   */
  async solveConflict(note: Note, choice: 'mine' | 'theirs' | 'copy'): Promise<boolean> {
    if (note.handle) return this.solveFileConflict(note, note.handle, choice);
    const store = this.options.store();
    const { ref } = note;
    if (!store || !ref || !note.editor) return false;
    try {
      if (choice === 'copy') return await this.saveToNotebook(note, ref.workspace, ref.segments, `${note.title} (copy)`);
      if (choice === 'theirs') {
        const { bytes, stamp } = await store.readNote(ref);
        const document = await this.options.read(bytes);
        note.editor.open(document);
        this.place(note, { fileName: ref.name, ref, stamp });
        return true;
      }
      this.place(note, { fileName: ref.name, ref, stamp: await store.stampNote(ref) });
      note.editor.touch();
      note.autosave!.changed();
      return await note.autosave!.flush();
    } catch (error) {
      this.options.message(`That did not work. ${reason(error)}`, 'error');
      return false;
    }
  }

  /** For `copy`, the note loses its file, and the user has to choose a new place. */
  private async solveFileConflict(note: Note, handle: FileSystemFileHandle, choice: 'mine' | 'theirs' | 'copy'): Promise<boolean> {
    if (!note.editor) return false;
    const { fileName } = note;
    try {
      if (choice === 'copy') {
        this.place(note, { fileName: `${note.title} (copy)` });
        note.editor.touch();
        return false;
      }
      const stamp = await stampOfFile(handle);
      if (choice === 'mine') {
        this.place(note, { fileName, handle, stamp });
        note.editor.touch();
        return await this.saveToComputer(note, fileName ?? '', handle);
      }
      const document = await this.options.read(new Uint8Array(await (await handle.getFile()).arrayBuffer()));
      note.editor.open(document);
      this.place(note, { fileName, handle, stamp });
      return true;
    } catch (error) {
      this.options.message(`That did not work. ${reason(error)}`, 'error');
      return false;
    }
  }

  /** A note or a folder was moved or renamed. Open notes follow it. */
  async followMove(from: NoteRef, to: NoteRef): Promise<void> {
    const old = pathOf(from);
    for (const note of this.list) {
      if (!note.ref) continue;
      const path = pathOf(note.ref);
      if (path.length < old.length || !old.every((part, i) => path[i] === part)) continue;
      const [workspace, ...rest] = [...pathOf(to), ...path.slice(old.length)] as [string, ...string[]];
      const ref = { workspace, segments: rest.slice(0, -1), name: rest.at(-1)! };
      const release = await claim(ref);
      this.giveFree(note);
      note.release = release;
      const stamp = await this.options.store()?.stampNote(ref).catch(() => null);
      this.place(note, { fileName: ref.name, ref, stamp: stamp ?? undefined });
      // A change can have been written to the old place while it was being moved
      note.editor?.touch();
    }
  }

  /** A note or a folder was deleted. Open notes stay, but have no place any more. */
  forget(where: NoteRef): void {
    const gone = pathOf(where);
    for (const note of this.list) {
      if (note.ref && gone.every((part, i) => pathOf(note.ref!)[i] === part)) this.lost(note);
    }
  }

  private lost(note: Note): void {
    this.giveFree(note);
    this.place(note, { fileName: note.fileName });
    note.editor?.touch();
    this.options.message(`The file of ${note.title} was removed. The note is still open here, but not saved.`, 'error');
  }

  // Recovery

  async findUnsaved(): Promise<UnsavedNote[]> {
    const editor = await this.active?.ready.catch(() => null);
    const found = (await editor?.findUnsaved().catch(() => [])) ?? [];
    return found.map(({ id, time, label }) => ({ id, time, title: titleFor(parseLabel(label).name) }));
  }

  /** Open an unsaved note again. The copy is kept until the editor has written its own. */
  async restore(id: string): Promise<boolean> {
    const finder = await this.active?.ready.catch(() => null);
    const found = (await finder?.findUnsaved().catch(() => []))?.find((u) => u.id === id);
    if (!found) return false;
    const { name, ref, stamp } = parseLabel(found.label);
    const store = this.options.store();
    try {
      // Back to its old place, unless other changes were made there
      const open = ref && this.findOpen(ref);
      if (open && !open.unsaved) this.activate(open.id);
      const note = open && !open.unsaved ? open : this.emptyTab();
      const editor = await note.ready;
      const now = ref && store ? await store.stampNote(ref).catch(() => null) : null;
      const release = ref && now && note !== open ? await claim(ref) : null;
      const missing = await editor.restoreUnsaved(id);
      if (ref && now && (note === open || release)) {
        if (release) note.release = release;
        this.place(note, { fileName: ref.name, ref, stamp: now });
        if (!stamp || !sameStamp(now, stamp)) this.setConflict(note);
        else note.editor?.touch();
      } else {
        this.place(note, { fileName: name });
      }
      if (missing > 0) this.options.message(`${note.title}: ${missing} pictures could not be restored.`, 'error');
      return true;
    } catch (error) {
      this.options.message(`The note could not be restored. ${reason(error)}`, 'error');
      return false;
    }
  }

  async deleteUnsaved(id: string): Promise<void> {
    const editor = await this.active?.ready.catch(() => null);
    await editor?.discardUnsaved(id);
  }

  /** Whether closing the window now would lose something. */
  get anyUnsaved(): boolean {
    return this.list.some((n) => n.unsaved);
  }
}

function reason(error: unknown): string {
  return error instanceof Error && error.message ? error.message : 'Please try again.';
}
