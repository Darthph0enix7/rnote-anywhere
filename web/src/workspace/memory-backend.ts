// The interface the store uses for its storage, and the in-memory backend used
// by the tests and by browsers without OPFS.
//
// One backend covers both kinds of workspace with the same file system: the
// tree code does not care where a handle comes from. The memory backend keeps
// every workspace in a FakeFs, keyed by workspace id.

import { wsError } from './errors';
import { FakeDir, FakeFs } from './fake-fs';
import type { WorkspaceKind } from './types';
import { ensureRoot, type DirHandle, type StoreHooks } from './tree';
import { opfsHooks } from './opfs-hooks';

/**
 * The storage of the store: how to reach a workspace's folders and which
 * primitive operations to use for them.
 */
export interface Backend {
  /** 'browser' for OPFS and real folders, 'memory' for the test file system. */
  readonly kind: string;
  /** The primitives for private workspaces. */
  readonly privateHooks: StoreHooks;
  /** Creates whatever a new workspace needs so its root folder exists. */
  ensureWorkspace(record: BackendRecord): Promise<void>;
  /** Deletes what a removed private workspace owns. A real folder is only forgotten. */
  deleteWorkspace(record: BackendRecord): Promise<void>;
  /** The folder at `segments` under the workspace, created along the way when `create`. */
  dirAt(record: BackendRecord, segments: string[], create: boolean): Promise<DirHandle>;
  /** The trash folder of the workspace. */
  trashDir(record: BackendRecord, create: boolean): Promise<DirHandle>;
}

export interface BackendRecord {
  id: string;
  kind: WorkspaceKind;
  name: string;
  handle?: FileSystemDirectoryHandle;
}

const WORKSPACES_DIR = 'rnote-workspaces';
const TRASH = '.trash';

/**
 * An in-memory backend over one FakeFs. The browser workspace test drives the
 * real store against this; the fake can fail at any step of a write.
 */
export class MemoryBackend implements Backend {
  readonly kind = 'memory';
  readonly fs: FakeFs;
  private readonly hooks: StoreHooks;
  private readonly rootDir: DirHandle;
  /** Permission per real-folder workspace, simulating a lost permission. */
  private readonly permissions = new Map<string, 'granted' | 'prompt' | 'denied'>();
  readonly handle = (id: string, value: 'granted' | 'prompt' | 'denied') => this.permissions.set(id, value);

  constructor(fs: FakeFs = new FakeFs()) {
    this.fs = fs;
    this.hooks = opfsHooks(Number.POSITIVE_INFINITY);
    this.rootDir = new FakeDir(fs, fs.tree);
  }

  get privateHooks(): StoreHooks {
    return this.hooks;
  }

  private async workspacesDir(): Promise<DirHandle> {
    return ensureRoot(this.rootDir, [WORKSPACES_DIR]);
  }

  private async workspaceRoot(record: BackendRecord, create: boolean): Promise<DirHandle> {
    const root = await this.workspacesDir();
    if (record.kind === 'folder') {
      // A real folder, simulated as another top-level directory by its id. It
      // starts out empty, without needing to be created first.
      const permission = this.permissions.get(record.id);
      if (permission !== undefined && permission !== 'granted') {
        throw wsError('needs-permission', `The app needs permission to use the folder of "${record.name}".`);
      }
    }
    try {
      return await root.getDirectoryHandle(record.id, { create: create || record.kind === 'folder' });
    } catch (error) {
      if (typeof error === 'object' && error !== null && (error as { name?: string }).name === 'NotFoundError') {
        throw wsError('workspace-not-found', 'The workspace no longer exists.');
      }
      throw error;
    }
  }

  async ensureWorkspace(record: BackendRecord): Promise<void> {
    await this.workspaceRoot(record, true);
  }

  async deleteWorkspace(record: BackendRecord): Promise<void> {
    const root = await this.workspacesDir();
    await root.removeEntry(record.id, { recursive: true }).catch(() => undefined);
  }

  async dirAt(record: BackendRecord, segments: string[], create: boolean): Promise<DirHandle> {
    let current = await this.workspaceRoot(record, create);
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

  async trashDir(record: BackendRecord, create: boolean): Promise<DirHandle> {
    const root = await this.workspaceRoot(record, create);
    if (create) return ensureRoot(root, [TRASH]);
    try {
      return await root.getDirectoryHandle(TRASH, { create: false });
    } catch {
      throw wsError('folder-not-found', 'The workspace has no trash.');
    }
  }
}

