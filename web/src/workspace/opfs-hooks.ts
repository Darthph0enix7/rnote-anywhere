// Store operations for the private browser storage (OPFS).
//
// OPFS has no rename. A move or rename is therefore `store` followed by a
// removal of the source; a replacement copies the complete new bytes over the
// target only after they are safe under a temporary name, so the old note is
// never left half-written. A folder is copied entry by entry.

import { wsError } from './errors';
import {
  children,
  findChild,
  isDir,
  isFile,
  ORIGIN_SUFFIX,
  tempName,
  type DirHandle,
  type FileHandle,
  type Handle,
  type StoreHooks,
} from './tree';

/** Reads a file's bytes in full, refusing files too large to open. */
export async function readWhole(file: FileHandle, maxBytes: number): Promise<Uint8Array> {
  const blob = await file.getFile();
  if (blob.size > maxBytes) {
    throw wsError('too-big', `The file is too large to open here (${Math.round(blob.size / 1024 / 1024)} MB).`, file.name);
  }
  return new Uint8Array(await blob.arrayBuffer());
}

async function removeQuietly(dir: DirHandle, name: string): Promise<void> {
  try {
    await dir.removeEntry(name, { recursive: true });
  } catch {
    // already gone
  }
}

async function createTemp(dir: DirHandle, bytes: Uint8Array | ArrayBuffer): Promise<string> {
  const name = tempName();
  const handle = await dir.getFileHandle(name, { create: true });
  const writable = await handle.createWritable();
  try {
    await writable.write(bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes));
    await writable.close();
  } catch (error) {
    await writable.abort().catch(() => undefined);
    await removeQuietly(dir, name);
    throw error;
  }
  return name;
}

/** Copies the complete temporary file over the target, then removes it. */
async function copyOver(dir: DirHandle, temporary: string, target: FileHandle): Promise<void> {
  const source = await dir.getFileHandle(temporary);
  const bytes = await (await source.getFile()).arrayBuffer();
  const writable = await target.createWritable();
  try {
    await writable.write(new Uint8Array(bytes));
    await writable.close();
  } catch (error) {
    await writable.abort().catch(() => undefined);
    throw error;
  }
  await removeQuietly(dir, temporary);
}

async function copyFile(from: FileHandle, toDir: DirHandle, to: string): Promise<FileHandle> {
  const existing = await findChild(toDir, to);
  if (existing && isDir(existing)) throw wsError('conflict', `"${to}" is a folder, so a file can not have that name.`, to);
  const bytes = await (await from.getFile()).arrayBuffer();
  const temporary = await createTemp(toDir, bytes);
  try {
    const target = existing && isFile(existing) ? existing : await toDir.getFileHandle(to, { create: true });
    await copyOver(toDir, temporary, target);
    return target;
  } catch (error) {
    await removeQuietly(toDir, temporary);
    // Do not leave an empty file under the new name
    if (!existing) await removeQuietly(toDir, to);
    throw error;
  }
}

async function copyDirInto(from: DirHandle, toDir: DirHandle, to: string): Promise<DirHandle> {
  const existing = await findChild(toDir, to);
  let destination: DirHandle;
  if (existing) {
    if (!isDir(existing)) throw wsError('conflict', `"${to}" is a file, so a folder can not have that name.`, to);
    destination = existing;
  } else {
    destination = await toDir.getDirectoryHandle(to, { create: true });
  }
  try {
    for (const child of await children(from)) {
      // Only unfinished writes are left out. Anything else would be lost when a folder is moved.
      if (child.name.startsWith('.rnote-tmp-')) continue;
      if (isDir(child)) await copyDirInto(child, destination, child.name);
      else await copyFile(child, destination, child.name);
    }
  } catch (error) {
    if (!existing) await removeQuietly(toDir, to);
    throw error;
  }
  return destination;
}

/** Copies `fromDir/fromName` to `toDir/to`. */
async function store(
  fromDir: DirHandle,
  fromName: string,
  toDir: DirHandle,
  to: string,
  replace: boolean,
  known?: Handle,
): Promise<Handle> {
  const source = known ?? (await findChild(fromDir, fromName));
  if (!source) throw wsError('file-not-found', `"${fromName}" no longer exists.`, fromName);
  const existing = await findChild(toDir, to);
  if (isDir(source)) {
    if (existing && isFile(existing)) throw wsError('conflict', `"${to}" is a file, so a folder can not have that name.`, to);
    return copyDirInto(source, toDir, to);
  }
  if (existing && isDir(existing)) throw wsError('conflict', `"${to}" is a folder, so a file can not have that name.`, to);
  if (existing && !replace) throw wsError('name-taken', `"${to}" is already there.`, to);
  return copyFile(source, toDir, to);
}

/** Lists the visible entries of a directory, skipping hidden names and trash origin records. */
async function listVisible(
  dir: DirHandle,
): Promise<{ kind: 'folder' | 'note' | 'other'; name: string; modified: number; size: number }[]> {
  const out: { kind: 'folder' | 'note' | 'other'; name: string; modified: number; size: number }[] = [];
  for (const child of await children(dir)) {
    if (child.name.startsWith('.')) continue;
    if (child.name.endsWith(ORIGIN_SUFFIX)) continue;
    if (isDir(child)) {
      out.push({ kind: 'folder', name: child.name, modified: 0, size: 0 });
    } else {
      try {
        const file = await child.getFile();
        out.push({
          kind: child.name.toLowerCase().endsWith('.rnote') ? 'note' : 'other',
          name: child.name,
          modified: file.lastModified,
          size: file.size,
        });
      } catch {
        // vanished
      }
    }
  }
  return out;
}

/** The operations the tree needs from OPFS. */
export function opfsHooks(maxBytes: number): StoreHooks {
  return {
    store,
    list(
      dir: DirHandle,
    ): Promise<{ kind: 'folder' | 'note' | 'other'; name: string; modified: number; size: number }[]> {
      return listVisible(dir);
    },
    async move(fromDir, fromName, toDir, to, replace) {
      const moved = await store(fromDir, fromName, toDir, to, replace);
      await removeQuietly(fromDir, fromName);
      return moved;
    },
    async read(file) {
      return readWhole(file, maxBytes);
    },
    async remove(dir, name) {
      await dir.removeEntry(name, { recursive: true });
    },
    async mkdir(dir, name) {
      const existing = await findChild(dir, name);
      if (existing) throw wsError('name-taken', `"${name}" is already there.`, name);
      return dir.getDirectoryHandle(name, { create: true });
    },
  };
}
