// Store operations for a real folder on the computer (File System Access API).
//
// Where the browser has `move()` (Chrome 134 and later), a move or rename is
// one native call that changes the place of the handle without copying bytes.
// Elsewhere it falls back to the OPFS way: copy, then remove the source.
//
// A replacement never writes into the target while the previous bytes are the
// only copy: the new bytes are complete under a temporary name first, and the
// temporary is copied over the target afterwards.

import { wsError } from './errors';
import {
  children,
  findChild,
  isDir,
  isFile,
  supportsMove,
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

/** Copies the content of `from` to a new file under a temporary name in `dir`. */
async function copyToTemp(from: FileHandle, dir: DirHandle): Promise<string> {
  const bytes = await (await from.getFile()).arrayBuffer();
  return createTemp(dir, bytes);
}

/** Renames a handle in place with the browser's `move()`. False when there is none. */
async function moveHandle(handle: Handle, name: string): Promise<boolean> {
  if (typeof handle.move !== 'function') return false;
  try {
    await handle.move(name);
    return true;
  } catch {
    // Some browsers have the function, but refuse it for folders or real files. Copying still works.
    return false;
  }
}

async function copyFile(from: FileHandle, toDir: DirHandle, to: string): Promise<FileHandle> {
  const existing = await findChild(toDir, to);
  if (existing && isDir(existing)) throw wsError('conflict', `"${to}" is a folder, so a file can not have that name.`, to);
  const temporary = await copyToTemp(from, toDir);
  try {
    if (existing && isFile(existing)) {
      await copyOver(toDir, temporary, existing);
      return (await findChild(toDir, to)) as FileHandle;
    }
    // A new name: rename the temporary into place when the browser can.
    const tempHandle = await toDir.getFileHandle(temporary);
    if (await moveHandle(tempHandle, to)) return (await findChild(toDir, to)) as FileHandle;
    const target = await toDir.getFileHandle(to, { create: true });
    try {
      await copyOver(toDir, temporary, target);
    } catch (error) {
      await removeQuietly(toDir, to);
      throw error;
    }
    return target;
  } finally {
    await removeQuietly(toDir, temporary);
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

/** The operations the tree needs from a real folder. */
export function fsaHooks(maxBytes: number): StoreHooks {
  return {
    store,
    async move(fromDir, fromName, toDir, to, replace) {
      const source = await findChild(fromDir, fromName);
      if (!source) throw wsError('file-not-found', `"${fromName}" no longer exists.`, fromName);
      const existing = await findChild(toDir, to);
      if (existing && isDir(existing) && isDir(source)) {
        throw wsError('name-taken', `"${to}" is already a folder.`, to);
      }
      if (existing && isFile(existing) && isDir(source)) {
        throw wsError('name-taken', `"${to}" is already a file.`, to);
      }
      if (existing && isDir(existing) && isFile(source) && !replace) {
        throw wsError('name-taken', `"${to}" is already a folder.`, to);
      }
      // Same folder, name free: the browser can rename in place without
      // moving a byte.
      if (!existing && fromDir === toDir) {
        if (await moveHandle(source, to)) {
          return (await findChild(toDir, to)) ?? source;
        }
        // No move(): copy under the new name, then remove the source.
        const copied = await store(fromDir, fromName, toDir, to, false);
        await removeQuietly(fromDir, fromName);
        return copied;
      }
      if (existing && isFile(existing)) {
        if (!replace) throw wsError('name-taken', `"${to}" is already there.`, to);
        if (isFile(source)) {
          // Replace the existing file's bytes with a complete copy, then
          // remove the source. Its previous bytes stay until the copy is done.
          const temporary = await copyToTemp(source, toDir);
          try {
            await copyOver(toDir, temporary, existing);
          } catch (error) {
            await removeQuietly(toDir, temporary);
            throw error;
          }
          await removeQuietly(fromDir, fromName);
          return (await findChild(toDir, to)) ?? existing;
        }
      }
      // A free name, possibly another folder: copy, then remove the source.
      const copied = await store(fromDir, fromName, toDir, to, false);
      await removeQuietly(fromDir, fromName);
      return copied;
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

export { supportsMove };
