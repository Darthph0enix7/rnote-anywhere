// An in-memory file system with the same handle interface as the browser's
// (DirHandle and FileHandle in tree.ts), so the whole workspace layer runs in
// Node without a browser. Every step can be made to fail, and the time each
// write stamps can be moved, so tests can check what a crash at any step of a
// write leaves behind.
//
// The fake keeps the rules the real handles keep: names are unique in one
// folder, a file has a size and a modified time, a missing entry is a
// NotFoundError, and a writable commits what was written on close. It does not
// copy OPFS internals; the guarantees come from the code under test.

import type { DirHandle, FileHandle, FileLike, Handle, WritableLike } from './tree';

export type Step = 'getFileHandle' | 'createWritable' | 'write' | 'close' | 'getFile' | 'removeEntry' | 'getDirectoryHandle';

/** A failure the fake throws once: at a step, for an entry name, after some calls. */
export interface Fault {
  step?: Step;
  /** The entry name the step is about; any name when absent. */
  name?: string | RegExp;
  /** Matching calls that succeed before the fault fires; 0 fires on the first. */
  after?: number;
  /** What to throw; a DOMException-like error when absent. */
  error?: Error;
}

interface Node {
  kind: 'file' | 'directory';
  name: string;
  parent: Node | null;
  children?: Map<string, Node>;
  bytes?: Uint8Array;
  modified?: number;
}

interface DirNode extends Node {
  kind: 'directory';
  children: Map<string, Node>;
}

interface FileNode extends Node {
  kind: 'file';
  bytes: Uint8Array;
  modified: number;
}

function domError(name: string, message: string): Error {
  const error = new Error(message);
  error.name = name;
  return error;
}

const notFound = (what: string) => domError('NotFoundError', `The entry "${what}" was not found.`);

function isDirNode(node: Node): node is DirNode {
  return node.kind === 'directory';
}

function isFileNode(node: Node): node is FileNode {
  return node.kind === 'file';
}

function baseName(name: string): string {
  return name.slice(name.lastIndexOf('/') + 1) || name;
}

/** A directory tree in memory, with fault injection and a controllable clock. */
export class FakeFs {
  /** The one root directory; it is not part of any folder listing. */
  readonly tree: DirNode;
  /** The root as a handle, like `navigator.storage.getDirectory()`. */
  readonly root: FakeDir;
  /** The time new and changed files get; move it to move the clock. */
  clock = 1_700_000_000_000;
  /** Counts every step call, for tests that check what happened. */
  readonly calls: Record<string, number> = {};
  private faults: Fault[] = [];
  private counts = new Map<string, number>();

  constructor() {
    this.tree = { kind: 'directory', name: '', parent: null, children: new Map() };
    this.root = new FakeDir(this, this.tree);
  }

  /** Arms a fault. It fires once, then is disarmed. */
  failOn(fault: Fault): this {
    this.faults.push(fault);
    return this;
  }

  /** Faults not yet fired. */
  remainingFaults(): number {
    return this.faults.length;
  }

  /** Throws the armed fault when this call matches it; every step goes through here. */
  step(step: Step, name: string): void {
    this.calls[step] = (this.calls[step] ?? 0) + 1;
    for (let i = 0; i < this.faults.length; i++) {
      const fault = this.faults[i]!;
      if (fault.step !== undefined && fault.step !== step) continue;
      if (fault.name !== undefined) {
        if (typeof fault.name === 'string' ? fault.name !== name : !fault.name.test(name)) continue;
      }
      const key = `${i}:${step}`;
      const done = this.counts.get(key) ?? 0;
      if (done < (fault.after ?? 0)) {
        this.counts.set(key, done + 1);
        continue;
      }
      this.counts.set(key, done + 1);
      this.faults.splice(i, 1);
      throw fault.error ?? domError('NotReadableError', `The fake failed at ${step} of "${name}".`);
    }
  }

  /** Finds a node by a slash path such as "/rnote-workspaces/abc/note.rnote". */
  nodeAt(path: string): DirNode | FileNode | undefined {
    const parts = path.split('/').filter(Boolean);
    let node: Node = this.tree;
    for (const part of parts) {
      if (!isDirNode(node)) return undefined;
      const next = node.children.get(part);
      if (!next) return undefined;
      node = next;
    }
    return node as DirNode | FileNode;
  }

  /** Every path in the tree, for inspecting what a crash left behind. */
  paths(): string[] {
    const out: string[] = [];
    const walk = (node: DirNode, prefix: string) => {
      for (const child of node.children.values()) {
        const path = `${prefix}/${child.name}`;
        out.push(child.kind === 'file' ? `${path} (${(child as FileNode).bytes.length} bytes)` : `${path}/`);
        if (isDirNode(child)) walk(child, path);
      }
    };
    walk(this.tree, '');
    return out.sort();
  }

  /** The bytes stored at a path, or undefined when there is no such file. */
  bytesAt(path: string): Uint8Array | undefined {
    const node = this.nodeAt(path);
    return node && isFileNode(node) ? node.bytes : undefined;
  }

  /** The children names of the folder at a path, or undefined when there is none. */
  namesAt(path: string): string[] | undefined {
    const node = this.nodeAt(path);
    return node && isDirNode(node) ? [...node.children.keys()].sort() : undefined;
  }

  /** The modified time of a file at a path, or undefined. */
  modifiedAt(path: string): number | undefined {
    const node = this.nodeAt(path);
    return node && isFileNode(node) ? node.modified : undefined;
  }

  /** Sets the bytes of a file at a path directly, as another program would. */
  put(path: string, bytes: Uint8Array, options: { modified?: number } = {}): void {
    const parts = path.split('/').filter(Boolean);
    const name = parts.pop()!;
    let parent = this.tree;
    for (const part of parts) {
      const next = parent.children.get(part);
      if (!next) throw new Error(`No folder ${parts.join('/')}`);
      if (!isDirNode(next)) throw new Error(`${part} is a file`);
      parent = next;
    }
    const existing = parent.children.get(name);
    if (existing && !isFileNode(existing)) throw new Error(`${path} is a folder`);
    const node: FileNode = { kind: 'file', name, parent, bytes: bytes.slice(), modified: options.modified ?? this.clock };
    parent.children.set(name, node);
  }

  /** Makes a folder at a path; parents must exist. */
  mkdirPath(path: string): void {
    const parts = path.split('/').filter(Boolean);
    const name = parts.pop()!;
    let parent = this.tree;
    for (const part of parts) {
      const next = parent.children.get(part);
      if (!next) throw new Error(`No folder ${parts.join('/')}`);
      if (!isDirNode(next)) throw new Error(`${part} is a file`);
      parent = next;
    }
    if (!parent.children.has(name)) {
      parent.children.set(name, { kind: 'directory', name, parent, children: new Map() });
    }
  }

  /** The bytes written by a store test as a UTF-8 string. */
  textAt(path: string): string | undefined {
    const bytes = this.bytesAt(path);
    return bytes === undefined ? undefined : new TextDecoder().decode(bytes);
  }
}

export class FakeDir implements DirHandle {
  readonly kind = 'directory' as const;

  constructor(
    readonly fs: FakeFs,
    readonly service: DirNode,
  ) {}

  get name(): string {
    return this.service.name;
  }

  getDirectoryHandle(name: string, options?: { create?: boolean }): Promise<DirHandle> {
    try {
      this.fs.step('getDirectoryHandle', name);
      if (name === '') throw domError('TypeMismatchError', 'An empty name is not a folder.');
      const child = this.service.children.get(name);
      if (child) {
        if (!isDirNode(child)) throw domError('TypeMismatchError', `"${name}" is a file.`);
        return Promise.resolve(new FakeDir(this.fs, child));
      }
      if (!options?.create) return Promise.reject(notFound(name));
      const node: DirNode = { kind: 'directory', name, parent: this.service, children: new Map() };
      this.service.children.set(name, node);
      return Promise.resolve(new FakeDir(this.fs, node));
    } catch (error) {
      return Promise.reject(error);
    }
  }

  getFileHandle(name: string, options?: { create?: boolean }): Promise<FileHandle> {
    try {
      this.fs.step('getFileHandle', name);
      const child = this.service.children.get(name);
      if (child) {
        if (!isFileNode(child)) throw domError('TypeMismatchError', `"${name}" is a folder.`);
        return Promise.resolve(new FakeFile(this.fs, child));
      }
      if (!options?.create) return Promise.reject(notFound(name));
      const node: FileNode = { kind: 'file', name, parent: this.service, bytes: new Uint8Array(0), modified: this.fs.clock };
      this.service.children.set(name, node);
      return Promise.resolve(new FakeFile(this.fs, node));
    } catch (error) {
      return Promise.reject(error);
    }
  }

  async removeEntry(name: string, options?: { recursive?: boolean }): Promise<void> {
    this.fs.step('removeEntry', name);
    const child = this.service.children.get(name);
    if (!child) throw notFound(name);
    if (isDirNode(child) && child.children.size > 0 && !options?.recursive) {
      throw domError('InvalidModificationError', `"${name}" is not empty.`);
    }
    this.service.children.delete(name);
  }

  async children(): Promise<Handle[]> {
    const out: Handle[] = [];
    for (const child of this.service.children.values()) {
      out.push(isDirNode(child) ? new FakeDir(this.fs, child) : new FakeFile(this.fs, child as FileNode));
    }
    return out;
  }

  async contains(other: DirHandle): Promise<boolean> {
    for (let node: Node | null = (other as FakeDir).service; node; node = node.parent) {
      if (node === this.service) return true;
    }
    return false;
  }

  async isSameEntry(other: Handle): Promise<boolean> {
    return other instanceof FakeDir && other.service === this.service;
  }

  /** The file system tree, for assertions. */
  list(): string[] {
    return this.fs.paths();
  }
}

export class FakeFile implements FileHandle {
  readonly kind = 'file' as const;
  /** The file system, for assertions. */
  readonly fs: FakeFs;

  constructor(fs: FakeFs, readonly service: FileNode) {
    this.fs = fs;
  }

  get name(): string {
    return this.service.name;
  }

  getFile(): Promise<FileLike> {
    try {
      this.fs.step('getFile', this.service.name);
      // A snapshot, as the browser's File is: later writes do not change it.
      const bytes = this.service.bytes.slice();
      const size = this.service.bytes.length;
      const modified = this.service.modified;
      return Promise.resolve({ size, lastModified: modified, arrayBuffer: () => Promise.resolve(bytes.buffer as ArrayBuffer) });
    } catch (error) {
      return Promise.reject(error);
    }
  }

  async isSameEntry(other: Handle): Promise<boolean> {
    return other instanceof FakeFile && other.service === this.service;
  }

  createWritable(): Promise<WritableLike> {
    try {
      this.fs.step('createWritable', this.service.name);
    } catch (error) {
      return Promise.reject(error);
    }
    const node: FileNode = this.service;
    const fs = this.fs;
    // Bytes written so far; committed to the node on close.
    let pending: Uint8Array | null = null;
    let closed = false;
    return Promise.resolve({
      write: (data: Uint8Array) => {
        try {
          fs.step('write', node.name);
        } catch (error) {
          return Promise.reject(error);
        }
        if (closed) return Promise.reject(domError('InvalidStateError', 'The writable is closed.'));
        const next = new Uint8Array((pending?.length ?? 0) + data.length);
        if (pending) next.set(pending, 0);
        next.set(data, pending?.length ?? 0);
        pending = next;
        return Promise.resolve();
      },
      close: () => {
        try {
          fs.step('close', node.name);
        } catch (error) {
          return Promise.reject(error);
        }
        closed = true;
        node.bytes = pending ?? new Uint8Array(0);
        node.modified = fs.clock;
        return Promise.resolve();
      },
      abort: () => {
        closed = true;
        pending = null;
        return Promise.resolve();
      },
    });
  }
}

export { baseName };
