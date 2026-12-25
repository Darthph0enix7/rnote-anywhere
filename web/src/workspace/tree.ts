// The tree operations every storage backend shares.
//
// A backend supplies only the primitive operations on its file system handles:
// children, read, remove, mkdir, and asking for a store. Everything higher
// (rename, duplicate, move, copy, trash, restore) is written here once in terms
// of those primitives, so the private browser storage and a real folder on the
// computer behave the same and fail the same way.
//
// The rules the primitives keep, which the tree relies on:
//
//  - A write never leaves a half-written file under a real name. New bytes go
//    to a temporary file under a name starting with `.rnote-tmp-`; the target
//    file's bytes are overwritten only when the temporary is complete.
//  - `store(fromDir, fromName, toDir, to, replace)` makes the entry at `to`
//    hold the content of `fromName` and returns its handle. With `replace`, the
//    earlier bytes at `to` stay readable until the new content is complete. A
//    name that is taken throws `name-taken` unless `replace` is set.
//  - `move(fromDir, fromName, toDir, to, replace)` moves or renames an entry
//    where the storage can do it natively, and may be the same as `store`
//    followed by a removal of the source; it must never lose the entry.
//  - Folders are real directories; `move` and `store` copy folders recursively.
//
// Temporary files and the trash records are hidden entries: names starting
// with `.rnote`, never listed in a folder and never copied.

export type EntryKind = 'folder' | 'note' | 'other';

/** One entry of a folder with the metadata the interface shows. */
export interface EntryInfo {
  kind: EntryKind;
  name: string;
  /** Milliseconds since 1970. 0 for folders, whose time no browser exposes. */
  modified: number;
  /** Bytes; 0 for folders. */
  size: number;
}

/** Identifies a note: the workspace it is in, its folder and its file name. */
export interface NoteRef {
  workspace: string;
  /** Folder names from the workspace root, innermost last. `[]` is the root. */
  segments: string[];
  name: string;
}

export function sameRef(a: NoteRef, b: NoteRef): boolean {
  return (
    a.workspace === b.workspace &&
    a.name === b.name &&
    a.segments.length === b.segments.length &&
    a.segments.every((segment, i) => segment === b.segments[i])
  );
}

/** The size and modified time of a note, kept from when it was read or written. */
export interface NoteStamp {
  size: number;
  modified: number;
}

export function sameStamp(a: NoteStamp, b: NoteStamp): boolean {
  return a.size === b.size && a.modified === b.modified;
}

// ---------------------------------------------------------------------------
// Handles: one small interface the browser's handles and the test fake both
// satisfy, so the tree and the backends run the same code in both.
// ---------------------------------------------------------------------------

export interface WritableLike {
  write(data: Uint8Array): Promise<void>;
  close(): Promise<void>;
  abort(): Promise<void>;
}

export interface FileLike {
  size: number;
  lastModified: number;
  arrayBuffer(): Promise<ArrayBuffer>;
}

export interface FileHandle {
  kind: 'file';
  name: string;
  getFile(): Promise<FileLike>;
  createWritable(): Promise<WritableLike>;
  /** The browser's in-place rename, when it has one. */
  move?(name: string): Promise<void>;
  /** The browser's identity check; the fake compares its nodes instead. */
  isSameEntry?(other: Handle): Promise<boolean>;
  /** The browser handle this wraps, when it is a wrapper. */
  _raw?: FileSystemHandle;
}

export interface DirHandle {
  kind: 'directory';
  name: string;
  getDirectoryHandle(name: string, options?: { create?: boolean }): Promise<DirHandle>;
  getFileHandle(name: string, options?: { create?: boolean }): Promise<FileHandle>;
  removeEntry(name: string, options?: { recursive?: boolean }): Promise<void>;
  children(): Promise<Handle[]>;
  /** Whether the other folder is this one or lies somewhere inside it. */
  contains(other: DirHandle): Promise<boolean>;
  /** The browser's in-place rename, when it has one. */
  move?(name: string): Promise<void>;
  /** The browser's identity check; the fake compares its nodes instead. */
  isSameEntry?(other: Handle): Promise<boolean>;
  /** The browser handle this wraps, when it is a wrapper. */
  _raw?: FileSystemHandle;
}

export type Handle = DirHandle | FileHandle;

/** Name an entry takes while it is being written; never shown. */
export function tempName(): string {
  return `.rnote-tmp-${crypto.randomUUID()}`;
}

/** The suffix of the file that records where a trashed entry came from. */
export const ORIGIN_SUFFIX = '.origin.json';

/** True for names the tree treats as its own bookkeeping: hidden, never shown. */
export function isInternal(name: string): boolean {
  return name.startsWith('.') || name.endsWith(ORIGIN_SUFFIX);
}

/**
 * Names the app keeps for its own files and folders. A user entry may not
 * take them: a notebook called like the trash would be confused with it.
 * Other names starting with a dot are allowed, as on the desktop, where the
 * browser hides them the same way.
 */
export function isReservedName(name: string): boolean {
  return name === TRASH_SEGMENT || name.startsWith('.rnote-tmp-') || name.startsWith('.rnote-trash-');
}

export function isDir(handle: Handle): handle is DirHandle {
  return handle.kind === 'directory';
}

export function isFile(handle: Handle): handle is FileHandle {
  return handle.kind === 'file';
}

export async function children(dir: DirHandle): Promise<Handle[]> {
  return dir.children();
}

/** A browser directory handle, seen through the interface the tree uses. */
export function wrapDir(handle: FileSystemDirectoryHandle): DirHandle {
  const movable = handle as FileSystemDirectoryHandle & { move?(name: string): Promise<void> };
  return {
    ...((typeof movable.move === 'function' ? { move: (name: string) => movable.move!(name) } : {}) as Partial<Pick<DirHandle, 'move'>>),
    _raw: handle,
    kind: 'directory',
    name: handle.name,
    getDirectoryHandle: (name, options) => handle.getDirectoryHandle(name, options).then(wrapDir),
    getFileHandle: (name, options) => handle.getFileHandle(name, options).then(wrapFile),
    removeEntry: async (name, options) => {
      await handle.removeEntry(name, options);
    },
    children: async () => {
      // A directory handle iterates `[name, handle]` pairs (its `.values()`
      // yields handles alone). Take both shapes so a browser that differs does
      // not break the listing.
      const out: Handle[] = [];
      for await (const item of handle as unknown as AsyncIterable<FileSystemHandle | [string, FileSystemHandle]>) {
        const child = Array.isArray(item) ? item[1] : item;
        out.push(child.kind === 'directory' ? wrapDir(child as FileSystemDirectoryHandle) : wrapFile(child as FileSystemFileHandle));
      }
      return out;
    },
    contains: async (other) => (await handle.resolve(unwrap(other))) !== null,
    isSameEntry: (other) => handle.isSameEntry(unwrap(other)),
  };
}

/** The browser handle behind a wrapped handle, for the browser's own checks. */
function unwrap(handle: Handle): FileSystemHandle {
  return (handle as { _raw?: FileSystemHandle })._raw ?? (handle as unknown as FileSystemHandle);
}

/** A browser file handle, seen through the interface the tree uses. */
export function wrapFile(handle: FileSystemFileHandle): FileHandle {
  const movable = handle as FileSystemFileHandle & { move?(name: string): Promise<void> };
  return {
    ...((typeof movable.move === 'function' ? { move: (name: string) => movable.move!(name) } : {}) as Partial<Pick<FileHandle, 'move'>>),
    _raw: handle,
    kind: 'file',
    name: handle.name,
    getFile: () => handle.getFile(),
    isSameEntry: (other) => handle.isSameEntry(unwrap(other)),
    createWritable: async () => {
      const writable = await handle.createWritable();
      return {
        write: (data) => writable.write(data as unknown as FileSystemWriteChunkType),
        close: () => writable.close(),
        abort: () => writable.abort(),
      };
    },
  };
}

/** True when the browser's file handles can be renamed in place. */
export function supportsMove(): boolean {
  return typeof FileSystemHandle !== 'undefined' && typeof (FileSystemHandle.prototype as { move?: unknown }).move === 'function';
}

// ---------------------------------------------------------------------------
// Errors: the tree raises plain tagged errors; the backends turn them into
// WorkspaceError. This module stays free of the error class.
// ---------------------------------------------------------------------------

export interface TaggedError extends Error {
  code: string;
}

export function tagged(code: string, message: string): TaggedError {
  return Object.assign(new Error(message), { code });
}

/** True for the browser's "no such entry" error, also across realms. */
export function isNotFound(error: unknown): boolean {
  return typeof error === 'object' && error !== null && (error as { name?: string }).name === 'NotFoundError';
}

// ---------------------------------------------------------------------------
// The primitives a backend implements
// ---------------------------------------------------------------------------

export interface StoreHooks {
  /**
   * The visible entries of a directory. Backends leave out their hidden
   * bookkeeping here; the tree sorts and filters what it gets.
   */
  list?(dir: DirHandle): Promise<EntryInfo[]>;
  /**
   * Makes `toDir/to` hold the content of `fromDir/fromName` and returns its
   * handle. For a file this is a copy; for a folder, a recursive copy. A name
   * that is taken throws `name-taken` unless `replace` is set and the
   * destination is a file. The source stays; the caller removes it for a move.
   * `source` is the handle already found under `fromName`, so a backend does
   * not have to look the name up again; without it the backend finds it.
   */
  store(fromDir: DirHandle, fromName: string, toDir: DirHandle, to: string, replace: boolean, source?: Handle): Promise<Handle>;
  /** Moves or renames `fromDir/fromName` to `toDir/to` in place where the storage can. */
  move(fromDir: DirHandle, fromName: string, toDir: DirHandle, to: string, replace: boolean): Promise<Handle>;
  /** Reads a file in full; throws `too-big` for a file larger than the limit. */
  read(file: FileHandle): Promise<Uint8Array>;
  /** Removes an entry; a folder goes recursively. */
  remove(dir: DirHandle, name: string): Promise<void>;
  /** Makes a new directory; an existing one throws `name-taken`. */
  mkdir(dir: DirHandle, name: string): Promise<DirHandle>;
}

// ---------------------------------------------------------------------------
// Reading a folder
// ---------------------------------------------------------------------------

/**
 * Lists the visible entries of a folder, sorted. `hooks` lets a backend say
 * which hidden files to leave out; without it every `.` name is hidden.
 */
export async function listDir(dir: DirHandle, hooks?: StoreHooks): Promise<EntryInfo[]> {
  if (hooks?.list) return sortEntries(await hooks.list(dir));
  const out: EntryInfo[] = [];
  for (const child of await children(dir)) {
    if (isInternal(child.name)) continue;
    if (isDir(child)) {
      out.push({ kind: 'folder', name: child.name, modified: 0, size: 0 });
    } else {
      try {
        const file = await child.getFile();
        out.push({ kind: noteKind(child.name), name: child.name, modified: file.lastModified, size: file.size });
      } catch {
        // The file vanished between listing and reading; leave it out.
      }
    }
  }
  return sortEntries(out);
}

export function noteKind(name: string): EntryKind {
  return name.toLowerCase().endsWith('.rnote') ? 'note' : 'other';
}

const kindOrder: Record<EntryKind, number> = { folder: 0, note: 1, other: 2 };

export function sortEntries(entries: EntryInfo[]): EntryInfo[] {
  return entries.sort((a, b) => {
    if (a.kind !== b.kind) return kindOrder[a.kind] - kindOrder[b.kind];
    const order = naturalCompare(a.name, b.name);
    if (order !== 0) return order;
    return a.name < b.name ? -1 : a.name > b.name ? 1 : 0;
  });
}

/**
 * Natural order: runs of digits compare by their value, so "note 2" comes
 * before "note 10". Rnote's desktop browser sorts with `numeric_sort`, which
 * does the same. Text compares ignoring case first, then by code points, so
 * the order is the same on every machine.
 */
export function naturalCompare(a: string, b: string): number {
  const left = tokenize(a);
  const right = tokenize(b);
  for (let i = 0; i < Math.min(left.length, right.length); i++) {
    const x = left[i]!;
    const y = right[i]!;
    if (typeof x === 'number' && typeof y === 'number') {
      if (x !== y) return x < y ? -1 : 1;
      continue;
    }
    if (typeof x === 'number') return -1;
    if (typeof y === 'number') return 1;
    const order = compareText(x, y);
    if (order !== 0) return order;
  }
  if (left.length !== right.length) return left.length < right.length ? -1 : 1;
  return a === b ? 0 : a < b ? -1 : 1;
}

function tokenize(value: string): (string | number)[] {
  const parts: (string | number)[] = [];
  let last = 0;
  for (const match of value.matchAll(/\d+/g)) {
    if (match.index > last) parts.push(value.slice(last, match.index));
    const digits = match[0];
    // Very long digit runs compare as text so they never lose precision.
    parts.push(digits.length > 15 ? digits : Number(digits));
    last = match.index + digits.length;
  }
  if (last < value.length) parts.push(value.slice(last));
  return parts;
}

function compareText(a: string, b: string): number {
  if (a === b) return 0;
  const lower = a.toLowerCase();
  const other = b.toLowerCase();
  if (lower !== other) {
    if (lower < other) return -1;
    if (lower > other) return 1;
  }
  return a < b ? -1 : a > b ? 1 : 0;
}

// ---------------------------------------------------------------------------
// Names
// ---------------------------------------------------------------------------

const WINDOWS_RESERVED = new Set([
  'con', 'prn', 'aux', 'nul',
  'com1', 'com2', 'com3', 'com4', 'com5', 'com6', 'com7', 'com8', 'com9',
  'lpt1', 'lpt2', 'lpt3', 'lpt4', 'lpt5', 'lpt6', 'lpt7', 'lpt8', 'lpt9',
]);

/**
 * Checks a name. Throws `invalid-name` or `reserved-name`. The rules are the
 * strictest of the file systems the app writes to, so a valid name is valid
 * everywhere: no empty names, no leading or trailing space, no control
 * characters, no path separators or the Windows-only reserved characters, not
 * "." or "..", no trailing dot, not a Windows device name, 160 characters at
 * most and 255 bytes in UTF-8.
 */
export function checkName(name: string): string {
  if (typeof name !== 'string' || name.length === 0) throw tagged('invalid-name', 'A name is required.');
  if (name.trim() !== name) throw tagged('invalid-name', 'A name can not start or end with a space.');
  // eslint-disable-next-line no-control-regex
  if (/[\u0000-\u001f\u007f]/.test(name)) throw tagged('invalid-name', 'A name can not contain control characters.');
  if (/[/\\:*?"<>|]/.test(name)) throw tagged('invalid-name', 'A name can not contain any of / \\ : * ? " < > |.');
  if (name === '.' || name === '..') throw tagged('invalid-name', 'The names "." and ".." can not be used.');
  if (/[.]$/.test(name)) throw tagged('invalid-name', 'A name can not end with a dot.');
  if (name.length > 160) throw tagged('invalid-name', 'A name can have at most 160 characters.');
  if (new TextEncoder().encode(name).length > 255) throw tagged('invalid-name', 'A name is too long for the file system.');
  if (WINDOWS_RESERVED.has(name.split('.')[0]!.toLowerCase())) {
    throw tagged('reserved-name', `"${name}" is a name Windows reserves and can not be used.`);
  }
  if (isReservedName(name)) {
    throw tagged('reserved-name', `"${name}" is a name the app keeps for its own files.`);
  }
  return name;
}

/** True when two names would be the same entry on a file system ignoring case. */
export function sameName(a: string, b: string): boolean {
  return a.toLowerCase() === b.toLowerCase();
}

export const NOTE_EXTENSION = '.rnote';
/** The hidden folder a workspace's trash lives in. Never listed, never a notebook name. */
export const TRASH_SEGMENT = '.trash';


/** The part of a name before the last dot, and the dot with the rest. */
export function splitExtension(name: string): { stem: string; extension: string } {
  const dot = name.lastIndexOf('.');
  if (dot <= 0) return { stem: name, extension: '' };
  return { stem: name.slice(0, dot), extension: name.slice(dot) };
}

/** A note name with exactly one `.rnote` at the end. */
export function withNoteExtension(name: string): string {
  return name.toLowerCase().endsWith(NOTE_EXTENSION) ? name : name + NOTE_EXTENSION;
}

/** Whether a file that is not a note can be imported. */
export function isImportable(name: string): boolean {
  return /\.(pdf|xopp|svg|png|jpe?g|txt)$/i.test(name);
}

/**
 * The name an entry gets when the user renames it. A forgotten extension is added again, because a
 * note without it would vanish from the notebook.
 */
export function renamedTo(entry: { kind: 'folder' | 'note' | 'other'; name: string }, typed: string): string {
  if (entry.kind === 'folder') return typed;
  if (entry.kind === 'note') return withNoteExtension(typed);
  const known = isImportable(typed);
  const { extension } = splitExtension(entry.name);
  return known || typed.toLowerCase().endsWith(extension.toLowerCase()) ? typed : typed + extension;
}

/**
 * The name a duplicate gets: `note.rnote` becomes `note - 1.rnote`, then
 * `note - 2.rnote`. Desktop Rnote uses `" - N"` too. A duplicate suffix the
 * source already has is replaced, so duplicating `note - 1.rnote` gives
 * `note - 2.rnote`.
 */
export function duplicateName(name: string, taken: (candidate: string) => boolean): string {
  const { stem, extension } = splitExtension(name);
  const base = stem.replace(/\s-\s\d+$/, '');
  // A plain name first gets " - 1" before anything, but when the source is
  // already a duplicate, the next free number after it is used, so copying
  // "note - 1.rnote" gives "note - 2.rnote" and never reuses "note - 1".
  const m = /^(.*)\s-\s(\d+)$/.exec(stem);
  let start = 1;
  if (m && m[1] === base) start = Number(m[2]) + 1;
  for (let i = start; i < 1_000_000; i++) {
    const candidate = `${base} - ${i}${extension}`;
    if (!taken(candidate)) return candidate;
  }
  throw tagged('name-taken', `Could not find a free name for "${name}".`);
}

/**
 * A free note name for a new note: `note.rnote`, then `note - 1.rnote`,
 * `note - 2.rnote`. `taken` is asked about names ignoring case.
 */
export function uniqueNoteName(taken: (candidate: string) => boolean, preferred = 'note'): string {
  const base = checkName(withNoteExtension(preferred));
  if (!taken(base)) return base;
  const { stem, extension } = splitExtension(base);
  for (let i = 1; i < 1_000_000; i++) {
    const candidate = `${stem} - ${i}${extension}`;
    if (!taken(candidate)) return candidate;
  }
  throw tagged('name-taken', 'Could not find a free name for a new note.');
}

/**
 * The name a removed entry gets in the trash: its own when free there,
 * otherwise the next duplicate name.
 */
export function trashName(name: string, taken: (candidate: string) => boolean): string {
  return taken(name) ? duplicateName(name, taken) : name;
}

// ---------------------------------------------------------------------------
// Finding entries and folders
// ---------------------------------------------------------------------------

/** The child called `name`, exact case, or null. */
export async function findChild(dir: DirHandle, name: string): Promise<Handle | null> {
  for (const child of await children(dir)) if (child.name === name) return child;
  return null;
}

/** The child called `name` ignoring case, or null. */
export async function findChildInsensitive(dir: DirHandle, name: string): Promise<Handle | null> {
  const lower = name.toLowerCase();
  for (const child of await children(dir)) if (child.name.toLowerCase() === lower) return child;
  return null;
}

/** The subfolder called `name`; throws `folder-not-found` when it is not there. */
export async function openSubdir(dir: DirHandle, name: string): Promise<DirHandle> {
  try {
    return await dir.getDirectoryHandle(name);
  } catch (error) {
    if (isNotFound(error)) throw tagged('folder-not-found', `The folder "${name}" is no longer there.`);
    throw error;
  }
}

/** Follows `segments` from `dir`; throws `folder-not-found` naming the missing part. */
export async function resolve(dir: DirHandle, segments: string[]): Promise<DirHandle> {
  let current = dir;
  const walked: string[] = [];
  for (const segment of segments) {
    current = await openSubdir(current, segment);
    walked.push(segment);
  }
  return current;
}

// ---------------------------------------------------------------------------
// Notes
// ---------------------------------------------------------------------------

/** Reads a folder's children as a set of lower-case names, ignoring hidden entries. */
export async function nameSet(dir: DirHandle): Promise<Set<string>> {
  const set = new Set<string>();
  for (const child of await children(dir)) {
    if (isInternal(child.name)) continue;
    set.add(child.name.toLowerCase());
  }
  return set;
}

/**
 * Writes a note. The bytes go to a temporary file first and replace the note
 * only when complete. `options.replace` must be true to replace an existing
 * note, and `options.expect`, when given, refuses the write if the note's size
 * or modified time changed since it was read: someone else changed it.
 * Returns the new stamp and entry.
 */
export async function writeNote(
  hooks: StoreHooks,
  dir: DirHandle,
  name: string,
  bytes: Uint8Array | ArrayBuffer,
  options: { replace: boolean; expect?: NoteStamp },
): Promise<EntryInfo> {
  checkName(name);
  const existing = await findChild(dir, name);
  if (existing && isDir(existing)) throw tagged('conflict', `"${name}" is a folder, so a note can not have that name.`);
  if (existing && !options.replace) throw tagged('name-taken', `"${name}" is already there.`);
  if (existing && options.expect) {
    const file = await (existing as FileHandle).getFile();
    if (file.size !== options.expect.size || file.lastModified !== options.expect.modified) {
      throw tagged('modified', `"${name}" was changed by someone else since it was read.`);
    }
  }
  // The temporary file is a new name; a crash at any point up to here leaves
  // the note as it was. The replacement itself happens inside the backend,
  // which keeps the old bytes until the new ones are complete.
  const temporary = tempName();
  const tempHandle = await writeFresh(dir, temporary, bytes);
  try {
    await hooks.store(dir, temporary, dir, name, existing !== null, tempHandle);
  } finally {
    // The store copied the temporary's bytes (or failed before doing so);
    // either way the temporary file is not needed any more.
    await hooks.remove(dir, temporary).catch(() => undefined);
  }
  const written = await findChild(dir, name);
  if (!written || isDir(written)) throw tagged('unknown', `Could not write "${name}".`);
  const file = await written.getFile();
  return { kind: noteKind(name), name, modified: file.lastModified, size: file.size };
}

/** Writes bytes to a new file, failing if the name is taken. Returns its handle. */
async function writeFresh(dir: DirHandle, name: string, bytes: Uint8Array | ArrayBuffer): Promise<FileHandle> {
  const handle = await dir.getFileHandle(name, { create: true });
  let writable: WritableLike | undefined;
  try {
    writable = await handle.createWritable();
    await writable.write(bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes));
    await writable.close();
  } catch (error) {
    await writable?.abort().catch(() => undefined);
    // The file exists since getFileHandle, so an empty one would stay behind
    await dir.removeEntry(name).catch(() => undefined);
    throw error;
  }
  return handle;
}

/** Reads a note's bytes in full. */
export async function readNote(hooks: StoreHooks, dir: DirHandle, name: string): Promise<Uint8Array> {
  const child = await findChild(dir, name);
  if (!child || isDir(child)) throw tagged('file-not-found', `"${name}" is no longer there.`);
  return hooks.read(child);
}

/** The size and modified time of a note, for checking later that nobody changed it. */
export async function statNote(dir: DirHandle, name: string): Promise<NoteStamp> {
  const child = await findChild(dir, name);
  if (!child || isDir(child)) throw tagged('file-not-found', `"${name}" is no longer there.`);
  const file = await child.getFile();
  return { size: file.size, modified: file.lastModified };
}

/** An entry's public description. */
export async function describeHandle(handle: Handle): Promise<EntryInfo> {
  if (isDir(handle)) return { kind: 'folder', name: handle.name, modified: 0, size: 0 };
  const file = await handle.getFile();
  return { kind: noteKind(handle.name), name: handle.name, modified: file.lastModified, size: file.size };
}

// ---------------------------------------------------------------------------
// Folders, renames, duplicates, copies, moves
// ---------------------------------------------------------------------------

/** Creates a folder, refusing a name that is taken ignoring case. */
export async function makeFolder(hooks: StoreHooks, dir: DirHandle, name: string): Promise<EntryInfo> {
  checkName(name);
  if (await findChildInsensitive(dir, name)) throw tagged('name-taken', `"${name}" is already there.`);
  const created = await hooks.mkdir(dir, name);
  return { kind: 'folder', name: created.name, modified: 0, size: 0 };
}

/**
 * Renames a folder or a note within its folder. A name that is taken ignoring
 * case is refused. On a file system that ignores case, changing only the case
 * of a name is allowed.
 */
export async function renameEntry(hooks: StoreHooks, dir: DirHandle, name: string, to: string): Promise<EntryInfo> {
  checkName(to);
  const source = await findChild(dir, name);
  if (!source) throw tagged('file-not-found', `"${name}" no longer exists.`);
  const clash = await findChildInsensitive(dir, to);
  if (clash && !sameName(clash.name, name)) {
    throw tagged('name-taken', `"${to}" is already there.`);
  }
  if (clash && clash.name === name && name === to) return describeHandle(source);
  if (clash && sameName(clash.name, name) && clash.name !== name) {
    // Case-only rename: the entry is the same one. Rename in place where the
    // browser can; otherwise a temporary name is needed because a copy to a
    // name the file system considers taken would be refused.
    const temporary = await freeNameFor(dir, `${name}.rnote-tmp-rename`);
    await hooks.move(dir, name, dir, temporary, false);
    try {
      await hooks.move(dir, temporary, dir, to, false);
    } catch (error) {
      await hooks.move(dir, temporary, dir, name, false).catch(() => undefined);
      throw error;
    }
    return describeHandle((await findChild(dir, to))!);
  }
  await hooks.move(dir, name, dir, to, false);
  const result = await findChild(dir, to);
  if (!result) throw tagged('unknown', `Could not rename "${name}".`);
  return describeHandle(result);
}

/** Duplicates an entry in place under its duplicate name. */
export async function duplicateEntry(hooks: StoreHooks, dir: DirHandle, name: string): Promise<EntryInfo> {
  const source = await findChild(dir, name);
  if (!source) throw tagged('file-not-found', `"${name}" no longer exists.`);
  const taken = await nameSet(dir);
  const target = duplicateName(name, (candidate) => taken.has(candidate.toLowerCase()));
  const result = await hooks.store(dir, name, dir, target, false);
  return describeHandle(result);
}

/** The name a copy or move into `dir` gets: its own when free, else a duplicate name. */
export async function freeNameFor(dir: DirHandle, name: string): Promise<string> {
  const taken = await nameSet(dir);
  if (!taken.has(name.toLowerCase())) return name;
  return duplicateName(name, (candidate) => taken.has(candidate.toLowerCase()));
}

/** True when two folder handles are the same folder. */
async function sameDir(a: DirHandle, b: DirHandle): Promise<boolean> {
  return sameEntry(a, b);
}

/** True when two handles refer to the same entry, by the browser's own check or object identity. */
async function sameEntry(a: Handle, b: Handle): Promise<boolean> {
  if (a === b) return true;
  if (a.kind === 'directory' && typeof a.isSameEntry === 'function') {
    try {
      return await a.isSameEntry(b);
    } catch {
      return false;
    }
  }
  return false;
}

/**
 * Refuses to put a folder inside itself. Copying would never end, and moving would delete the copy
 * together with the original. Asks the storage instead of comparing paths, because one workspace
 * can be a folder inside of another one.
 */
async function refuseInsideItself(source: Handle, toDir: DirHandle): Promise<void> {
  if (isDir(source) && (await source.contains(toDir))) {
    throw tagged('invalid-move', `"${source.name}" can not be put inside itself.`);
  }
}

/**
 * Moves an entry into another folder, possibly in another storage, under a
 * free name. Moving a folder into itself throws `invalid-move`. `fromPath` and
 * `into` are the folders' places from their workspace roots, when the caller
 * knows them, to recognize a folder moved inside itself.
 */
export async function moveEntry(
  hooks: StoreHooks,
  fromDir: DirHandle,
  name: string,
  toDir: DirHandle,
  options: { replace?: boolean; fromPath?: string[]; into?: string[] } = {},
): Promise<EntryInfo> {
  const source = await findChild(fromDir, name);
  if (!source) throw tagged('file-not-found', `"${name}" no longer exists.`);
  if (isDir(source) && options.fromPath && options.into) {
    const from = options.fromPath;
    const into = options.into;
    if (into.length >= from.length + 1 && into[from.length] === name && from.every((segment, i) => into[i] === segment)) {
      throw tagged('invalid-move', `"${name}" can not be moved inside itself.`);
    }
  }
  await refuseInsideItself(source, toDir);
  const existing = await findChild(toDir, name);
  if (existing && isDir(existing) && isDir(source)) throw tagged('name-taken', `"${toDir.name}" already has a folder "${name}".`);
  // The same folder and the same name: nothing to do.
  if ((await sameDir(fromDir, toDir)) && existing && existing.name === name && (await sameEntry(source, existing))) {
    return describeHandle(source);
  }
  if (options.replace) {
    // Replace: the destination name is kept. A file replaces a file; a folder
    // is never merged into another folder by a move.
    if (existing && isDir(existing) && isFile(source)) throw tagged('name-taken', `"${name}" is a folder.`);
    if (existing && isFile(existing) && isDir(source)) {
      // A folder replaces a file under that name only when the storage can
      // remove the file first; not worth it: refuse and let the user choose.
      throw tagged('name-taken', `"${name}" is a file.`);
    }
    const moved = await hooks.move(fromDir, name, toDir, name, existing !== null && isFile(existing));
    return describeHandle(moved);
  }
  const chosen = await freeNameFor(toDir, name);
  const moved = await hooks.move(fromDir, name, toDir, chosen, false);
  return describeHandle(moved);
}

/**
 * Copies an entry into another folder (possibly another storage) under a
 * free name. The source stays.
 */
export async function copyEntryTo(
  hooks: StoreHooks,
  fromDir: DirHandle,
  name: string,
  toDir: DirHandle,
): Promise<EntryInfo> {
  const source = await findChild(fromDir, name);
  if (!source) throw tagged('file-not-found', `"${name}" no longer exists.`);
  await refuseInsideItself(source, toDir);
  const chosen = await freeNameFor(toDir, name);
  const copied = await hooks.store(fromDir, name, toDir, chosen, false);
  return describeHandle(copied);
}

/**
 * Copies an entry onto a fixed name in another folder, replacing a file of
 * that name when `replace` is set. Used by "save a copy here" and by restores.
 */
export async function copyEntryAs(
  hooks: StoreHooks,
  fromDir: DirHandle,
  name: string,
  toDir: DirHandle,
  to: string,
  replace: boolean,
): Promise<EntryInfo> {
  const copied = await hooks.store(fromDir, name, toDir, to, replace);
  return describeHandle(copied);
}

// ---------------------------------------------------------------------------
// The trash
// ---------------------------------------------------------------------------


/** Lists the entries in a trash folder, newest first. Hidden records are left out. */
export async function listTrash(hooks: StoreHooks, trash: DirHandle): Promise<EntryInfo[]> {
  return listDir(trash, hooks);
}

/**
 * Puts an entry in the trash folder under a free name there and remembers the
 * folder it came from, so a restore can put it back. The copy is complete
 * before the original is removed.
 */
export async function trashEntry(
  hooks: StoreHooks,
  fromDir: DirHandle,
  name: string,
  fromSegments: string[],
  trash: DirHandle,
): Promise<{ name: string; from: string[]; removed: number }> {
  const source = await findChild(fromDir, name);
  if (!source) throw tagged('file-not-found', `"${name}" no longer exists.`);
  const taken = await nameSet(trash);
  const target = trashName(name, (candidate) => taken.has(candidate.toLowerCase()));
  await hooks.store(fromDir, name, trash, target, false);
  const removed = Date.now();
  const record = new TextEncoder().encode(JSON.stringify({ from: fromSegments, removed }));
  try {
    await writeFresh(trash, `${target}${ORIGIN_SUFFIX}`, record);
  } catch (error) {
    // The original is still in its place, so the copy in the trash is not needed
    await hooks.remove(trash, target).catch(() => undefined);
    throw error;
  }
  await hooks.remove(fromDir, name);
  return { name: target, from: fromSegments, removed };
}

async function readOrigin(hooks: StoreHooks, trash: DirHandle, name: string): Promise<string[]> {
  const handle = await findChild(trash, `${name}${ORIGIN_SUFFIX}`);
  if (!handle || isDir(handle)) return [];
  try {
    const bytes = await hooks.read(handle);
    const parsed = JSON.parse(new TextDecoder().decode(bytes)) as { from?: unknown };
    if (Array.isArray(parsed.from)) return parsed.from.filter((part): part is string => typeof part === 'string');
  } catch {
    // A damaged record: the entry goes back to the workspace root.
  }
  return [];
}

/**
 * Puts a trashed entry back where it came from: the record written when it
 * was trashed says which folder that was. Missing folders are created. A name
 * that is taken gets a duplicate suffix. Returns where the entry ended up.
 */
export async function restoreTrashEntry(
  hooks: StoreHooks,
  workspaceRoot: DirHandle,
  trash: DirHandle,
  entryName: string,
): Promise<{ name: string; segments: string[] }> {
  const record = await readOrigin(hooks, trash, entryName);
  let destination = workspaceRoot;
  let segments: string[] = [];
  if (record.length > 0) {
    try {
      destination = await ensurePath(hooks, workspaceRoot, record);
      segments = record;
    } catch {
      // A segment was removed or is now a note; the entry goes to the root.
      destination = workspaceRoot;
      segments = [];
    }
  }
  const target = await freeNameFor(destination, entryName);
  await hooks.store(trash, entryName, destination, target, false);
  await hooks.remove(trash, entryName);
  await hooks.remove(trash, `${entryName}${ORIGIN_SUFFIX}`).catch(() => undefined);
  return { name: target, segments };
}

/** Makes or opens the folder at `segments` under `root`, for roots every operation may create. */
export async function ensureRoot(root: DirHandle, segments: string[]): Promise<DirHandle> {
  let current = root;
  for (const segment of segments) current = await current.getDirectoryHandle(segment, { create: true });
  return current;
}

/** Makes or opens every folder along `segments` under `root`. */
export async function ensurePath(hooks: StoreHooks, root: DirHandle, segments: string[]): Promise<DirHandle> {
  let current = root;
  for (const segment of segments) {
    const existing = await findChild(current, segment);
    if (existing) {
      if (!isDir(existing)) throw tagged('folder-not-found', `"${segment}" is not a folder.`);
      if (!existing.children) current = await current.getDirectoryHandle(segment, { create: true });
      else current = existing;
    } else {
      current = await hooks.mkdir(current, segment);
    }
  }
  return current;
}

/** Deletes a trashed entry for good, with its record. */
export async function deleteTrashEntry(hooks: StoreHooks, trash: DirHandle, name: string): Promise<void> {
  await hooks.remove(trash, name);
  await hooks.remove(trash, `${name}${ORIGIN_SUFFIX}`).catch(() => undefined);
}

/** Removes everything in the trash. */
export async function emptyTrash(hooks: StoreHooks, trash: DirHandle): Promise<void> {
  for (const child of await children(trash)) await hooks.remove(trash, child.name);
}

/** Counts notes, folders and other entries under a folder, recursively. */
export async function countUnder(dir: DirHandle): Promise<{ notes: number; folders: number; others: number }> {
  let notes = 0;
  let folders = 0;
  let others = 0;
  for (const child of await children(dir)) {
    if (isInternal(child.name)) continue;
    if (isDir(child)) {
      folders++;
      const inner = await countUnder(child);
      notes += inner.notes;
      folders += inner.folders;
      others += inner.others;
    } else if (noteKind(child.name) === 'note') {
      notes++;
    } else {
      others++;
    }
  }
  return { notes, folders, others };
}

