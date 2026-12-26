// The workspace store: the one object the interface talks to for workspaces,
// folders, notes, the trash, search and storage information.
//
// Two kinds of workspace go through the same code:
//
//  - `private`: notes in the browser's origin private file system (OPFS),
//    always available over HTTPS.
//  - `folder`: a real folder on the computer, through the File System Access
//    API. Only browsers with it offer this (Chrome and Edge on desktop).
//
// Everything above the handles is the same tree code for both. What differs:
// the primitive copy/move/read/write operations, permissions (a real folder
// can lose its permission after the browser restarts), and how a change made
// in one window reaches another (OPFS has no change events, so windows tell
// each other through a BroadcastChannel; a real folder is announced the same
// way by our own windows, and a refresh of a real folder re-reads the
// directory from disk, which picks up changes made by other programs too).

import { WorkspaceError, translate, wsError } from './errors';
import { MemoryBackend, type Backend } from './memory-backend';
import { IndexedDbMeta, cleanColor, cleanIcon, isWorkspaceKind, newId, suggestWorkspaceName, toWorkspace, type MetaStorage, type StoredWorkspace } from './meta';
import { opfsHooks, privateRoot, removeWorkspaceDirectory } from './private-backend';
import { fsaHooks } from './fsa-hooks';
import {
  checkName,
  children,
  copyEntryAs,
  copyEntryTo,
  countUnder,
  deleteTrashEntry,
  describeHandle,
  duplicateEntry,
  emptyTrash as emptyTrashTree,
  ensureRoot,
  findChild,
  listDir,
  listTrash as listTrashTree,
  makeFolder,
  moveEntry,
  readNote,
  renameEntry,
  restoreTrashEntry,
  sameName,
  statNote,
  trashEntry,
  trashName,
  uniqueNoteName,
  wrapDir,
  writeNote,
  type DirHandle,
  type NoteRef,
  type NoteStamp,
  type StoreHooks,
} from './tree';
import {
  DEFAULT_WORKSPACE_COLOR,
  DEFAULT_WORKSPACE_ICON,
  type DeletionPreview,
  type EntryFilter,
  type FolderEntry,
  type OpenNote,
  type SaveOptions,
  type SearchHit,
  type StorageInfo,
  type TrashItem,
  type Workspace,
  type WorkspaceFields,
  type WorkspaceIcon,
  type WorkspaceKind,
} from './types';

/** Files bigger than this are not opened; matches web/src/ui/files.ts. */
export const MAX_FILE_BYTES = 400 * 1024 * 1024;

/** What a change in a window tells the others. */
export interface WorkspaceChange {
  workspace: string;
  /** Folder segments the change is about; `[]` is the root. */
  segments: string[];
  /** Changed path: entry name when one, plus folder. */
  entry?: string;
  /** What happened. `'workspaces'` means the list itself changed. */
  action: 'created' | 'changed' | 'deleted' | 'moved' | 'renamed' | 'trashed' | 'restored' | 'trash-emptied' | 'workspaces';
}

export type ChangeListener = (change: WorkspaceChange) => void;

export interface StoreOptions {
  /**
   * Where the workspace list is kept. Defaults to IndexedDB in the browser;
   * `null` keeps it only for this session (tests).
   */
  meta?: MetaStorage | null;
  /**
   * Use BroadcastChannel to tell other windows of changes. Defaults to true
   * where the browser has it.
   */
  broadcast?: BroadcastChannel | null;
  /**
   * Where the files live. Browser OPFS and real folders by default; tests pass
   * a MemoryBackend over a FakeFs.
   */
  backend?: Backend;
}

const BROADCAST_CHANNEL = 'rnote-workspace-changes';
const TRASH = '.trash';

interface WorkspaceRecord {
  id: string;
  name: string;
  color: string;
  icon: WorkspaceIcon;
  kind: WorkspaceKind;
  /** The handle of a real folder. */
  handle?: FileSystemDirectoryHandle;
  /** The folder's name when it was chosen, for display when the handle is gone. */
  folderName?: string;
}

function copy<T>(value: T): T {
  return structuredClone(value);
}

function bytesOf(data: Uint8Array | ArrayBuffer): Uint8Array {
  return data instanceof Uint8Array ? data : new Uint8Array(data);
}

/** True when the browser has the File System Access API here. */
export function hasFolderAccess(): boolean {
  return typeof window !== 'undefined' && typeof (window as { showDirectoryPicker?: unknown }).showDirectoryPicker === 'function';
}

export class WorkspaceStore {
  private records: WorkspaceRecord[] = [];
  private readonly meta: MetaStorage | null;
  private readonly folderHooks: StoreHooks = fsaHooks(MAX_FILE_BYTES);
  private readonly backend: Backend;
  private readonly channel: BroadcastChannel | null;
  private readonly listeners = new Set<ChangeListener>();
  private loaded = false;

  /** The backend in use; exported for tests and diagnostics. */
  get storage(): Backend {
    return this.backend;
  }


  private readonly id: string;

  private constructor(options: StoreOptions) {
    this.id = newId();
    this.meta = options.meta === undefined ? defaultMeta() : options.meta;
    this.backend = options.backend ?? new BrowserBackend();
    this.channel = options.broadcast === undefined ? defaultChannel() : options.broadcast;
    if (this.channel) {
      this.channel.onmessage = (event: MessageEvent<{ from: string; change: WorkspaceChange }>) => {
        if (!event.data || event.data.from === this.id) return;
        for (const listener of this.listeners) listener(event.data.change);
      };
    }
  }

  /**
   * Opens the workspace store: reads the saved list (IndexedDB by default) and
   * checks the permission of every real folder without asking for it.
   */
  static async open(options: StoreOptions = {}): Promise<WorkspaceStore> {
    const store = new WorkspaceStore(options);
    await store.load();
    return store;
  }

  /** A store with an in-memory list, for tests. */
  static async inMemory(options: StoreOptions = {}): Promise<WorkspaceStore> {
    return WorkspaceStore.open({ ...options, meta: null, broadcast: null });
  }

  private async load(): Promise<void> {
    if (this.loaded) return;
    this.loaded = true;
    const stored = this.meta ? await this.meta.read().catch(() => null) : null;
    const list = stored ?? [];
    this.records = [];
    for (const item of list) {
      if (!isWorkspaceKind(item.kind) || typeof item.id !== 'string' || typeof item.name !== 'string') continue;
      this.records.push({
        id: item.id,
        name: item.name,
        color: cleanColor(item.color),
        icon: cleanIcon(item.icon),
        kind: item.kind,
        handle: item.handle,
        folderName: item.folderName,
      });
    }
  }

  private async save(): Promise<void> {
    if (!this.meta) return;
    const stored: StoredWorkspace[] = this.records.map((record) => ({
      id: record.id,
      name: record.name,
      color: record.color,
      icon: record.icon,
      kind: record.kind,
      handle: record.handle,
      folderName: record.folderName,
    }));
    try {
      await this.meta.write(stored);
    } catch (error) {
      throw wsError('unknown', `Could not save the list of workspaces: ${error instanceof Error ? error.message : String(error)}.`);
    }
  }

  private find(id: string): WorkspaceRecord {
    const record = this.records.find((candidate) => candidate.id === id);
    if (!record) throw wsError('workspace-not-found', 'That workspace no longer exists.');
    return record;
  }

  private async permissionOf(record: WorkspaceRecord): Promise<Workspace['permission']> {
    if (record.kind === 'private') return 'private';
    if (!record.handle) return 'denied';
    try {
      return await queryPermission(record.handle);
    } catch {
      return 'denied';
    }
  }

  private async describe(record: WorkspaceRecord): Promise<Workspace> {
    return toWorkspace(
      { id: record.id, name: record.name, color: record.color, icon: record.icon, kind: record.kind, handle: record.handle, folderName: record.folderName },
      await this.permissionOf(record),
    );
  }

  // -------------------------------------------------------------------------
  // Telling windows about changes
  // -------------------------------------------------------------------------

  /** Tells other windows (and this store's listeners) that something changed. */
  private emit(change: WorkspaceChange): void {
    for (const listener of this.listeners) listener(change);
    try {
      this.channel?.postMessage({ from: this.id, change: copy(change) });
    } catch {
      // A closed channel or a browser without structured clone for it; local
      // listeners already heard.
    }
  }

  /** Subscribes to changes made here and in other windows. */
  onChange(listener: ChangeListener): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  /** Stops listening to other windows and closes the channel. */
  close(): void {
    this.channel?.close();
    this.listeners.clear();
  }

  // -------------------------------------------------------------------------
  // Workspaces
  // -------------------------------------------------------------------------

  /** The workspaces, in the order the user put them, with their permissions. */
  async listWorkspaces(): Promise<Workspace[]> {
    const out: Workspace[] = [];
    for (const record of this.records) out.push(await this.describe(record));
    return out;
  }

  async getWorkspace(id: string): Promise<Workspace> {
    return this.describe(this.find(id));
  }

  /** The permission of a real folder: check it without asking the user. */
  async workspacePermission(id: string): Promise<Workspace['permission']> {
    return this.permissionOf(this.find(id));
  }

  /**
   * Asks the user to let this page use a real folder again. Must be called
   * from a user action (a click): browsers refuse the request otherwise. The
   * folder's permission is often lost after the browser restarts.
   */
  async requestWorkspacePermission(id: string): Promise<Workspace['permission']> {
    const record = this.find(id);
    if (record.kind === 'private') return 'private';
    if (!record.handle) {
      throw wsError('needs-permission', `The workspace "${record.name}" has no folder any more. Pick the folder again.`);
    }
    try {
      const permission = await requestPermission(record.handle);
      return permission;
    } catch (error) {
      if (typeof error === 'object' && error !== null && (error as { name?: string }).name === 'AbortError') {
        return await this.permissionOf(record);
      }
      throw wsError('permission-denied', `The browser did not let the app use the folder of "${record.name}".`);
    }
  }

  /**
   * Makes a private workspace: its notes go into the browser's private
   * storage, under a new directory. Returns it once it exists there.
   */
  async createPrivateWorkspace(fields: WorkspaceFields = {}): Promise<Workspace> {
    const record: WorkspaceRecord = {
      id: newId(),
      name: this.workspaceName(fields.name),
      color: cleanColor(fields.color ?? DEFAULT_WORKSPACE_COLOR),
      icon: cleanIcon(fields.icon ?? DEFAULT_WORKSPACE_ICON),
      kind: 'private',
    };
    await this.backend.ensureWorkspace(record);
    this.records.push(record);
    await this.save();
    const workspace = await this.describe(record);
    this.emit({ workspace: record.id, segments: [], action: 'workspaces' });
    return workspace;
  }

  /**
   * Adds a real folder as a workspace. Without `handle`, the browser asks the
   * user to pick a folder, which only works from a user action. Removing such
   * a workspace later only forgets it; nothing in the folder is deleted.
   */
  async addFolderWorkspace(handle?: FileSystemDirectoryHandle, fields: WorkspaceFields = {}): Promise<Workspace> {
    const chosen = handle ?? (await this.pickFolder());
    let permission: PermissionState = 'prompt';
    try {
      permission = await requestPermission(chosen);
    } catch {
      permission = 'prompt';
    }
    const record: WorkspaceRecord = {
      id: newId(),
      name: this.workspaceName(fields.name ?? folderName(chosen)),
      color: cleanColor(fields.color ?? DEFAULT_WORKSPACE_COLOR),
      icon: cleanIcon(fields.icon ?? DEFAULT_WORKSPACE_ICON),
      kind: 'folder',
      handle: chosen,
      folderName: folderName(chosen),
    };
    this.records.push(record);
    await this.save();
    const workspace = await this.describe(record);
    if (permission !== 'granted') {
      // The list is saved; the caller can ask for permission from a click.
    }
    this.emit({ workspace: record.id, segments: [], action: 'workspaces' });
    return workspace;
  }

  /**
   * Asks the user to pick a folder on the computer, without adding it as a
   * workspace. `cancelled` when the user closes the picker; `unsupported` when
   * the browser has no folder picker here. Must be called from a user action.
   */
  async chooseFolder(): Promise<FileSystemDirectoryHandle> {
    return this.pickFolder();
  }

  /**
   * The folder workspace that already holds `handle`, if any, comparing the
   * handles with isSameEntry: the same folder picked twice is the same folder.
   */
  async workspaceForFolder(handle: FileSystemDirectoryHandle): Promise<Workspace | null> {
    for (const record of this.records) {
      if (record.kind !== 'folder' || !record.handle) continue;
      if (record.handle === handle) return this.describe(record);
      try {
        if (typeof record.handle.isSameEntry === 'function' && (await record.handle.isSameEntry(handle))) {
          return this.describe(record);
        }
      } catch {
        // A handle that can not be compared is not the same.
      }
    }
    return null;
  }

  /**
   * Whether a private workspace holds nothing that could be left behind:
   * nothing in its root (no notes, files or folders, even empty ones) and an
   * empty trash or none. The trash is a folder in the root itself, so its
   * children are inspected directly rather than through the visible listing.
   */
  async isEmptyWorkspace(id: string): Promise<boolean> {
    const record = this.find(id);
    let root: DirHandle;
    try {
      root = await this.dirAt(record, [], false);
    } catch (error) {
      if (error instanceof WorkspaceError && error.code === 'workspace-not-found') return true;
      throw error;
    }
    try {
      for (const child of await children(root)) {
        if (child.name === TRASH) {
          // An empty trash holds nothing; anything left in it would be orphaned.
          if (child.kind === 'directory' && (await children(child)).length > 0) return false;
          continue;
        }
        if (child.name.startsWith('.rnote-tmp-')) continue;
        // Any other entry at all, hidden or not: notes, files, folders.
        return false;
      }
      return true;
    } catch (error) {
      throw translate(error, 'check the workspace');
    }
  }

  /**
   * Switches a workspace to a real folder on the computer: the workspace keeps
   * its id, name, colour and icon and from then on keeps its notes in that
   * folder. Only a workspace with nothing stored in it may be switched: a
   * private workspace with notes would lose them, since its private directory
   * would no longer be looked at. A workspace that already is a folder keeps
   * its notes wherever they are (it only points at another folder). The old
   * private directory is removed to leave nothing behind.
   */
  async setWorkspaceFolder(id: string, handle: FileSystemDirectoryHandle): Promise<Workspace> {
    const record = this.find(id);
    if (record.kind === 'private') {
      if (!(await this.isEmptyWorkspace(id))) {
        throw wsError('not-empty', `"${record.name}" has notes in it, so its folder can not be changed. Make a new workspace for a folder on this computer instead.`);
      }
    }
    try {
      await requestPermission(handle);
    } catch {
      // The list is saved; the caller can ask for permission from a click.
    }
    // The question can stay open for long, and another window can have saved a note meanwhile
    if (record.kind === 'private' && !(await this.isEmptyWorkspace(id))) {
      throw wsError('not-empty', `"${record.name}" has notes in it, so its folder can not be changed.`);
    }
    const previous: WorkspaceRecord = { ...record };
    record.kind = 'folder';
    record.handle = handle;
    record.folderName = folderName(handle);
    await this.save();
    if (previous.kind === 'private') {
      // The private directory is empty; removing it keeps nothing behind to
      // be orphaned. A failure here does not undo the switch.
      await this.backend.deleteWorkspace(previous).catch(() => undefined);
    }
    const workspace = await this.describe(record);
    this.emit({ workspace: id, segments: [], action: 'workspaces' });
    return workspace;
  }

  /**
   * The name of a workspace's folder on the computer, for display: the
   * folder's own name when the handle is gone. Null for a private workspace.
   */
  folderNameOf(id: string): string | null {
    const record = this.find(id);
    if (record.kind !== 'folder') return null;
    return record.folderName ?? (record.handle ? folderName(record.handle) : null);
  }

  private async pickFolder(): Promise<FileSystemDirectoryHandle> {
    const picker = (window as { showDirectoryPicker?: (options?: { mode?: 'read' | 'readwrite' }) => Promise<FileSystemDirectoryHandle> }).showDirectoryPicker;
    if (!picker) throw wsError('unsupported', 'This browser can not open a folder from your computer. Use Chrome, Edge or Brave.');
    try {
      return await picker.call(window, { mode: 'readwrite' });
    } catch (error) {
      if (typeof error === 'object' && error !== null && (error as { name?: string }).name === 'AbortError') {
        throw wsError('cancelled', 'Cancelled.');
      }
      throw wsError('permission-denied', 'The browser did not let the app use the folder you chose.');
    }
  }

  private workspaceName(requested: string | undefined): string {
    if (requested === undefined) return suggestWorkspaceName(this.records);
    const claimed = this.records.find((record) => sameName(record.name, requested.trim()));
    if (claimed) throw wsError('name-taken', `A workspace named "${claimed.name}" already exists.`);
    if (requested.trim().length === 0) throw wsError('invalid-name', 'A workspace needs a name.');
    // Workspace names are free text on the desktop; they are not file names,
    // so only length is kept sensible.
    if (requested.length > 160) throw wsError('invalid-name', 'A workspace name can have at most 160 characters.');
    return requested.trim();
  }

  /** Renames, recolours or changes the icon of a workspace. */
  async updateWorkspace(id: string, fields: Partial<WorkspaceFields>): Promise<Workspace> {
    const record = this.find(id);
    if (fields.name !== undefined) {
      const claimed = this.records.find((other) => other.id !== id && sameName(other.name, fields.name!.trim()));
      if (claimed) throw wsError('name-taken', `A workspace named "${claimed.name}" already exists.`);
      if (fields.name.trim().length === 0) throw wsError('invalid-name', 'A workspace needs a name.');
      record.name = fields.name.trim();
    }
    if (fields.color !== undefined) record.color = cleanColor(fields.color);
    if (fields.icon !== undefined) record.icon = cleanIcon(fields.icon);
    await this.save();
    const workspace = await this.describe(record);
    this.emit({ workspace: id, segments: [], action: 'workspaces' });
    return workspace;
  }

  /** Moves a workspace to another position in the list. */
  async reorderWorkspace(id: string, toIndex: number): Promise<void> {
    const from = this.records.findIndex((record) => record.id === id);
    if (from < 0) throw wsError('workspace-not-found', 'That workspace no longer exists.');
    const [record] = this.records.splice(from, 1);
    const target = Math.max(0, Math.min(this.records.length, Math.trunc(toIndex)));
    this.records.splice(target, 0, record!);
    await this.save();
    this.emit({ workspace: id, segments: [], action: 'workspaces' });
  }

  /**
   * What removing a workspace would delete: for a private workspace the notes,
   * other files and folders in its directory; for a real folder nothing,
   * because removing it only forgets it.
   */
  async deletionPreview(id: string): Promise<DeletionPreview> {
    const record = this.find(id);
    if (record.kind === 'folder') return { notes: 0, others: 0, folders: 0 };
    const dir = await this.backend.dirAt(record, [], false);
    return countUnder(dir);
  }

  /**
   * Removes a workspace from the list. A real folder is only forgotten; its
   * files stay. A private workspace keeps its notes unless `deleteNotes` is
   * set: pass it only after telling the user how many notes go with it
   * (`deletionPreview`). `deleteNotes: true` deletes its directory, trash
   * included. A missing private directory is not an error.
   */
  async removeWorkspace(id: string, options: { deleteNotes?: boolean } = {}): Promise<DeletionPreview | null> {
    const index = this.records.findIndex((record) => record.id === id);
    if (index < 0) throw wsError('workspace-not-found', 'That workspace no longer exists.');
    const record = this.records[index]!;
    let preview: DeletionPreview | null = null;
    if (record.kind === 'private' && options.deleteNotes === true) {
      preview = await this.deletionPreview(id);
      try {
        await this.backend.deleteWorkspace(record);
      } catch (error) {
        // Without the directory the workspace can not be removed safely; keep
        // the list entry so the user can try again.
        if (!(error instanceof WorkspaceError && error.code === 'workspace-not-found')) throw error;
      }
    }
    this.records.splice(index, 1);
    await this.save();
    this.emit({ workspace: id, segments: [], action: 'workspaces' });
    return preview;
  }

  // -------------------------------------------------------------------------
  // Handles for the two kinds of workspace
  // -------------------------------------------------------------------------

  /** The operations for a workspace: private (OPFS) or a real folder. */
  private hooksFor(record: WorkspaceRecord): StoreHooks {
    return record.kind === 'private' ? this.backend.privateHooks : this.folderHooks;
  }

  /** The folder handle at `segments` under `record`, created along the way when `create`. */
  private async dirAt(record: WorkspaceRecord, segments: string[], create: boolean): Promise<DirHandle> {
    return this.backend.dirAt(record, segments, create);
  }

  private async trashOf(record: WorkspaceRecord, create: boolean): Promise<DirHandle> {
    return this.backend.trashDir(record, create);
  }

  // -------------------------------------------------------------------------
  // Listing, search
  // -------------------------------------------------------------------------

  /**
   * Lists a folder: folders first, then notes, then other files, each group in
   * natural name order, with modified time and size. `segments` walks down from
   * the workspace root; `[]` is the root.
   */
  async listFolder(workspace: string, segments: string[] = []): Promise<FolderEntry[]> {
    const record = this.find(workspace);
    const dir = await this.dirAt(record, segments, false);
    const entries = await guard(() => listDir(dir, this.hooksFor(record)), 'list the folder');
    return entries.map((entry) => ({ ...entry, workspace, segments: [...segments] }));
  }

  /**
   * The entries of one folder, filtered to what the caller wants to show:
   * `folders` for navigating, `notes` for `.rnote` files, `other` for files
   * that can be imported (PDF, images, `.xopp`, text).
   */
  async listEntries(workspace: string, segments: string[], filter: EntryFilter): Promise<FolderEntry[]> {
    const all = await this.listFolder(workspace, segments);
    if (filter === 'all') return all;
    if (filter === 'folders') return all.filter((entry) => entry.kind === 'folder');
    if (filter === 'notes') return all.filter((entry) => entry.kind === 'note');
    return all.filter((entry) => entry.kind === 'other');
  }

  /**
   * Searches every folder of one workspace (or of all when `workspace` is
   * null) by name, ignoring case. Hits are folders, notes and other files;
   * folders come first, then natural order within each folder. Deleted and
   * hidden entries and the trash are not searched.
   */
  async search(query: string, workspace?: string | null): Promise<SearchHit[]> {
    const needle = query.trim().toLowerCase();
    if (needle.length === 0) return [];
    const records = workspace === undefined || workspace === null ? this.records : [this.find(workspace)];
    const hits: SearchHit[] = [];
    for (const record of records) {
      const root = await this.dirAt(record, [], false);
      const walk = async (dir: DirHandle, segments: string[]): Promise<void> => {
        for (const entry of await listDir(dir, this.hooksFor(record))) {
          if (entry.name.toLowerCase().includes(needle)) {
            hits.push({ workspace: record.id, segments: [...segments], entry });
          }
          if (entry.kind === 'folder') {
            const child = await dir.getDirectoryHandle(entry.name, { create: false });
            await walk(child, [...segments, entry.name]);
          }
        }
      };
      await guard(() => walk(root, []), 'search the workspace');
    }
    return hits;
  }

  // -------------------------------------------------------------------------
  // Folders and files: create, read, write, rename, duplicate, move, copy, delete
  // -------------------------------------------------------------------------

  /** Creates a folder inside `segments`. The name must be free, ignoring case. */
  async createFolder(workspace: string, segments: string[], name: string): Promise<FolderEntry> {
    const record = this.find(workspace);
    const dir = await this.dirAt(record, segments, false);
    const entry = await guard(() => makeFolder(this.hooksFor(record), dir, name), 'create the folder', name);
    this.emit({ workspace, segments, entry: entry.name, action: 'created' });
    return { ...entry, workspace, segments: [...segments] };
  }

  /**
   * Creates a new note in `segments` with a free name: `note.rnote`, or the
   * next free `note - N.rnote`. `content` defaults to empty. Returns the note's
   * entry, with its stamp, so the caller can start editing it.
   */
  async createNote(workspace: string, segments: string[] = [], options: { name?: string; content?: Uint8Array } = {}): Promise<FolderEntry> {
    const record = this.find(workspace);
    const dir = await this.dirAt(record, segments, false);
    const taken = new Set((await guard(() => listDir(dir, this.hooksFor(record)), 'list the folder')).map((entry) => entry.name.toLowerCase()));
    const preferred = options.name === undefined ? 'note' : checkName(options.name);
    const name = uniqueNoteName((candidate) => taken.has(candidate.toLowerCase()), preferred);
    const entry = await guard(
      () => writeNote(this.hooksFor(record), dir, name, options.content ?? new Uint8Array(0), { replace: false }),
      'create the note',
      name,
    );
    this.emit({ workspace, segments, entry: entry.name, action: 'created' });
    return { ...entry, workspace, segments: [...segments] };
  }

  /** Reads a note's bytes, with the stamp that a later write is checked against. */
  async readNote(ref: NoteRef): Promise<OpenNote> {
    const record = this.find(ref.workspace);
    const dir = await this.dirAt(record, ref.segments, false);
    const bytes = await guard(() => readNote(this.hooksFor(record), dir, ref.name), 'read the note', ref.name);
    const stamp = await statNote(dir, ref.name);
    return { ref: { ...ref, segments: [...ref.segments] }, bytes, stamp };
  }

  /**
   * The size and modified time of a note now, to see whether it changed since
   * it was read.
   */
  async stampNote(ref: NoteRef): Promise<NoteStamp> {
    const record = this.find(ref.workspace);
    const dir = await this.dirAt(record, ref.segments, false);
    return guard(() => statNote(dir, ref.name), 'read the note', ref.name);
  }

  /**
   * Writes a note. A note that exists is replaced only with `replace: true`
   * (the default is to refuse, so a creator and an editor can not overwrite
   * each other by accident). With `expect`, the write is refused with
   * `modified` when the note's size or modified time changed since it was read:
   * someone else changed it. The previous bytes stay in place until the new
   * ones are complete.
   */
  async writeNote(ref: NoteRef, bytes: Uint8Array | ArrayBuffer, options: SaveOptions & { replace?: boolean } = {}): Promise<FolderEntry> {
    const record = this.find(ref.workspace);
    const dir = await this.dirAt(record, ref.segments, false);
    const entry = await guard(
      () =>
        writeNote(this.hooksFor(record), dir, ref.name, bytesOf(bytes), {
          replace: options.replace !== false,
          expect: options.expect,
        }),
      'save the note',
      ref.name,
    );
    this.emit({ workspace: ref.workspace, segments: ref.segments, entry: entry.name, action: 'changed' });
    return { ...entry, workspace: ref.workspace, segments: [...ref.segments] };
  }

  /**
   * Renames a folder, note or other file in place. The new name must be free
   * ignoring case. A case-only change of an existing name is allowed.
   */
  async renameEntry(workspace: string, segments: string[], name: string, to: string): Promise<FolderEntry> {
    const record = this.find(workspace);
    const dir = await this.dirAt(record, segments, false);
    const entry = await guard(() => renameEntry(this.hooksFor(record), dir, name, to), 'rename the entry', name);
    this.emit({ workspace, segments, entry: entry.name, action: 'renamed' });
    return { ...entry, workspace, segments: [...segments] };
  }

  /** Duplicates a folder or a note in place: `note - 1.rnote`, as on the desktop. */
  async duplicateEntry(workspace: string, segments: string[], name: string): Promise<FolderEntry> {
    const record = this.find(workspace);
    const dir = await this.dirAt(record, segments, false);
    const entry = await guard(() => duplicateEntry(this.hooksFor(record), dir, name), 'duplicate the entry', name);
    this.emit({ workspace, segments, entry: entry.name, action: 'created' });
    return { ...entry, workspace, segments: [...segments] };
  }

  /**
   * Moves a folder, note or other file into another folder, which may be in
   * another workspace: `to` is `{ workspace, segments }`. A name that is taken
   * there gets a duplicate unrelated to the source (`note - 1.rnote`), or,
   * when `options.replace` is set and the destination is a file, replaces it.
   * Moving a folder inside itself is refused (`invalid-move`).
   */
  async moveEntry(
    from: { workspace: string; segments: string[]; name: string },
    to: { workspace: string; segments: string[] },
    options: { replace?: boolean } = {},
  ): Promise<FolderEntry> {
    const source = this.find(from.workspace);
    const target = this.find(to.workspace);
    const fromDir = await this.dirAt(source, from.segments, false);
    const toDir = await this.dirAt(target, to.segments, false);
    const entry = await guard(
      () =>
        moveEntry(this.hooksFor(source), fromDir, from.name, toDir, {
          replace: options.replace === true,
          fromPath: source.id === target.id ? from.segments : undefined,
          into: source.id === target.id ? to.segments : undefined,
        }),
      'move the entry',
      from.name,
    );
    this.emit({ workspace: from.workspace, segments: from.segments, entry: from.name, action: 'moved' });
    this.emit({ workspace: to.workspace, segments: to.segments, entry: entry.name, action: 'created' });
    return { ...entry, workspace: to.workspace, segments: [...to.segments] };
  }

  /** Copies a folder, note or other file into another folder or workspace under a free name. */
  async copyEntry(
    from: { workspace: string; segments: string[]; name: string },
    to: { workspace: string; segments: string[] },
  ): Promise<FolderEntry> {
    const source = this.find(from.workspace);
    const target = this.find(to.workspace);
    const fromDir = await this.dirAt(source, from.segments, false);
    const toDir = await this.dirAt(target, to.segments, false);
    const entry = await guard(() => copyEntryTo(this.hooksFor(source), fromDir, from.name, toDir), 'copy the entry', from.name);
    this.emit({ workspace: to.workspace, segments: to.segments, entry: entry.name, action: 'created' });
    return { ...entry, workspace: to.workspace, segments: [...to.segments] };
  }

  /**
   * Copies a note under a chosen name in a folder, replacing an existing file
   * of that name. Used for "save a copy" into a folder of the app.
   */
  async copyNoteAs(
    from: { workspace: string; segments: string[]; name: string },
    to: { workspace: string; segments: string[]; name: string },
    options: { replace?: boolean } = {},
  ): Promise<FolderEntry> {
    const source = this.find(from.workspace);
    const target = this.find(to.workspace);
    const fromDir = await this.dirAt(source, from.segments, false);
    const toDir = await this.dirAt(target, to.segments, false);
    const entry = await guard(
      () => copyEntryAs(this.hooksFor(source), fromDir, from.name, toDir, checkName(to.name), options.replace === true),
      'copy the note',
      from.name,
    );
    this.emit({ workspace: to.workspace, segments: to.segments, entry: entry.name, action: 'created' });
    return { ...entry, workspace: to.workspace, segments: [...to.segments] };
  }

  /** Deletes a folder, note or other file for good. This does not use the trash. */
  async deleteEntry(workspace: string, segments: string[], name: string): Promise<void> {
    const record = this.find(workspace);
    const dir = await this.dirAt(record, segments, false);
    await guard(() => this.hooksFor(record).remove(dir, name), 'delete the entry', name);
    this.emit({ workspace, segments, entry: name, action: 'deleted' });
  }

  /**
   * Moves an entry into the workspace's trash. A name already in the trash
   * gets a duplicate suffix; the entry keeps a record of the folder it came
   * from, so restoring puts it back there.
   */
  async trashEntry(workspace: string, segments: string[], name: string): Promise<TrashItem> {
    const record = this.find(workspace);
    const dir = await this.dirAt(record, segments, false);
    const trash = await this.trashOf(record, true);
    const hooks = this.hooksFor(record);
    const source = await findChild(dir, name);
    if (!source) throw wsError('file-not-found', `"${name}" no longer exists.`, name);
    const info = await describeHandle(source);
    const result = await guard(() => trashEntry(hooks, dir, name, segments, trash), 'move the entry to the trash', name);
    this.emit({ workspace, segments, entry: name, action: 'trashed' });
    return { ...info, name: result.name, workspace };
  }

  /** The trash of a workspace, newest first. */
  async listTrash(workspace: string): Promise<TrashItem[]> {
    const record = this.find(workspace);
    let trash: DirHandle;
    try {
      trash = await this.trashOf(record, false);
    } catch (error) {
      if (error instanceof WorkspaceError && error.code === 'folder-not-found') return [];
      throw error;
    }
    const items = await guard(() => listTrashTree(this.hooksFor(record), trash), 'list the trash');
    return items.map((item) => ({ ...item, workspace }));
  }

  /**
   * Puts a trashed entry back where it came from, creating missing folders. A
   * name that is taken there gets a duplicate suffix. Returns the entry.
   */
  async restoreFromTrash(workspace: string, name: string): Promise<FolderEntry> {
    const record = this.find(workspace);
    const root = await this.dirAt(record, [], false);
    const trash = await this.trashOf(record, true);
    const hooks = this.hooksFor(record);
    const restored = await guard(() => restoreTrashEntry(hooks, root, trash, name), 'restore the entry from the trash', name);
    const dir = await this.dirAt(record, restored.segments, false);
    const handle = await findChild(dir, restored.name);
    const entry = handle ? await describeHandle(handle) : { kind: 'other' as const, name: restored.name, modified: 0, size: 0 };
    this.emit({ workspace, segments: restored.segments, entry: restored.name, action: 'restored' });
    return { ...entry, workspace, segments: restored.segments };
  }

  /** Removes one entry from the trash for good. */
  async deleteFromTrash(workspace: string, name: string): Promise<void> {
    const record = this.find(workspace);
    const trash = await this.trashOf(record, true);
    await guard(() => deleteTrashEntry(this.hooksFor(record), trash, name), 'delete from the trash', name);
    this.emit({ workspace, segments: [], entry: name, action: 'deleted' });
  }

  /** Removes everything in a workspace's trash. */
  async emptyTrash(workspace: string): Promise<void> {
    const record = this.find(workspace);
    const trash = await this.trashOf(record, true);
    await guard(() => emptyTrashTree(this.hooksFor(record), trash), 'empty the trash');
    this.emit({ workspace, segments: [], action: 'trash-emptied' });
  }

  /**
   * The name a removed entry would get in the trash, for a message shown
   * before removing (`"note.rnote"` stays, or becomes `"note - 1.rnote"`).
   */
  async trashPreviewName(workspace: string, name: string): Promise<string> {
    const record = this.find(workspace);
    const trash = await this.trashOf(record, true);
    const names = new Set((await listTrashTree(this.hooksFor(record), trash)).map((item) => item.name.toLowerCase()));
    return trashName(name, (candidate) => names.has(candidate.toLowerCase()));
  }

  // -------------------------------------------------------------------------
  // Storage information
  // -------------------------------------------------------------------------

  /**
   * How much space the app uses and how much is available, and whether the
   * browser promised not to evict it.
   */
  async storageInfo(): Promise<StorageInfo> {
    const storage = typeof navigator !== 'undefined' ? navigator.storage : undefined;
    let usage = 0;
    let quota: number | null = null;
    if (storage?.estimate) {
      try {
        const estimate = await storage.estimate();
        usage = estimate.usage ?? 0;
        quota = estimate.quota ?? null;
      } catch {
        // Leave the estimate unknown.
      }
    }
    let persistent = false;
    if (storage?.persisted) {
      try {
        persistent = await storage.persisted();
      } catch {
        persistent = false;
      }
    }
    return { usage, quota, available: quota === null ? null : Math.max(0, quota - usage), persistent };
  }

  /**
   * Asks the browser to keep the app's storage permanently. Usually works
   * without a prompt only once the page has been bookmarked or installed; an
   * installed app gets it without asking.
   */
  async requestPersistence(): Promise<boolean> {
    const storage = typeof navigator !== 'undefined' ? navigator.storage : undefined;
    if (!storage?.persist) return false;
    try {
      return await storage.persist();
    } catch {
      return false;
    }
  }

  // -------------------------------------------------------------------------
  // Storage layout helpers
  // -------------------------------------------------------------------------

  /** The directory of one workspace, for tests and diagnostics. */
  async workspaceDirectory(workspace: string, create = false): Promise<DirHandle> {
    return this.dirAt(this.find(workspace), [], create);
  }
}

/**
 * The browser's storage: private workspaces in OPFS and real folders through
 * the File System Access API.
 */
export class BrowserBackend implements Backend {
  readonly kind = 'browser';
  private readonly opfs: StoreHooks;
  private readonly customRoot: DirHandle | null;

  constructor(options: { privateRoot?: DirHandle | null } = {}) {
    this.opfs = opfsHooks(MAX_FILE_BYTES);
    this.customRoot = options.privateRoot ?? null;
  }

  get privateHooks(): StoreHooks {
    return this.opfs;
  }

  private async privateRoot(): Promise<DirHandle> {
    if (this.customRoot) return this.customRoot;
    return privateRoot();
  }

  async ensureWorkspace(record: { id: string; kind: WorkspaceKind }): Promise<void> {
    if (record.kind !== 'private') return;
    const root = await this.privateRoot();
    await root.getDirectoryHandle(record.id, { create: true });
  }

  async deleteWorkspace(record: { id: string; kind: WorkspaceKind }): Promise<void> {
    if (record.kind !== 'private') return;
    if (this.customRoot) {
      await this.customRoot.removeEntry(record.id, { recursive: true });
      return;
    }
    await removeWorkspaceDirectory(record.id);
  }

  async dirAt(record: { id: string; kind: WorkspaceKind; name: string; handle?: FileSystemDirectoryHandle }, segments: string[], create: boolean): Promise<DirHandle> {
    let current = await this.root(record, create);
    for (const segment of segments) {
      try {
        current = await current.getDirectoryHandle(segment, { create });
      } catch (error) {
        if (typeof error === 'object' && error !== null && (error as { name?: string }).name === 'NotFoundError') {
          throw wsError('folder-not-found', `The folder "${segment}" is no longer there.`, segment);
        }
        throw error;
      }
    }
    return current;
  }

  async trashDir(record: { id: string; kind: WorkspaceKind; name: string; handle?: FileSystemDirectoryHandle }, create: boolean): Promise<DirHandle> {
    const root = await this.root(record, create);
    if (create) return ensureRoot(root, [TRASH]);
    try {
      return await root.getDirectoryHandle(TRASH, { create: false });
    } catch (error) {
      if (typeof error === 'object' && error !== null && (error as { name?: string }).name === 'NotFoundError') {
        throw wsError('folder-not-found', 'The workspace has no trash.');
      }
      throw error;
    }
  }

  /**
   * The root of a workspace. A private workspace without its directory gets a
   * new one when `create` is set. A real folder needs its permission, which
   * the browser can take away when it restarts: without it the error is
   * `needs-permission`, and the interface can ask for it from a click.
   */
  private async root(record: { id: string; kind: WorkspaceKind; name: string; handle?: FileSystemDirectoryHandle }, create: boolean): Promise<DirHandle> {
    if (record.kind === 'private') {
      const root = await this.privateRoot();
      if (!create) {
        try {
          return await root.getDirectoryHandle(record.id, { create: false });
        } catch (error) {
          if (typeof error === 'object' && error !== null && (error as { name?: string }).name === 'NotFoundError') {
            throw wsError('workspace-not-found', 'The workspace no longer exists.');
          }
          throw error;
        }
      }
      return root.getDirectoryHandle(record.id, { create: true });
    }
    if (!record.handle) {
      throw wsError('needs-permission', `The folder of the workspace "${record.name}" is no longer available. Pick the folder again.`);
    }
    const permission = await queryPermission(record.handle);
    if (permission !== 'granted') {
      throw wsError('needs-permission', `The app needs permission to use the folder of "${record.name}".`);
    }
    return wrapDir(record.handle);
  }
}

export { MemoryBackend };

/** Runs a store operation and turns any failure into a WorkspaceError. */
async function guard<T>(work: () => Promise<T>, whileDoing: string, subject?: string): Promise<T> {
  try {
    return await work();
  } catch (error) {
    throw translate(error, whileDoing, subject);
  }
}

/** The name of the chosen folder; some browsers do not give a handle's name. */
function folderName(handle: FileSystemDirectoryHandle): string {
  return handle.name || 'Folder';
}

/** True when the browser has the permission methods at all. */
function permissionQueryable(handle: FileSystemDirectoryHandle): boolean {
  return typeof (handle as { queryPermission?: unknown }).queryPermission === 'function';
}

async function queryPermission(handle: FileSystemDirectoryHandle): Promise<PermissionState> {
  if (!permissionQueryable(handle)) return 'granted';
  try {
    return await (handle as unknown as { queryPermission(descriptor: { mode: 'readwrite' }): Promise<PermissionState> }).queryPermission({ mode: 'readwrite' });
  } catch {
    return 'denied';
  }
}

async function requestPermission(handle: FileSystemDirectoryHandle): Promise<PermissionState> {
  if (!permissionQueryable(handle)) return 'granted';
  try {
    return await (handle as unknown as { requestPermission(descriptor: { mode: 'readwrite' }): Promise<PermissionState> }).requestPermission({ mode: 'readwrite' });
  } catch (error) {
    if (typeof error === 'object' && error !== null && (error as { name?: string }).name === 'AbortError') return queryPermission(handle);
    throw error;
  }
}

function defaultMeta(): MetaStorage | null {
  if (typeof indexedDB === 'undefined') return null;
  return new IndexedDbMeta(indexedDB);
}

function defaultChannel(): BroadcastChannel | null {
  if (typeof BroadcastChannel === 'undefined') return null;
  return new BroadcastChannel(BROADCAST_CHANNEL);
}
