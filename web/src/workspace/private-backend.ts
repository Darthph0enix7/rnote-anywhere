// The private browser storage (OPFS). One directory per workspace id under the
// library's root in the origin private file system, with the workspace's
// folders at its top level and its trash in `trash`.

import { wsError } from './errors';
import { opfsHooks } from './opfs-hooks';
import { ensureRoot, wrapDir, type DirHandle } from './tree';

/** The root directory in the origin private file system. */
export const PRIVATE_ROOT = 'rnote-workspaces';

/** The folder the private storage lives in, created when missing. */
export async function privateRoot(): Promise<DirHandle> {
  if (typeof navigator === 'undefined' || !navigator.storage?.getDirectory) {
    throw wsError('unsupported', 'This browser has no private storage here.');
  }
  const origin = await navigator.storage.getDirectory();
  return wrapDir(await origin.getDirectoryHandle(PRIVATE_ROOT, { create: true }));
}

/** The directory of one private workspace; created when missing unless `create` is false. */
export async function workspaceDirectory(id: string, create = true): Promise<DirHandle> {
  const root = await privateRoot();
  if (!create) {
    let existing: DirHandle;
    try {
      existing = await root.getDirectoryHandle(id, { create: false });
    } catch (error) {
      if (typeof error === 'object' && error !== null && (error as { name?: string }).name === 'NotFoundError') {
        throw wsError('workspace-not-found', 'The workspace no longer exists.');
      }
      throw error;
    }
    return existing;
  }
  return root.getDirectoryHandle(id, { create: true });
}

/** Removes the private storage of a workspace, notes and all. */
export async function removeWorkspaceDirectory(id: string): Promise<void> {
  const root = await privateRoot();
  await root.removeEntry(id, { recursive: true });
}

/** True when the workspace's directory exists. */
export async function hasWorkspaceDirectory(id: string): Promise<boolean> {
  const root = await privateRoot();
  let existing: DirHandle | null = null;
  try {
    existing = await root.getDirectoryHandle(id, { create: false });
  } catch {
    existing = null;
  }
  return existing !== null;
}

/** The workspace directory and the folder at `segments` under it. */
export async function openFolder(id: string, segments: string[]): Promise<DirHandle> {
  const workspace = await workspaceDirectory(id, false);
  return ensureRoot(workspace, segments);
}

/** The trash folder of a workspace, created when missing. */
export async function trashDirectory(id: string): Promise<DirHandle> {
  const workspace = await workspaceDirectory(id, false);
  return ensureRoot(workspace, ['trash']);
}

export { opfsHooks };
