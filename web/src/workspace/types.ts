// The values the workspace interface works with.

import type { EntryInfo, NoteRef, NoteStamp } from './tree';

export type { EntryInfo, NoteRef, NoteStamp, Handle, DirHandle, FileHandle } from './tree';

/** Where a workspace keeps its notes. */
export type WorkspaceKind =
  /** In the browser's private storage (OPFS). Always available, works everywhere the app does. */
  | 'private'
  /** A real folder on the computer, through the File System Access API. The browser has it in Chrome and Edge. */
  | 'folder';

/** The 51 icons the desktop app offers for a workspace (crates/rnote-ui workspace rows). */
export const WORKSPACE_ICONS = [
  'folder',
  'document',
  'book',
  'bookmark',
  'star',
  'heart',
  'home',
  'work',
  'school',
  'science',
  'math',
  'language',
  'music',
  'art',
  'camera',
  'video',
  'image',
  'drawing',
  'writing',
  'reading',
  'recipe',
  'shopping',
  'travel',
  'flight',
  'car',
  'bike',
  'map',
  'compass',
  'globe',
  'flag',
  'calendar',
  'clock',
  'alarm',
  'task',
  'check',
  'note',
  'memo',
  'library',
  'code',
  'terminal',
  'database',
  'cloud',
  'download',
  'upload',
  'lock',
  'key',
  'settings',
  'tool',
  'lightbulb',
  'ideas',
  'chat',
] as const;

export type WorkspaceIcon = (typeof WORKSPACE_ICONS)[number];

/** The colour a new workspace gets: GNOME blue 4, the desktop's default. */
export const DEFAULT_WORKSPACE_COLOR = '#3584e4';
export const DEFAULT_WORKSPACE_ICON: WorkspaceIcon = 'folder';

/** A workspace: a named root with a colour and an icon. */
export interface Workspace {
  id: string;
  name: string;
  /** A colour as `#rrggbb`. */
  color: string;
  icon: WorkspaceIcon;
  kind: WorkspaceKind;
  /**
   * Permission to read and write the real folder. `'private'` is always
   * `'granted'`. After the browser restarts a real folder's permission is
   * often lost: the workspace is still listed, but it has to be asked for from
   * a user action before its notes can be opened (`workspacePermission`).
   */
  permission: 'granted' | 'prompt' | 'denied' | 'private';
}

/** What creating or editing a workspace takes. Missing fields keep their defaults. */
export interface WorkspaceFields {
  name?: string;
  color?: string;
  icon?: WorkspaceIcon;
}

/** How a folder is shown: which kinds of entries are wanted. */
export type EntryFilter = 'all' | 'folders' | 'notes' | 'other';

/** One entry of a folder in a workspace, with the address of the folder it is in. */
export interface FolderEntry extends EntryInfo {
  workspace: string;
  /** Folder segments from the workspace root; `[]` at the root. */
  segments: string[];
}

/** One entry in a workspace's trash. */
export interface TrashItem extends EntryInfo {
  workspace: string;
}

/** A search hit: an entry anywhere in a workspace, with its folder. */
export interface SearchHit {
  workspace: string;
  segments: string[];
  entry: EntryInfo;
}

/** What removing a workspace would delete. Shown before the removal is confirmed. */
export interface DeletionPreview {
  /** How many notes (`.rnote` files) would be deleted. */
  notes: number;
  /** How many other files would be deleted: images, PDFs and the like. */
  others: number;
  /** How many folders would be deleted. */
  folders: number;
}

/** The browser's storage estimate. */
export interface StorageInfo {
  /** Bytes the app uses in this origin (all of it, not only the notes). */
  usage: number;
  /** Bytes the browser allows the origin, or null when it does not say. */
  quota: number | null;
  /** Bytes still available, or null when the quota is unknown. */
  available: number | null;
  /** True when the browser promised not to evict the origin's data under pressure. */
  persistent: boolean;
}

/** The bytes of a note and what the file system says about them. */
export interface OpenNote {
  ref: NoteRef;
  bytes: Uint8Array;
  /** Size and modified time the bytes were read at. A write checks these. */
  stamp: NoteStamp;
}

/** One step of a save. */
export interface SaveOptions {
  /**
   * The stamp the bytes were derived from. When given, the write is refused
   * with `modified` if the note on disk is not that size and time any more.
   */
  expect?: NoteStamp;
}

/** The state autosave reports. */
export type SaveState =
  | { kind: 'saved' }
  | { kind: 'waiting' }
  | { kind: 'saving' }
  | { kind: 'failed'; reason: string; code?: string; at: number };
