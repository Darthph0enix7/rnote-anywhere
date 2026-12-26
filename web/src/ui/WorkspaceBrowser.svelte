<script lang="ts">
  // The Workspace page of the sidebar, laid out like desktop Rnote
  // (crates/rnote-ui/data/ui/workspacebrowser.ui): a strip of notebooks at the
  // edge, the folder head with its path, and the file list. All actions go
  // through the storage layer in web/src/workspace.
  import { tick } from 'svelte';
  import {
    hasFolderAccess, isImportable, renamedTo, splitExtension,
    isWorkspaceError,
    type Workspace, type WorkspaceKind, type FolderEntry, type TrashItem, type SearchHit,
    type StorageInfo, type NotebookIconKey,
  } from '../workspace';
  import type { WorkspaceStore } from '../workspace';
  import { ui, toast, setPref } from './state.svelte';
  import { errorText, formatBytes } from './platform';
  import type { IconName } from './icons';
  import Menu, { type MenuEntry } from './Menu.svelte';
  import Icon from './Icon.svelte';
  import Dialog from './Dialog.svelte';
  import NotebookStrip from './notebooks/NotebookStrip.svelte';
  import NotebookDialog from './notebooks/NotebookDialog.svelte';
  import WorkspaceHead from './notebooks/WorkspaceHead.svelte';
  import FileRow from './notebooks/FileRow.svelte';
  import InlineName from './notebooks/InlineName.svelte';
  import { portal } from './notebooks/portal';
  import { isOpenNote } from './notebooks/notebook-model';

  interface NoteRef { workspace: string; segments: string[]; name: string }
  interface Props {
    store: WorkspaceStore | null;
    /** The note open in the active tab, to highlight its row. */
    openNote?: NoteRef | null;
    onOpenNote: (ref: NoteRef) => void;
    onFollowMove: (from: NoteRef, to: NoteRef) => void;
    onForgetEntry: (where: NoteRef) => void;
    onNewNote: () => void;
    /** Makes a note in this folder and opens it. */
    onCreateNote: (workspace: string, segments: string[]) => Promise<void>;
  }
  let { store, openNote = null, onOpenNote, onFollowMove, onForgetEntry, onNewNote, onCreateNote }: Props = $props();

  let workspaces = $state<Workspace[]>([]);
  let currentId = $state<string | null>(null);
  let segments = $state<string[]>([]);
  let entries = $state<FolderEntry[]>([]);
  let query = $state('');
  let hits = $state<SearchHit[]>([]);
  let searching = $state(false);
  let searchOpen = $state(false);
  let loadError = $state('');
  let storage = $state<StorageInfo | null>(null);
  let trashOpen = $state(false);
  let trash = $state<TrashItem[]>([]);
  let trashBusy = $state(false);
  let dropTarget = $state<string | null>(null);
  let overList = $state(false);
  let dragFrom = $state<{ segments: string[]; name: string } | null>(null);
  let booted = false;
  const folderAccess = hasFolderAccess();

  const current = $derived(workspaces.find((w) => w.id === currentId) ?? workspaces[0] ?? null);
  const primary = $derived(entries.filter((e) => e.kind !== 'other'));
  const others = $derived(entries.filter((e) => e.kind === 'other'));
  const needsPermission = $derived(current !== null && current.kind === 'folder' && (current.permission === 'prompt' || current.permission === 'denied'));
  const mayLoseNotes = $derived(storage !== null && !storage.persistent && current?.kind !== 'folder');

  // ---- Popups: menus, inline names and dialogs --------------------------------
  type Anchor = { left: number; top: number; right: number; bottom: number; x?: number; y?: number };
  type MenuState =
    | { kind: 'row'; entry: FolderEntry; anchor: Anchor }
    | { kind: 'folder'; anchor: Anchor };
  let menu = $state<MenuState | null>(null);
  let inline = $state<
    { kind: 'rename'; entry: FolderEntry; anchor: Anchor } | { kind: 'new-folder'; anchor: Anchor } | null
  >(null);
  let dialog = $state<
    | { kind: 'new' }
    | { kind: 'edit'; workspace: Workspace }
    | { kind: 'remove'; kindOf: WorkspaceKind; text: string }
    | null
  >(null);
  let inlineName = $state('');
  let inlineError = $state('');
  let inlineBusy = $state(false);
  let modalId: string | null = null;

  function closePopupModal(): void {
    if (modalId) { ui.closeModal(modalId); modalId = null; }
  }
  function popupModal(label: string, close: () => void): void {
    closePopupModal();
    modalId = ui.openModal({ kind: 'menu', label, restore: true, onEscape: close, onOutside: close });
  }
  function openMenu(m: MenuState): void {
    menu = m;
    popupModal('Menu', () => { menu = null; modalId = null; });
  }
  function closeMenu(): void { menu = null; closePopupModal(); }
  function openInline(i: NonNullable<typeof inline>): void {
    inline = i;
    modalId = ui.openModal({ kind: 'menu', label: i.kind === 'rename' ? 'Rename' : 'New Folder', restore: true, onEscape: closeInline, onOutside: closeInline });
  }
  function closeInline(): void { inline = null; closePopupModal(); }

  $effect(() => {
    const s = store;
    if (!s || booted) return;
    booted = true;
    void loadWorkspaces(s);
  });

  // A note saved to the notebook from the Save dialog (or by another window)
  // shows up in the list without navigating away and back.
  let reloadTimer: ReturnType<typeof setTimeout> | undefined;
  $effect(() => {
    const s = store;
    if (!s) return;
    const unsubscribe = s.onChange(() => {
      clearTimeout(reloadTimer);
      reloadTimer = setTimeout(() => {
        void loadWorkspaces(s, false).then(() => refreshTrash().catch(() => undefined));
      }, 150);
    });
    return () => {
      unsubscribe();
      clearTimeout(reloadTimer);
    };
  });

  async function loadWorkspaces(s: WorkspaceStore, pick = true): Promise<void> {
    try {
      const list = await s.listWorkspaces();
      workspaces = list;
      if (pick) {
        if (!currentId && list.length > 0) {
          const saved = ui.prefs.v.workspaceId;
          currentId = list.find((w) => w.id === saved)?.id ?? list[0]!.id;
        }
      } else if (currentId && !list.some((w) => w.id === currentId)) {
        currentId = list[0]?.id ?? null;
        segments = [];
      }
      await tick();
      await loadFolder();
      storage = await s.storageInfo().catch(() => null);
    } catch (e) {
      loadError = workspaceMessage(e);
    }
  }

  async function loadFolder(): Promise<void> {
    if (!store || !currentId) { entries = []; return; }
    try {
      loadError = '';
      // Like desktop, without files that can not be opened
      const all = await store.listFolder(currentId, segments);
      entries = all.filter((entry) => entry.kind !== 'other' || isImportable(entry.name));
    } catch (e) {
      if (isWorkspaceError(e, 'folder-not-found')) {
        segments = [];
        entries = await store.listFolder(currentId, []).catch(() => []);
        return;
      }
      loadError = workspaceMessage(e);
      entries = [];
    }
  }

  function workspaceMessage(e: unknown): string {
    if (isWorkspaceError(e)) return e.message;
    return errorText(e, 'Something went wrong.');
  }
  function toastError(e: unknown): void {
    loadError = workspaceMessage(e);
  }

  async function selectWorkspace(id: string): Promise<void> {
    currentId = id;
    segments = [];
    trashOpen = false;
    await loadFolder();
    setPref('workspaceId', id);
  }

  async function openFolder(name: string): Promise<void> {
    segments = [...segments, name];
    await loadFolder();
  }

  async function up(): Promise<void> {
    if (segments.length === 0) return;
    segments = segments.slice(0, -1);
    await loadFolder();
  }

  async function activate(entry: FolderEntry): Promise<void> {
    if (!currentId) return;
    if (entry.kind === 'folder') { await openFolder(entry.name); return; }
    onOpenNote({ workspace: currentId, segments: [...segments], name: entry.name });
  }

  function isOpen(entry: FolderEntry): boolean {
    return isOpenNote(openNote, currentId, segments, entry.name);
  }

  // ---- Search ------------------------------------------------------------
  let searchTimer: number | null = null;
  function onQueryInput(): void {
    if (searchTimer !== null) window.clearTimeout(searchTimer);
    searchTimer = window.setTimeout(() => { void runSearch(); }, 220);
  }
  async function runSearch(): Promise<void> {
    if (!store) return;
    const q = query.trim();
    if (q.length === 0) { hits = []; searching = false; return; }
    searching = true;
    try {
      hits = await store.search(q, currentId);
    } catch (e) {
      hits = [];
      toastError(e);
    } finally {
      searching = false;
    }
  }
  function toggleSearch(): void {
    searchOpen = !searchOpen;
    if (searchOpen) {
      trashOpen = false;
    } else {
      query = '';
      hits = [];
    }
  }

  // ---- Trash -------------------------------------------------------------
  async function refreshTrash(): Promise<void> {
    if (!store || !currentId) return;
    trash = await store.listTrash(currentId);
  }
  async function openTrash(): Promise<void> {
    if (!store || !currentId) return;
    trashOpen = true;
    searchOpen = false;
    query = '';
    hits = [];
    trashBusy = true;
    try {
      await refreshTrash();
    } catch (e) { toastError(e); } finally { trashBusy = false; }
  }
  async function restoreTrash(item: TrashItem): Promise<void> {
    if (!store || !currentId) return;
    try {
      await store.restoreFromTrash(currentId, item.name);
      await refreshTrash();
      await loadFolder();
    } catch (e) { toastError(e); }
  }
  async function deleteTrash(item: TrashItem): Promise<void> {
    if (!store || !currentId) return;
    try {
      await store.deleteFromTrash(currentId, item.name);
      await refreshTrash();
    } catch (e) { toastError(e); }
  }
  async function emptyTrash(): Promise<void> {
    if (!store || !currentId) return;
    try {
      await store.emptyTrash(currentId);
      trash = [];
    } catch (e) { toastError(e); }
  }

  // ---- Entry actions -----------------------------------------------------
  async function createNote(): Promise<void> {
    if (!store || !currentId) return;
    await onCreateNote(currentId, [...segments]);
    await loadFolder();
  }

  function startNewFolder(anchor: Anchor): void {
    inlineName = '';
    inlineError = '';
    openInline({ kind: 'new-folder', anchor });
  }
  async function createFolder(): Promise<void> {
    if (!store || !currentId || inline?.kind !== 'new-folder') return;
    const name = inlineName.trim();
    if (!name) return;
    inlineBusy = true;
    try {
      await store.createFolder(currentId, [...segments], name);
      closeInline();
      await loadFolder();
    } catch (e) {
      inlineError = workspaceMessage(e);
    } finally { inlineBusy = false; }
  }

  function startRename(entry: FolderEntry, anchor: Anchor): void {
    inlineName = entry.name;
    inlineError = '';
    openInline({ kind: 'rename', entry, anchor });
  }
  async function doRename(): Promise<void> {
    if (!store || !currentId || inline?.kind !== 'rename') return;
    const original = inline.entry;
    const name = original.name;
    const typed = inlineName.trim();
    if (!typed) return;
    const to = renamedTo(original, typed);
    if (to === name) { closeInline(); return; }
    inlineBusy = true;
    try {
      const made = await store.renameEntry(currentId, [...segments], name, to);
      closeInline();
      onFollowMove({ workspace: currentId, segments: [...segments], name }, { workspace: made.workspace, segments: [...made.segments], name: made.name });
      await loadFolder();
    } catch (e) {
      inlineError = workspaceMessage(e);
    } finally { inlineBusy = false; }
  }

  // ---- Notebooks ------------------------------------------------------------
  async function applyNotebook(fields: { name: string; color: string; icon: NotebookIconKey; kind: WorkspaceKind }): Promise<string | null> {
    if (!store || !dialog) return null;
    try {
      if (dialog.kind === 'new') {
        const made = fields.kind === 'folder'
          ? await store.addFolderWorkspace(undefined, { name: fields.name || undefined, color: fields.color, icon: fields.icon })
          : await store.createPrivateWorkspace({ name: fields.name || undefined, color: fields.color, icon: fields.icon });
        workspaces = await store.listWorkspaces();
        dialog = null;
        await selectWorkspace(made.id);
      } else if (dialog.kind === 'edit') {
        await store.updateWorkspace(dialog.workspace.id, { name: fields.name || undefined, color: fields.color, icon: fields.icon });
        workspaces = await store.listWorkspaces();
        dialog = null;
      }
      return null;
    } catch (e) {
      return workspaceMessage(e);
    }
  }
  function startNewWorkspace(): void {
    dialog = { kind: 'new' };
  }
  function startEditWorkspace(): void {
    if (!current) return;
    dialog = { kind: 'edit', workspace: { ...current } };
  }
  async function moveWorkspace(delta: -1 | 1): Promise<void> {
    if (!store || !current) return;
    const index = workspaces.findIndex((w) => w.id === current.id);
    const to = index + delta;
    if (to < 0 || to >= workspaces.length) return;
    try {
      await store.reorderWorkspace(current.id, to);
      workspaces = await store.listWorkspaces();
    } catch (e) { toastError(e); }
  }
  async function reorderWorkspace(id: string, to: number): Promise<void> {
    if (!store) return;
    try {
      await store.reorderWorkspace(id, to);
      workspaces = await store.listWorkspaces();
    } catch (e) { toastError(e); }
  }
  async function askRemoveWorkspace(): Promise<void> {
    if (!store || !current || workspaces.length <= 1) return;
    const preview = await store.deletionPreview(current.id).catch(() => null);
    const text = preview && current.kind === 'private'
      ? `This removes "${current.name}" and its ${preview.notes} notes, ${preview.folders} folders and ${preview.others} other files. This cannot be undone.`
      : `This removes "${current.name}" from the list. The folder on the computer stays as it is.`;
    dialog = { kind: 'remove', kindOf: current.kind, text };
  }
  async function removeWorkspace(kindOf: WorkspaceKind): Promise<void> {
    if (!store || !current) return;
    try {
      await store.removeWorkspace(current.id, { deleteNotes: kindOf === 'private' });
      workspaces = await store.listWorkspaces();
      dialog = null;
      if (workspaces[0]) await selectWorkspace(workspaces[0].id);
      else { currentId = null; entries = []; }
    } catch (e) { loadError = workspaceMessage(e); dialog = null; }
  }
  async function requestPermission(w: Workspace): Promise<void> {
    if (!store) return;
    try {
      const permission = await store.requestWorkspacePermission(w.id);
      workspaces = await store.listWorkspaces();
      if (permission === 'granted') await loadFolder();
    } catch (e) { loadError = workspaceMessage(e); }
  }

  async function duplicate(entry: FolderEntry): Promise<void> {
    if (!store || !currentId) return;
    try {
      await store.duplicateEntry(currentId, [...segments], entry.name);
      await loadFolder();
    } catch (e) { toastError(e); }
  }
  async function moveToTrash(entry: FolderEntry): Promise<void> {
    if (!store || !currentId) return;
    try {
      await store.trashEntry(currentId, [...segments], entry.name);
      onForgetEntry({ workspace: currentId, segments: [...segments], name: entry.name });
      await loadFolder();
    } catch (e) { toastError(e); }
  }
  async function makePermanent(): Promise<void> {
    if (!store) return;
    try {
      await store.requestPersistence();
      storage = await store.storageInfo().catch(() => null);
      toast('The browser will keep the notes on this device.');
    } catch (e) { toastError(e); }
  }

  function iconFor(entry: FolderEntry): IconName {
    if (entry.kind === 'folder') return 'folder';
    const n = entry.name.toLowerCase();
    if (n.endsWith('.rnote')) return 'note';
    if (n.endsWith('.pdf')) return 'pdf';
    if (n.endsWith('.xopp') || n.endsWith('.xournal')) return 'xopp';
    if (n.endsWith('.svg') || n.endsWith('.png') || n.endsWith('.jpg') || n.endsWith('.jpeg')) return 'image';
    if (n.endsWith('.txt')) return 'text';
    return 'file';
  }

  // ---- Menus ----------------------------------------------------------------
  // The desktop's file row menu (crates/rnote-ui/data/ui/filerow.ui), without
  // 'Open in Default App', which a browser can not do.
  function rowMenuEntries(entry: FolderEntry, anchor: Anchor): MenuEntry[] {
    return [
      { id: 'entry-open-' + entry.name, label: 'Open', icon: 'open', run: () => void activate(entry) },
      { id: 'entry-rename-' + entry.name, label: 'Rename', icon: 'rename', run: () => startRename(entry, anchor) },
      { id: 'entry-duplicate-' + entry.name, label: 'Duplicate', icon: 'duplicate', run: () => void duplicate(entry) },
      { id: 'sep-' + entry.name, separator: true },
      { id: 'entry-trash-' + entry.name, label: 'Move to Trash', icon: 'trash', danger: true, run: () => void moveToTrash(entry) },
    ];
  }
  // The desktop's folder menu (workspacebrowser.ui) plus what the web has:
  // search, trash and storage.
  function folderMenuEntries(anchor: Anchor): MenuEntry[] {
    const list: MenuEntry[] = [
      { id: 'new-note', label: 'New Note', icon: 'new', run: () => void createNote() },
      { id: 'new-folder', label: 'New Folder', icon: 'folder', run: () => startNewFolder(anchor) },
      { id: 'sep-folder-1', separator: true },
      { id: 'folder-menu-search', label: searchOpen ? 'Close Search' : 'Search Notes', icon: 'search', run: toggleSearch },
      { id: 'open-trash', label: 'Trash', icon: 'trash', run: () => void openTrash() },
    ];
    if (storage) {
      list.push({ id: 'sep-folder-2', separator: true });
      list.push({ id: 'storage-info', label: `${formatBytes(storage.usage)} used${storage.quota ? ` of ${formatBytes(storage.quota)}` : ''}`, icon: 'info', disabled: true, run: () => undefined });
      if (!storage.persistent) {
        list.push({ id: 'folder-menu-persist', label: 'Keep on this device', icon: 'lock', run: () => void makePermanent() });
      }
    }
    return list;
  }

  // ---- Drag and drop of entries --------------------------------------------
  /** A drag that ended or was dropped anywhere: no list or row stays highlighted, and the next drop starts clean. */
  function clearDrag(): void {
    dropTarget = null;
    overList = false;
    dragFrom = null;
  }
  /** The drag left the file list: nothing in it is a target any more. */
  function onListDragLeave(e: DragEvent): void {
    // Chromium reports relatedTarget as null for drag events, so decide by
    // where the pointer is: a drag that moves onto one of the list's own rows
    // has not left the list.
    const list = e.currentTarget as HTMLElement | null;
    if (list) {
      const r = list.getBoundingClientRect();
      if (e.clientX >= r.left && e.clientX <= r.right && e.clientY >= r.top && e.clientY <= r.bottom) return;
    }
    // The drag goes on and may come back
    dropTarget = null;
    overList = false;
  }
  function onDragStart(e: DragEvent, entry: FolderEntry): void {
    dropTarget = null;
    dragFrom = { segments: [...segments], name: entry.name };
    e.dataTransfer?.setData('text/x-rnote-entry', entry.name);
    // A note dragged onto the page opens there (App.svelte reads this type).
    if (currentId && entry.kind !== 'folder') {
      e.dataTransfer?.setData('application/x-rnote-note', JSON.stringify({ workspace: currentId, segments: [...segments], name: entry.name }));
    }
    if (e.dataTransfer) e.dataTransfer.effectAllowed = 'move';
  }
  async function onDropOn(name: string | null): Promise<void> {
    if (!store || !currentId || !dragFrom) { dragFrom = null; return; }
    const from = dragFrom;
    dragFrom = null;
    if (from.name === name && JSON.stringify(from.segments) === JSON.stringify(segments)) return;
    try {
      const moved = await store.moveEntry(
        { workspace: currentId, segments: from.segments, name: from.name },
        { workspace: currentId, segments: name === null ? [...segments] : [...segments, name] },
      );
      onFollowMove({ workspace: currentId, segments: from.segments, name: from.name }, { workspace: moved.workspace, segments: [...moved.segments], name: moved.name });
      await loadFolder();
    } catch (e) { toastError(e); }
  }
  function allowDrop(e: DragEvent, name: string | null): void {
    if (!dragFrom) return;
    e.preventDefault();
    // Otherwise the list behind a folder takes over as the target
    e.stopPropagation();
    dropTarget = name;
    overList = true;
  }

</script>

<!-- A drag that ends or drops outside the list (on the page, in another window) must not leave the list highlighted. -->
<svelte:window ondragend={() => clearDrag()} ondrop={() => clearDrag()} />

<div class="wb" data-testid="workspace-browser">
  {#if !store}
    <div class="wb-msg">The notebook storage is not available in this browser. Notes from the computer still work.</div>
  {:else}
    <div class="wb-grid">
      <NotebookStrip
        {workspaces}
        currentId={current?.id ?? null}
        onSelect={(id) => void selectWorkspace(id)}
        onMove={(delta) => void moveWorkspace(delta)}
        onReorder={(id, to) => void reorderWorkspace(id, to)}
        onAdd={startNewWorkspace}
        onRemove={() => void askRemoveWorkspace()}
        onEdit={startEditWorkspace}
      />

      <div class="wb-main">
        <WorkspaceHead
          name={current?.name ?? ''}
          {segments}
          canUp={segments.length > 0}
          onUp={() => void up()}
          onMenu={(anchor) => openMenu({ kind: 'folder', anchor })}
        />

        {#if needsPermission && current}
          <div class="wb-notice" role="status" data-testid="permission-notice">
            <span class="notice-ic"><Icon name="lock" size={16} /></span>
            <div class="notice-text">
              <span class="notice-title">This folder on the computer is locked</span>
              <span class="notice-sub">The browser needs your permission to read and write its notes again.</span>
            </div>
            <button class="pill suggested" type="button" data-testid="workspace-permission" onclick={() => void requestPermission(current)}>Allow Access</button>
          </div>
        {/if}

        {#if mayLoseNotes && !needsPermission}
          <div class="wb-notice" role="status" data-testid="storage-warning">
            <span class="notice-ic"><Icon name="warning" size={16} /></span>
            <div class="notice-text">
              <span class="notice-title">The browser may clear these notes</span>
              <span class="notice-sub">If space runs low, this browser can delete notes kept only in this browser.</span>
            </div>
            <button class="pill" type="button" data-testid="persist-request" onclick={() => void makePermanent()}>Keep on this device</button>
          </div>
        {/if}

        {#if searchOpen}
          <div class="wb-search">
            <span class="search-ic"><Icon name="search" size={16} /></span>
            <input
              class="input search-input"
              type="search"
              placeholder="Search notes"
              aria-label="Search notes"
              data-testid="workspace-search"
              bind:value={query}
              oninput={onQueryInput}
            />
            <button class="icon-btn" type="button" aria-label="Close search" title="Close search" data-testid="workspace-search-close" onclick={toggleSearch}><Icon name="close" size={16} /></button>
          </div>
        {/if}

        {#if loadError}
          <div class="wb-msg wb-error" role="alert">{loadError}</div>
        {/if}

        {#if trashOpen}
          <div class="wb-list" role="list" aria-label="Trash" data-testid="trash-list">
            <div class="list-head">
              <button class="text-btn" type="button" data-testid="trash-close" onclick={() => (trashOpen = false)}><Icon name="left" size={16} /> Back</button>
              <span class="list-title">Trash</span>
              <button class="text-btn" type="button" data-testid="trash-empty" disabled={trashBusy || trash.length === 0} onclick={() => void emptyTrash()}>Empty Trash</button>
            </div>
            {#if trashBusy}<div class="wb-msg">Loading…</div>{/if}
            {#if !trashBusy && trash.length === 0}<div class="wb-msg">The trash is empty.</div>{/if}
            {#each trash as item (item.name)}
              <div class="trash-row" role="listitem">
                <span class="row-ic"><Icon name="trash" size={18} /></span>
                <span class="row-main">
                  <span class="row-name" title={item.name}>{item.name}</span>
                  <span class="row-sub">{item.kind === 'folder' ? 'Folder' : formatBytes(item.size)}</span>
                </span>
                <span class="row-actions">
                  <button class="round" type="button" aria-label="Put {item.name} back" title="Put back" data-testid="trash-restore" onclick={() => void restoreTrash(item)}><Icon name="fresh" size={16} /></button>
                  <button class="round" type="button" aria-label="Delete {item.name} for good" title="Delete for good" data-testid="trash-delete" onclick={() => void deleteTrash(item)}><Icon name="close" size={16} /></button>
                </span>
              </div>
            {/each}
          </div>
        {:else if query.trim().length > 0}
          <div class="wb-list" role="list" aria-label="Search results" data-testid="search-results">
            {#if searching}<div class="wb-msg">Searching…</div>{/if}
            {#if !searching && hits.length === 0}<div class="wb-msg">Nothing found.</div>{/if}
            {#each hits as hit (hit.workspace + '/' + hit.segments.join('/') + '/' + hit.entry.name)}
              <button
                class="search-hit"
                type="button"
                data-testid="search-hit"
                onclick={() => onOpenNote({ workspace: hit.workspace, segments: [...hit.segments], name: hit.entry.name })}
              >
                <span class="row-ic"><Icon name={hit.entry.kind === 'folder' ? 'folder' : iconFor({ ...hit.entry, workspace: hit.workspace, segments: [] })} size={18} /></span>
                <span class="row-main"><span class="row-name" title={hit.entry.name}>{hit.entry.name}</span><span class="row-sub">{hit.segments.join(' / ') || '/'}</span></span>
              </button>
            {/each}
          </div>
        {:else}
          <div
            class="wb-list"
            class:droptarget={overList && dropTarget === null && dragFrom !== null}
            role="list"
            aria-label="Files"
            data-testid="file-list"
            ondragover={(e) => allowDrop(e, null)}
            ondragleave={onListDragLeave}
            ondrop={(e) => { e.preventDefault(); dropTarget = null; void onDropOn(null); }}
          >
            {#if entries.length === 0}
              <div class="wb-msg">This folder is empty.
                <button class="text-btn" type="button" data-testid="empty-new-note" onclick={onNewNote}>Make a note in a new tab</button>
              </div>
            {/if}
            {#each primary as entry (entry.name)}
              {@render entryRow(entry)}
            {/each}
            {#if others.length > 0}
              <div class="list-sep" role="separator" aria-hidden="true"></div>
              {#each others as entry (entry.name)}
                {@render entryRow(entry)}
              {/each}
            {/if}
          </div>
        {/if}
      </div>
    </div>
  {/if}
</div>

{#snippet entryRow(entry: FolderEntry)}
  <FileRow
    {entry}
    icon={iconFor(entry)}
    open={isOpen(entry)}
    droptarget={dropTarget === entry.name}
    onActivate={() => void activate(entry)}
    onMenu={(anchor) => openMenu({ kind: 'row', entry, anchor })}
    onDragStart={(e) => onDragStart(e, entry)}
    onDragOver={(e) => { if (entry.kind === 'folder') allowDrop(e, entry.name); }}
    onDragLeave={() => {
      // Chromium fires dragleave on every child boundary with relatedTarget
      // null, so the row does not clear its highlight here: the list's own
      // dragleave clears the drag when the pointer really leaves the list.
    }}
    onDrop={(e) => { if (entry.kind !== 'folder') return; e.preventDefault(); dropTarget = null; void onDropOn(entry.name); }}
  />
{/snippet}

<!-- Menus, pop-ups and dialogs live at the end of <body> so they paint above
     the tool bar whichever stacking context the sidebar has. -->
<!-- The outer element stays here. Svelte removes a component from its first to its last
     element, and would remove what follows in the sidebar if the last one had moved away. -->
<div hidden>
<div class="wb-overlays" use:portal>
{#if menu?.kind === 'row'}
  {@const rowMenu = menu}
  <Menu
    title={'Menu for ' + rowMenu.entry.name}
    entries={rowMenuEntries(rowMenu.entry, rowMenu.anchor)}
    x={rowMenu.anchor.x ?? rowMenu.anchor.right}
    y={rowMenu.anchor.y ?? rowMenu.anchor.bottom}
    width={224}
    testId="notebook-row-menu"
    onClose={closeMenu}
  />
{:else if menu?.kind === 'folder'}
  {@const anchor = menu.anchor}
  <Menu
    title="Folder actions"
    entries={folderMenuEntries(anchor)}
    x={anchor.right - 260}
    y={anchor.bottom + 4}
    width={260}
    testId="workspace-folder-menu"
    onClose={closeMenu}
  />
{/if}

{#if inline?.kind === 'rename'}
  {@const entry = inline.entry}
  <InlineName
    title="Rename"
    label="New name"
    bind:value={inlineName}
    confirmLabel="Rename"
    anchor={inline.anchor}
    selectFirst={entry.kind === 'folder' ? 0 : splitExtension(entry.name).stem.length}
    inputTestId="rename-input"
    confirmTestId="rename-apply"
    error={inlineError}
    busy={inlineBusy}
    onConfirm={() => void doRename()}
    onCancel={closeInline}
  >
    <span class="pop-hint">{entry.kind === 'folder' ? 'A folder in this folder.' : 'The name keeps its extension.'}</span>
  </InlineName>
{:else if inline?.kind === 'new-folder'}
  <InlineName
    title="New Folder"
    label="Folder Name"
    bind:value={inlineName}
    placeholder="Folder"
    confirmLabel="Create"
    anchor={inline.anchor}
    inputTestId="new-folder-name"
    confirmTestId="new-folder-create"
    error={inlineError}
    busy={inlineBusy}
    onConfirm={() => void createFolder()}
    onCancel={closeInline}
  />
{/if}

{#if dialog?.kind === 'new'}
  <NotebookDialog
    mode="new"
    hasFolderAccess={folderAccess}
    onApply={applyNotebook}
    onCancel={() => (dialog = null)}
  />
{:else if dialog?.kind === 'edit'}
  {@const ws = dialog.workspace}
  <NotebookDialog
    mode="edit"
    workspace={ws}
    hasFolderAccess={folderAccess}
    onApply={applyNotebook}
    onCancel={() => (dialog = null)}
  />
{:else if dialog?.kind === 'remove'}
  {@const text = dialog.text}
  {@const kindOf = dialog.kindOf}
  <Dialog id="remove-workspace-dialog" alert title={'Remove ' + (current?.name ?? 'Notebook')} onEscape={() => (dialog = null)}>
    <p data-testid="remove-workspace-text">{text}</p>
    {#snippet actions()}
      <button class="pill" type="button" data-autofocus onclick={() => (dialog = null)}>Cancel</button>
      <button class="pill destructive" type="button" data-testid="remove-workspace-confirm" onclick={() => void removeWorkspace(kindOf)}>Remove</button>
    {/snippet}
  </Dialog>
{/if}
</div>
</div>

<style>
  .wb { display: flex; flex-direction: column; height: 100%; min-height: 0; min-width: 0; }
  .wb-grid { display: grid; grid-template-columns: 47px minmax(0, 1fr); flex: 1 1 auto; min-height: 0; height: 100%; }
  .wb-main { display: flex; flex-direction: column; min-width: 0; min-height: 0; height: 100%; }
  .wb-msg { padding: 12px 14px; color: var(--text-dim); font-size: 0.86rem; }
  .wb-error { color: var(--danger); }
  .wb-notice {
    display: flex; flex-wrap: wrap; align-items: center; gap: 8px 10px; margin: 0 8px 6px; padding: 8px 10px;
    border-radius: var(--radius-control); background: var(--danger-soft);
    color: var(--text); flex: 0 0 auto;
  }
  .notice-ic { display: inline-flex; color: var(--danger); flex: 0 0 auto; }
  .notice-text { display: flex; flex-direction: column; gap: 1px; min-width: 0; flex: 1 1 190px; }
  .notice-title { font-size: 0.82rem; font-weight: 700; }
  .notice-sub { font-size: 0.76rem; color: var(--text-dim); }
  .wb-notice .pill { flex: 0 0 auto; margin-left: auto; padding: 4px 10px; }
  .wb-search { display: flex; align-items: center; gap: 4px; padding: 2px 8px 6px; position: relative; flex: 0 0 auto; }
  .search-ic { position: absolute; left: 16px; color: var(--text-dim); display: inline-flex; pointer-events: none; }
  .search-input { flex: 1; padding-left: 30px; min-width: 0; }
  .wb-list { flex: 1; min-height: 0; overflow: auto; padding: 0 6px 8px; display: flex; flex-direction: column; gap: 0; }
  .wb-list.droptarget { background: var(--accent-soft); outline: 1px dashed var(--accent); }
  .list-head { display: flex; align-items: center; gap: 8px; padding: 2px 2px 4px; }
  .list-title { flex: 1; font-size: 0.82rem; font-weight: 700; text-align: center; }
  .list-sep { height: 1px; margin: 4px 8px; background: var(--border-soft); flex: 0 0 auto; }
  .trash-row { display: flex; align-items: center; gap: 10px; min-height: 44px; padding: 0 4px 0 12px; border-radius: 6px; }
  .trash-row:hover { background: var(--hover); }
  .row-ic { display: inline-flex; color: var(--text-dim); flex: 0 0 auto; }
  .row-main { display: flex; flex-direction: column; min-width: 0; flex: 1; }
  .row-name { font-size: 0.88rem; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .row-sub { font-size: 0.74rem; color: var(--text-dim); }
  .row-actions { display: flex; align-items: center; gap: 2px; }
  .search-hit { display: flex; align-items: center; gap: 10px; min-height: 44px; padding: 4px 10px; border: 0; border-radius: 6px; background: transparent; color: var(--text); font: inherit; text-align: left; cursor: pointer; }
  .search-hit:hover { background: var(--hover); }
  .pop-hint { font-size: 0.78rem; color: var(--text-dim); }
  @media (max-width: 320px) {
    .wb-grid { grid-template-columns: 42px minmax(0, 1fr); }
  }
</style>
