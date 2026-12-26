// The saved list of workspaces. It lives in IndexedDB, the only place a page
// can keep a real folder handle through a restart: IndexedDB stores handles
// as objects, a plain JSON list can not.
//
// The list is read once when the store opens and written whenever it changes.
// A private workspace keeps its notes in the origin private file system under
// the library's own root, one directory per workspace id; a real folder
// workspace keeps a handle to the folder the user chose.

import type { Workspace, WorkspaceIcon, WorkspaceKind } from './types';
import { DEFAULT_WORKSPACE_COLOR } from './types';
import { toNotebookIcon } from './notebook-icons';

const DB_NAME = 'rnote-workspaces';
const DB_VERSION = 1;
const STORE = 'workspaces';
const KEY = 'list';

/** What is stored for one workspace. */
export interface StoredWorkspace {
  id: string;
  name: string;
  color: string;
  icon: string;
  kind: WorkspaceKind;
  /** For a real folder: the handle of the folder the user chose. */
  handle?: FileSystemDirectoryHandle;
  /** For a real folder: the folder's name when it was chosen, for display when the handle is gone. */
  folderName?: string;
}

export interface StoredList {
  id: typeof KEY;
  version: 1;
  /** In the order the user put them. */
  workspaces: StoredWorkspace[];
}

/** The rules for icons and colours, shared by storage and interface. */
export function cleanColor(color: string): string {
  const trimmed = color.trim().toLowerCase();
  if (/^#[0-9a-f]{6}$/.test(trimmed)) return trimmed;
  if (/^#[0-9a-f]{3}$/.test(trimmed)) return `#${trimmed[1]}${trimmed[1]}${trimmed[2]}${trimmed[2]}${trimmed[3]}${trimmed[3]}`;
  return DEFAULT_WORKSPACE_COLOR;
}

export function cleanIcon(icon: string | undefined): WorkspaceIcon {
  // Old web builds saved other icon names; toNotebookIcon keeps them sensible.
  return toNotebookIcon(icon);
}

export function isWorkspaceKind(value: unknown): value is WorkspaceKind {
  return value === 'private' || value === 'folder';
}

export function newId(): string {
  return crypto.randomUUID();
}

/** A name no other workspace has, ignoring case. */
export function suggestWorkspaceName(existing: { name: string }[]): string {
  const used = new Set(existing.map((workspace) => workspace.name.trim().toLowerCase()));
  if (!used.has('workspace')) return 'Workspace';
  for (let i = 2; i < 100_000; i++) {
    const candidate = `Workspace ${i}`;
    if (!used.has(candidate.toLowerCase())) return candidate;
  }
  return `Workspace ${existing.length + 1}`;
}

/**
 * index.ts holds the list in IndexedDB. A test or a browser without IndexedDB
 * can use the memory version, which keeps the list for the tab's lifetime.
 */
export interface MetaStorage {
  read(): Promise<StoredWorkspace[] | null>;
  write(workspaces: StoredWorkspace[]): Promise<void>;
  clear(): Promise<void>;
}

function openDb(factory: IDBFactory): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const request = factory.open(DB_NAME, DB_VERSION);
    request.onupgradeneeded = () => {
      const db = request.result;
      if (!db.objectStoreNames.contains(STORE)) db.createObjectStore(STORE, { keyPath: 'id' });
    };
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error ?? new Error('Could not open the workspace list.'));
    request.onblocked = () => reject(new Error('The workspace list is open in another window that has not closed it yet.'));
  });
}

function txDone(tx: IDBTransaction): Promise<void> {
  return new Promise((resolve, reject) => {
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error ?? new Error('Could not save the workspace list.'));
    tx.onabort = () => reject(tx.error ?? new Error('The workspace list was not saved.'));
  });
}

export class IndexedDbMeta implements MetaStorage {
  constructor(private readonly factory: IDBFactory) {}

  async read(): Promise<StoredWorkspace[] | null> {
    const db = await openDb(this.factory);
    try {
      const tx = db.transaction(STORE, 'readonly');
      const request = tx.objectStore(STORE).get(KEY) as IDBRequest<StoredList | undefined>;
      const result = await new Promise<StoredList | undefined>((resolve, reject) => {
        request.onsuccess = () => resolve(request.result);
        request.onerror = () => reject(request.error ?? null);
      });
      return result && Array.isArray(result.workspaces) ? result.workspaces : null;
    } finally {
      db.close();
    }
  }

  async write(workspaces: StoredWorkspace[]): Promise<void> {
    const db = await openDb(this.factory);
    try {
      const tx = db.transaction(STORE, 'readwrite');
      const record: StoredList = { id: KEY, version: 1, workspaces };
      tx.objectStore(STORE).put(record);
      await txDone(tx);
    } finally {
      db.close();
    }
  }

  async clear(): Promise<void> {
    const db = await openDb(this.factory);
    try {
      const tx = db.transaction(STORE, 'readwrite');
      tx.objectStore(STORE).delete(KEY);
      await txDone(tx);
    } finally {
      db.close();
    }
  }
}

/** Keeps the list in memory; for tests and for browsers without IndexedDB. */
export class MemoryMeta implements MetaStorage {
  private list: StoredWorkspace[] | null = null;

  async read(): Promise<StoredWorkspace[] | null> {
    return this.list === null ? null : this.list.map((entry) => ({ ...entry }));
  }

  async write(workspaces: StoredWorkspace[]): Promise<void> {
    this.list = workspaces.map((entry) => ({ ...entry }));
  }

  async clear(): Promise<void> {
    this.list = null;
  }
}

/** The workspace the interface sees, from what is stored. */
export function toWorkspace(stored: StoredWorkspace, permission: Workspace['permission']): Workspace {
  return {
    id: stored.id,
    name: stored.name,
    color: cleanColor(stored.color),
    icon: cleanIcon(stored.icon),
    kind: stored.kind,
    permission,
  };
}
