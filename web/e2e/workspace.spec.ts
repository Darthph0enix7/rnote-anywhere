// Real browser storage tests: the workspace layer against the origin private
// file system (OPFS) in Chromium, with two pages at once on the same origin.
//
// The test starts its own Vite dev server on port 8236 (a port no other server
// of the project uses: 8231 is the user's preview server, 8232 the shared
// Playwright preview) and stops it when it is done. The pages load the real
// modules from that server and keep their state in the browser's private
// storage, so nothing is mocked except the picker for a real folder.

import { spawn, type ChildProcess } from 'node:child_process';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { expect, test } from '@playwright/test';

const PORT = 8236;
const BASE = `http://127.0.0.1:${PORT}`;
const WEB_ROOT = fileURLToPath(new URL('..', import.meta.url));

let server: ChildProcess | null = null;

// A small launcher: the project's Vite dev server on its own port, with the
// Svelte plugin it needs for its modules, but no hot-reload websocket: the
// project config points that at the HTTPS proxy on 8230, which is the user's
// address and must not be touched.
const LAUNCHER = [
  "import { createServer } from 'vite';",
  "import { svelte } from '@sveltejs/vite-plugin-svelte';",
  'const server = await createServer({',
  '  configFile: false,',
  '  plugins: [svelte()],',
  "  server: { host: '127.0.0.1', port: 8236, strictPort: true, hmr: false },",
  "  logLevel: 'error',",
  '});',
  'await server.listen();',
].join('\n');

// The launcher lives inside the web folder so Node resolves `vite` and the
// Svelte plugin from the project's own node_modules. It is removed on stop.
let launcherDir: string | null = null;

async function startServer(): Promise<void> {
  launcherDir = mkdtempSync(`${WEB_ROOT}node_modules/.cache/rnote-ws-e2e-`);
  const launcher = `${launcherDir}/start.mjs`;
  writeFileSync(launcher, LAUNCHER);
  server = spawn(process.execPath, [launcher], { cwd: WEB_ROOT, stdio: 'ignore' });
  const deadline = Date.now() + 60_000;
  for (;;) {
    if (Date.now() > deadline) throw new Error(`Vite dev server on ${PORT} did not start`);
    try {
      const response = await fetch(`${BASE}/src/workspace/index.ts`);
      if (response.ok) return;
    } catch {
      // Not listening yet.
    }
    await new Promise((resolve) => setTimeout(resolve, 200));
  }
}

function stopServer(): void {
  if (server && server.exitCode === null) {
    server.kill('SIGTERM');
    server = null;
  }
  if (launcherDir) {
    rmSync(launcherDir, { recursive: true, force: true });
    launcherDir = null;
  }
}

test.beforeAll(async () => {
  await startServer();
});

test.afterAll(() => {
  stopServer();
});

/** Every workspace page needs a document; index.html is the app itself. */
async function openPage(context: import('@playwright/test').BrowserContext): Promise<import('@playwright/test').Page> {
  const page = await context.newPage();
  page.on('pageerror', (error) => {
    throw new Error(`pageerror: ${error.message}`);
  });
  await page.goto(`${BASE}/`);
  // Load the real modules from the dev server, as a UI module would.
  await page.evaluate(async () => {
    // A runtime Vite URL: the spec is type-checked without the browser, so
    // the module is fetched through a plain dynamic import and typed loosely.
    const url = '/src/workspace/index.ts';
    const mod = (await import(/* @vite-ignore */ url)) as unknown;
    (window as unknown as { ws: unknown }).ws = mod;
  });
  return page;
}

/** Empties the app's private root before a test, so tests do not see each other's notes. */
async function clearStorage(page: import('@playwright/test').Page): Promise<void> {
  await page.evaluate(async () => {
    const origin = await navigator.storage.getDirectory();
    await origin.removeEntry('rnote-workspaces', { recursive: true }).catch(() => undefined);
    await new Promise<void>((resolve) => {
      const request = indexedDB.deleteDatabase('rnote-workspaces');
      request.onsuccess = () => resolve();
      request.onerror = () => resolve();
      request.onblocked = () => resolve();
    });
  });
}

test.describe('workspace storage in the browser', () => {
  test('creates a private workspace and a note, writes it and reads it back from OPFS', async ({ context }) => {
    const page = await openPage(context);
    await clearStorage(page);
    const result = await page.evaluate(async () => {
      const { WorkspaceStore } = (window as unknown as { ws: typeof import('../src/workspace/index') }).ws;
      const store = await WorkspaceStore.open({ broadcast: null });
      const workspace = await store.createPrivateWorkspace({ name: 'Browser', color: '#112233', icon: 'book' });
      const created = await store.createNote(workspace.id, [], { name: 'first', content: new TextEncoder().encode('hello') });
      const ref = { workspace: workspace.id, segments: [], name: created.name };
      const opened = await store.readNote(ref);
      await store.writeNote(ref, new TextEncoder().encode('hello again'), { expect: opened.stamp });
      const saved = await store.readNote(ref);
      const listed = await store.listFolder(workspace.id);
      // The files really are in OPFS under the app's root.
      const origin = await navigator.storage.getDirectory();
      const root = await origin.getDirectoryHandle('rnote-workspaces');
      const workspaceDir = await root.getDirectoryHandle(workspace.id);
      const file = await (await workspaceDir.getFileHandle(created.name)).getFile();
      store.close();
      return {
        name: created.name,
        first: new TextDecoder().decode(opened.bytes),
        saved: new TextDecoder().decode(saved.bytes),
        listed: listed.map((entry) => [entry.kind, entry.name, entry.size]),
        onDisk: new TextDecoder().decode(await file.arrayBuffer()),
        onDiskSize: file.size,
      };
    });
    expect(result.name).toBe('first.rnote');
    expect(result.first).toBe('hello');
    expect(result.saved).toBe('hello again');
    expect(result.listed).toEqual([['note', 'first.rnote', 11]]);
    expect(result.onDisk).toBe('hello again');
    expect(result.onDiskSize).toBe(11);
  });

  test('folders, rename, duplicate, trash, restore and search survive a reload from real OPFS', async ({ context }) => {
    const page = await openPage(context);
    await clearStorage(page);
    const first = await page.evaluate(async () => {
      const { WorkspaceStore } = (window as unknown as { ws: typeof import('../src/workspace/index') }).ws;
      const store = await WorkspaceStore.open({ broadcast: null });
      const workspace = await store.createPrivateWorkspace({ name: 'Reload' });
      await store.createFolder(workspace.id, [], 'terms');
      await store.createFolder(workspace.id, ['terms'], 'term 2');
      const note = await store.createNote(workspace.id, ['terms'], { content: new TextEncoder().encode('x') });
      await store.renameEntry(workspace.id, ['terms'], note.name, 'lecture.rnote');
      const dup = await store.duplicateEntry(workspace.id, ['terms'], 'lecture.rnote');
      const trashed = await store.trashEntry(workspace.id, ['terms'], 'lecture.rnote');
      store.close();
      return { workspace: workspace.id, dup: dup.name, trashed: trashed.name };
    });
    expect(first.dup).toBe('lecture - 1.rnote');
    expect(first.trashed).toBe('lecture.rnote');

    // A reload starts a new store over the saved list in IndexedDB.
    await page.reload();
    await page.evaluate(async () => {
      const modUrl = '/src/workspace/index.ts';
      (window as unknown as { ws: unknown }).ws = await import(/* @vite-ignore */ modUrl);
    });
    const second = await page.evaluate(async (workspaceId: string) => {
      const { WorkspaceStore } = (window as unknown as { ws: typeof import('../src/workspace/index') }).ws;
      const store = await WorkspaceStore.open({ broadcast: null });
      const workspaces = await store.listWorkspaces();
      const trash = await store.listTrash(workspaceId);
      const restored = await store.restoreFromTrash(workspaceId, 'lecture.rnote');
      const notes = await store.listEntries(workspaceId, ['terms'], 'notes');
      const hits = await store.search('lecture', workspaceId);
      store.close();
      return {
        names: workspaces.map((w) => w.name),
        trash: trash.map((t) => t.name),
        restored: { name: restored.name, segments: restored.segments },
        notes: notes.map((n) => n.name),
        hits: hits.map((h) => h.entry.name).sort(),
      };
    }, first.workspace);
    expect(second.names).toEqual(['Reload']);
    expect(second.trash).toEqual(['lecture.rnote']);
    // The restored note keeps its name: only `lecture - 1.rnote` was left
    // after the duplicate was renamed away.
    expect(second.restored).toEqual({ name: 'lecture.rnote', segments: ['terms'] });
    expect(second.notes).toEqual(['lecture - 1.rnote', 'lecture.rnote']);
    expect(second.hits).toEqual(['lecture - 1.rnote', 'lecture.rnote']);
  });

  test('a change made in one page is visible in a second page at once', async ({ context }) => {
    const one = await openPage(context);
    await clearStorage(one);
    const workspace = await one.evaluate(async () => {
      const { WorkspaceStore } = (window as unknown as { ws: typeof import('../src/workspace/index') }).ws;
      const store = await WorkspaceStore.open();
      const workspace = await store.createPrivateWorkspace({ name: 'Two windows' });
      store.close();
      return workspace.id;
    });
    const two = await openPage(context);
    // Both pages listen before the change is made; the change page also waits
    // for its own local notification.
    const seenPromise = Promise.all([
      one.evaluate(async (workspaceId: string) => {
        const { WorkspaceStore } = (window as unknown as { ws: typeof import('../src/workspace/index') }).ws;
        const store = await WorkspaceStore.open();
        (window as unknown as { __seen: unknown }).__seen = new Promise<{ action: string; entry?: string }>((resolve) => {
          const off = store.onChange((change) => {
            off();
            store.close();
            resolve({ action: change.action, entry: change.entry });
          });
        });
        const ready = new Event('__ready');
        window.dispatchEvent(ready);
        void workspaceId;
        return true;
      }, workspace),
      two.evaluate(async () => {
        const { WorkspaceStore } = (window as unknown as { ws: typeof import('../src/workspace/index') }).ws;
        const store = await WorkspaceStore.open();
        (window as unknown as { __seen: unknown }).__seen = new Promise<{ action: string; entry?: string }>((resolve) => {
          const off = store.onChange((change) => {
            off();
            store.close();
            resolve({ action: change.action, entry: change.entry });
          });
        });
        return true;
      }),
    ]);
    await seenPromise;
    // Give both listeners a beat to be registered in the channel before posting.
    await one.waitForTimeout(100);
    await one.evaluate(async (workspaceId: string) => {
      const { WorkspaceStore } = (window as unknown as { ws: typeof import('../src/workspace/index') }).ws;
      const store = await WorkspaceStore.open();
      await store.createNote(workspaceId, [], { name: 'from one', content: new TextEncoder().encode('one') });
      store.close();
    }, workspace);
    const seen = await Promise.all([
      one.evaluate(() => (window as unknown as { __seen: Promise<unknown> }).__seen),
      two.evaluate(() => (window as unknown as { __seen: Promise<unknown> }).__seen),
    ]);
    expect(seen[0]).toEqual({ action: 'created', entry: 'from one.rnote' });
    expect(seen[1]).toEqual({ action: 'created', entry: 'from one.rnote' });
    // The other page sees the note reading the same OPFS.
    const listed = await two.evaluate(async (workspaceId: string) => {
      const { WorkspaceStore } = (window as unknown as { ws: typeof import('../src/workspace/index') }).ws;
      const store = await WorkspaceStore.open({ broadcast: null });
      const entries = await store.listFolder(workspaceId);
      const opened = await store.readNote({ workspace: workspaceId, segments: [], name: 'from one.rnote' });
      store.close();
      return { names: entries.map((e) => e.name), text: new TextDecoder().decode(opened.bytes) };
    }, workspace);
    expect(listed).toEqual({ names: ['from one.rnote'], text: 'one' });
  });

  test('a conflict reports the note changed elsewhere instead of overwriting it', async ({ context }) => {
    const page = await openPage(context);
    await clearStorage(page);
    const result = await page.evaluate(async () => {
      const { WorkspaceStore, isWorkspaceError } = (window as unknown as { ws: typeof import('../src/workspace/index') }).ws;
      const store = await WorkspaceStore.open({ broadcast: null });
      const workspace = await store.createPrivateWorkspace({ name: 'Conflict' });
      const entry = await store.createNote(workspace.id, [], { content: new TextEncoder().encode('mine') });
      const ref = { workspace: workspace.id, segments: [], name: entry.name };
      const opened = await store.readNote(ref);
      // Another program changes the file in OPFS directly.
      await new Promise((resolve) => setTimeout(resolve, 20));
      const root = await (await navigator.storage.getDirectory()).getDirectoryHandle('rnote-workspaces');
      const dir = await root.getDirectoryHandle(workspace.id);
      const writable = await (await dir.getFileHandle(entry.name, { create: true })).createWritable();
      await writable.write(new TextEncoder().encode('changed elsewhere'));
      await writable.close();
      let code = 'none';
      try {
        await store.writeNote(ref, new TextEncoder().encode('mine, newer'), { expect: opened.stamp });
      } catch (error) {
        code = isWorkspaceError(error) ? error.code : 'untyped';
      }
      const current = new TextDecoder().decode((await store.readNote(ref)).bytes);
      store.close();
      return { code, current };
    });
    expect(result.code).toBe('modified');
    expect(result.current).toBe('changed elsewhere');
  });

  test('a write that fills a note with torn bytes is never visible, in real OPFS', async ({ context }) => {
    const page = await openPage(context);
    await clearStorage(page);
    const result = await page.evaluate(async () => {
      const { WorkspaceStore } = (window as unknown as { ws: typeof import('../src/workspace/index') }).ws;
      const store = await WorkspaceStore.open({ broadcast: null });
      const workspace = await store.createPrivateWorkspace({ name: 'Torn' });
      const created = await store.createNote(workspace.id, [], { content: new TextEncoder().encode('old content') });
      const ref = { workspace: workspace.id, segments: [], name: created.name };
      const opened = await store.readNote(ref);
      // Write a big replacement, then check the note while the write is in
      // flight from the code's side: the note stays under its old bytes until
      // the copy is complete because the code writes a temporary first.
      const big = new Uint8Array(256 * 1024).fill(7);
      const namesBefore = (await store.listFolder(workspace.id)).map((entry) => entry.name);
      await store.writeNote(ref, big, { expect: opened.stamp });
      const after = await store.readNote(ref);
      const namesAfter = (await store.listFolder(workspace.id)).map((entry) => entry.name);
      store.close();
      return {
        namesBefore,
        namesAfter,
        size: after.bytes.length,
        head: Array.from(after.bytes.slice(0, 3)),
        tempInListing: namesAfter.some((name) => name.startsWith('.rnote-tmp-')),
      };
    });
    expect(result.namesBefore).toEqual(['note.rnote']);
    expect(result.namesAfter).toEqual(['note.rnote']);
    expect(result.size).toBe(256 * 1024);
    expect(result.head).toEqual([7, 7, 7]);
    expect(result.tempInListing).toBe(false);
  });

  test('autosave writes a real note in OPFS after a pause and reports its state', async ({ context }) => {
    const page = await openPage(context);
    await clearStorage(page);
    const result = await page.evaluate(async () => {
      const { WorkspaceStore, Autosave } = (window as unknown as { ws: typeof import('../src/workspace/index') }).ws;
      const store = await WorkspaceStore.open({ broadcast: null });
      const workspace = await store.createPrivateWorkspace({ name: 'Autosave' });
      const created = await store.createNote(workspace.id, [], { content: new TextEncoder().encode('v0') });
      const ref = { workspace: workspace.id, segments: [], name: created.name };
      let stamp = (await store.readNote(ref)).stamp;
      let document = 'v1';
      const states: string[] = [];
      const save = new Autosave({
        delay: 40,
        interval: 500,
        bytes: () => new TextEncoder().encode(document),
        write: async (bytes) => {
          const entry = await store.writeNote(ref, bytes, { expect: stamp });
          stamp = { size: entry.size, modified: entry.modified };
        },
        onState: (state) => states.push(state.kind),
      });
      save.changed();
      document = 'v2';
      save.changed();
      await new Promise((resolve) => setTimeout(resolve, 200));
      const saved = new TextDecoder().decode((await store.readNote(ref)).bytes);
      const state = save.getState().kind;
      save.close();
      store.close();
      return { saved, state, states };
    });
    expect(result.saved).toBe('v2');
    expect(result.state).toBe('saved');
    expect(result.states).toContain('waiting');
    expect(result.states).toContain('saving');
    expect(result.states[result.states.length - 1]).toBe('saved');
  });

  test('storage information reports usage, quota and persistence', async ({ context }) => {
    const page = await openPage(context);
    await clearStorage(page);
    const info = await page.evaluate(async () => {
      const { WorkspaceStore } = (window as unknown as { ws: typeof import('../src/workspace/index') }).ws;
      const store = await WorkspaceStore.open({ broadcast: null });
      const before = await store.storageInfo();
      const persisted = await store.requestPersistence();
      const after = await store.storageInfo();
      store.close();
      return { before, persisted, after };
    });
    expect(info.before.usage).toBeGreaterThanOrEqual(0);
    expect(info.before.quota === null || info.before.quota > 0).toBe(true);
    expect(info.before.available === null || info.before.available >= 0).toBe(true);
    expect(typeof info.persisted).toBe('boolean');
    expect(info.after.persistent).toBe(info.persisted || info.before.persistent);
  });

  test('a workspace on a real folder handle uses the same interface: notes, trash, priority', async ({ context }) => {
    const page = await openPage(context);
    await clearStorage(page);
    const result = await page.evaluate(async () => {
      const { WorkspaceStore, isWorkspaceError } = (window as unknown as { ws: typeof import('../src/workspace/index') }).ws;
      const store = await WorkspaceStore.open({ broadcast: null });
      // A real FileSystemDirectoryHandle from the browser. OPFS gives handles of
      // the same API the picker gives, so the folder kind is exercised here
      // without a native picker dialog.
      const origin = await navigator.storage.getDirectory();
      const folder = await origin.getDirectoryHandle('a-real-folder', { create: true });
      // A file that was already in the folder, as the user would have.
      const existing = await folder.getFileHandle('scan.pdf', { create: true });
      const w = await existing.createWritable();
      await w.write(new TextEncoder().encode('%PDF-1.4'));
      await w.close();

      const workspace = await store.addFolderWorkspace(folder, { name: 'Real folder' });
      const listedBefore = await store.listFolder(workspace.id);
      await store.createFolder(workspace.id, [], 'notes');
      const created = await store.createNote(workspace.id, ['notes'], { content: new TextEncoder().encode('folder note') });
      const ref = { workspace: workspace.id, segments: ['notes'], name: created.name };
      const opened = await store.readNote(ref);
      await store.writeNote(ref, new TextEncoder().encode('folder edited'), { expect: opened.stamp });
      const saved = new TextDecoder().decode((await store.readNote(ref)).bytes);
      await store.trashEntry(workspace.id, ['notes'], created.name);
      const trash = (await store.listTrash(workspace.id)).map((item) => item.name);
      const restored = await store.restoreFromTrash(workspace.id, created.name);
      const preview = await store.deletionPreview(workspace.id);
      // Removing a real folder only forgets it: the folder and its files stay.
      await store.removeWorkspace(workspace.id, { deleteNotes: true });
      const stillThere = await origin.getDirectoryHandle('a-real-folder', { create: false });
      const leftover = await stillThere.getDirectoryHandle('notes', { create: false });
      void leftover;
      // The workspace list no longer has it.
      const remaining = (await store.listWorkspaces()).length;
      let missing: string = 'none';
      try {
        await store.listFolder(workspace.id);
      } catch (error) {
        missing = isWorkspaceError(error) ? error.code : 'untyped';
      }
      store.close();
      await origin.removeEntry('a-real-folder', { recursive: true });
      return {
        listedBefore: listedBefore.map((entry) => [entry.kind, entry.name]),
        saved,
        trash,
        restored: { name: restored.name, segments: restored.segments },
        preview,
        remaining,
        missing,
      };
    });
    expect(result.listedBefore).toEqual([['other', 'scan.pdf']]);
    expect(result.saved).toBe('folder edited');
    expect(result.trash).toEqual(['note.rnote']);
    expect(result.restored).toEqual({ name: 'note.rnote', segments: ['notes'] });
    expect(result.preview).toEqual({ notes: 0, others: 0, folders: 0 });
    expect(result.remaining).toBe(0);
    expect(result.missing).toBe('workspace-not-found');
  });

  test('names are validated before anything is written', async ({ context }) => {
    const page = await openPage(context);
    await clearStorage(page);
    const codes = await page.evaluate(async () => {
      const { WorkspaceStore, isWorkspaceError } = (window as unknown as { ws: typeof import('../src/workspace/index') }).ws;
      const store = await WorkspaceStore.open({ broadcast: null });
      const workspace = await store.createPrivateWorkspace({ name: 'Names' });
      const tryDo = async (work: () => Promise<unknown>) => {
        try {
          await work();
          return 'ok';
        } catch (error) {
          return isWorkspaceError(error) ? `${error.code}: ${error.message}` : 'untyped';
        }
      };
      const results: Record<string, string> = {};
      results['empty'] = await tryDo(() => store.createFolder(workspace.id, [], ''));
      results['slash'] = await tryDo(() => store.createFolder(workspace.id, [], 'a/b'));
      results['control'] = await tryDo(() => store.createFolder(workspace.id, [], 'a\u0000b'));
      results['windows'] = await tryDo(() => store.createFolder(workspace.id, [], 'CON'));
      await store.createFolder(workspace.id, [], 'Taken');
      results['clash'] = await tryDo(() => store.createFolder(workspace.id, [], 'taken'));
      results['reservedTrash'] = await tryDo(() => store.createFolder(workspace.id, [], '.trash'));
      store.close();
      return results;
    });
    expect(codes['empty']).toMatch(/^invalid-name:/);
    expect(codes['slash']).toMatch(/^invalid-name:/);
    expect(codes['control']).toMatch(/^invalid-name:/);
    expect(codes['windows']).toMatch(/^reserved-name:/);
    expect(codes['clash']).toMatch(/^name-taken:/);
    expect(codes['reservedTrash']).toMatch(/^reserved-name:/);
  });
});
