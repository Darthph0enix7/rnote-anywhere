<script lang="ts">
  // The workspace browser: the notebooks bar, the folder path, the file list,
  // the search and the trash. All actions go through the storage layer.
  import { tick } from 'svelte';
  import { isImportable, renamedTo, splitExtension } from '../workspace';
  import {
    isWorkspaceError, type Workspace, type WorkspaceIcon, type FolderEntry, type TrashItem, type SearchHit,
    type StorageInfo, WORKSPACE_ICONS,
  } from '../workspace';
  import type { WorkspaceStore } from '../workspace';
  import { ui } from './state.svelte';
  import { errorText, formatBytes } from './platform';
  import { setPref } from './state.svelte';
  import type { IconName } from './icons';
  import Icon from './Icon.svelte';
  import Dialog from './Dialog.svelte';

  interface Props {
    store: WorkspaceStore | null;
    onOpenNote: (ref: { workspace: string; segments: string[]; name: string }) => void;
    onFollowMove: (from: { workspace: string; segments: string[]; name: string }, to: { workspace: string; segments: string[]; name: string }) => void;
    onForgetEntry: (where: { workspace: string; segments: string[]; name: string }) => void;
    onNewNote: () => void;
  }
  let { store, onOpenNote, onFollowMove, onForgetEntry, onNewNote }: Props = $props();

  let workspaces = $state<Workspace[]>([]);
  let currentId = $state<string | null>(null);
  let segments = $state<string[]>([]);
  let entries = $state<FolderEntry[]>([]);
  let query = $state('');
  let hits = $state<SearchHit[]>([]);
  let searching = $state(false);
  let loadError = $state('');
  let storage = $state<StorageInfo | null>(null);
  let trashOpen = $state(false);
  let trash = $state<TrashItem[]>([]);
  let trashBusy = $state(false);
  let editing = $state<{ kind: 'rename'; name: string; entry: FolderEntry } | { kind: 'new-folder' } | { kind: 'edit-workspace' } | { kind: 'new-workspace' } | { kind: 'remove-workspace'; text: string } | null>(null);
  let editName = $state('');
  let editColor = $state('#3584e4');
  let editIcon = $state<WorkspaceIcon>('folder');
  let editError = $state('');
  let dropTarget = $state<string | null>(null);
  let dragFrom = $state<{ segments: string[]; name: string } | null>(null);
  let booted = false;

  const current = $derived(workspaces.find((w) => w.id === currentId) ?? workspaces[0] ?? null);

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
      reloadTimer = setTimeout(() => void loadFolder().then(() => void refreshTrash().catch(() => undefined)), 150);
    });
    return () => {
      unsubscribe();
      clearTimeout(reloadTimer);
    };
  });

  async function loadWorkspaces(s: WorkspaceStore): Promise<void> {
    try {
      workspaces = await s.listWorkspaces();
      if (!currentId && workspaces.length > 0) {
        const saved = ui.prefs.v.workspaceId;
        currentId = workspaces.find((w) => w.id === saved)?.id ?? workspaces[0]!.id;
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
  function toastError(e: unknown): void {
    loadError = workspaceMessage(e);
  }

  // ---- Trash -------------------------------------------------------------
  async function refreshTrash(): Promise<void> {
    if (!store || !currentId) return;
    trash = await store.listTrash(currentId);
  }
  async function openTrash(): Promise<void> {
    if (!store || !currentId) return;
    trashOpen = true;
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
    try {
      const entry = await store.createNote(currentId, [...segments], {});
      await loadFolder();
      onOpenNote({ workspace: currentId, segments: [...segments], name: entry.name });
    } catch (e) { toastError(e); }
  }

  function startNewFolder(): void {
    editName = '';
    editError = '';
    editing = { kind: 'new-folder' };
  }
  async function createFolder(): Promise<void> {
    if (!store || !currentId) return;
    const name = editName.trim();
    if (!name) return;
    try {
      await store.createFolder(currentId, [...segments], name);
      editing = null;
      await loadFolder();
    } catch (e) {
      editError = workspaceMessage(e);
    }
  }

  function startRename(entry: FolderEntry): void {
    editName = entry.name;
    editError = '';
    editing = { kind: 'rename', name: entry.name, entry };
    // Only the name is selected, so that typing does not replace the extension
    const end = entry.kind === 'folder' ? entry.name.length : splitExtension(entry.name).stem.length;
    void tick().then(() => document.querySelector<HTMLInputElement>('#rename-field')?.setSelectionRange(0, end));
  }
  async function doRename(name: string): Promise<void> {
    if (!store || !currentId || editing?.kind !== 'rename') return;
    const typed = editName.trim();
    if (!typed) return;
    const to = renamedTo(editing.entry, typed);
    if (to === name) { editing = null; return; }
    try {
      const made = await store.renameEntry(currentId, [...segments], name, to);
      onFollowMove({ workspace: currentId, segments: [...segments], name }, { workspace: made.workspace, segments: [...made.segments], name: made.name });
      editing = null;
      await loadFolder();
    } catch (e) {
      editError = workspaceMessage(e);
    }
  }

  function startNewWorkspace(): void {
    editName = '';
    editError = '';
    editColor = '#3584e4';
    editIcon = 'folder';
    editing = { kind: 'new-workspace' };
  }
  async function createWorkspace(): Promise<void> {
    if (!store) return;
    try {
      const made = await store.createPrivateWorkspace({ name: editName.trim() || undefined, color: editColor, icon: editIcon });
      workspaces = await store.listWorkspaces();
      editing = null;
      await selectWorkspace(made.id);
    } catch (e) { editError = workspaceMessage(e); }
  }
  function startEditWorkspace(): void {
    if (!current) return;
    editName = current.name;
    editColor = current.color;
    editIcon = current.icon;
    editError = '';
    editing = { kind: 'edit-workspace' };
  }
  async function saveWorkspace(): Promise<void> {
    if (!store || !current) return;
    try {
      await store.updateWorkspace(current.id, { name: editName.trim() || undefined, color: editColor, icon: editIcon });
      workspaces = await store.listWorkspaces();
      editing = null;
    } catch (e) { editError = workspaceMessage(e); }
  }
  async function moveWorkspace(delta: number): Promise<void> {
    if (!store || !current) return;
    const index = workspaces.findIndex((w) => w.id === current.id);
    const to = index + delta;
    if (to < 0 || to >= workspaces.length) return;
    try {
      await store.reorderWorkspace(current.id, to);
      workspaces = await store.listWorkspaces();
    } catch (e) { toastError(e); }
  }
  async function askRemoveWorkspace(): Promise<void> {
    if (!store || !current || workspaces.length <= 1) return;
    const preview = await store.deletionPreview(current.id).catch(() => null);
    const text = preview && current.kind === 'private'
      ? `This removes "${current.name}" and its ${preview.notes} notes, ${preview.folders} folders and ${preview.others} other files. This cannot be undone.`
      : `This removes "${current.name}" from the list. The folder on the computer stays as it is.`;
    editing = { kind: 'remove-workspace', text };
  }
  async function removeWorkspace(kind: Workspace['kind']): Promise<void> {
    if (!store || !current) return;
    try {
      await store.removeWorkspace(current.id, { deleteNotes: kind === 'private' });
      workspaces = await store.listWorkspaces();
      editing = null;
      if (workspaces[0]) await selectWorkspace(workspaces[0].id);
      else { currentId = null; entries = []; }
    } catch (e) { editError = workspaceMessage(e); }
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

  /** The 51 notebook icons of the desktop, mapped to the icons of this interface. */
  const WS_ICONS: Record<string, string> = {
    folder: 'folder', document: 'note', book: 'stack', bookmark: 'file', star: 'star', heart: 'heart',
    home: 'folder', work: 'folder', school: 'stack', science: 'star', math: 'plus', language: 'text',
    music: 'play', art: 'palette', camera: 'image', video: 'play', image: 'image', drawing: 'brush',
    writing: 'pen', reading: 'text', recipe: 'stack', shopping: 'stack', travel: 'globe', flight: 'globe',
    car: 'move', bike: 'move', map: 'globe', compass: 'compass', globe: 'globe', flag: 'file',
    calendar: 'note', clock: 'play', alarm: 'play', task: 'check', check: 'check', note: 'note',
    memo: 'note', library: 'stack', code: 'code', terminal: 'terminal', database: 'stack', cloud: 'cloud',
    download: 'download', upload: 'upload', lock: 'lock', key: 'lock', settings: 'gear', tool: 'tools',
    lightbulb: 'star', ideas: 'star', chat: 'text',
  };
  function workspaceIcon(icon: string): IconName {
    return (WS_ICONS[icon] ?? 'folder') as IconName;
  }

  // ---- Drag and drop of entries --------------------------------------------
  /** A drag that ended or was dropped anywhere: no list or row stays highlighted, and the next drop starts clean. */
  function clearDrag(): void {
    dropTarget = null;
    dragFrom = null;
  }
  /** The drag left the file list: nothing in it is a target any more. */
  function onListDragLeave(e: DragEvent): void {
    const next = e.relatedTarget as Node | null;
    const list = e.currentTarget as HTMLElement | null;
    if (list && next && list.contains(next)) return;
    clearDrag();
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
    dropTarget = name;
  }
</script>

<!-- A drag that ends or drops outside the list (on the page, in another window) must not leave the list highlighted. -->
<svelte:window ondragend={() => clearDrag()} ondrop={() => clearDrag()} />

<div class="wb" data-testid="workspace-browser">
  {#if !store}
    <div class="wb-msg">The notebook storage is not available in this browser. Notes from the computer still work.</div>
  {:else}
    <!-- Notebooks -->
    <div class="ws-bar" aria-label="Notebooks" data-testid="workspace-list">
      <div class="ws-rows" role="listbox" aria-label="Notebooks">
        {#each workspaces as w (w.id)}
          <button
            class="ws-row"
            class:on={w.id === currentId}
            type="button"
            role="option"
            aria-selected={w.id === currentId}
            data-testid="workspace-{w.id}"
            onclick={() => void selectWorkspace(w.id)}
          >
            <span class="ws-ic" style="--ws-color: {w.color}"><Icon name={workspaceIcon(w.icon)} size={16} /></span>
            <span class="ws-name">{w.name}</span>
            {#if w.kind === 'folder'}<span class="ws-kind" title="A folder on the computer"><Icon name="folderOpen" size={14} /></span>{/if}
            {#if w.permission === 'prompt' || w.permission === 'denied'}<span class="ws-kind" title="The browser needs permission for this folder again"><Icon name="lock" size={14} /></span>{/if}
          </button>
        {/each}
      </div>
      <div class="ws-actions">
        <button class="icon-btn" type="button" aria-label="Add notebook" title="Add notebook" data-testid="workspace-add" onclick={startNewWorkspace}><Icon name="plus" size={18} /></button>
        <button class="icon-btn" type="button" aria-label="Edit notebook" title="Edit notebook" data-testid="workspace-edit" onclick={startEditWorkspace} disabled={!current}><Icon name="pencil" size={18} /></button>
        <button class="icon-btn" type="button" aria-label="Move notebook up" title="Move notebook up" data-testid="workspace-up" onclick={() => void moveWorkspace(-1)} disabled={!current}><Icon name="arrowUp" size={18} /></button>
        <button class="icon-btn" type="button" aria-label="Move notebook down" title="Move notebook down" data-testid="workspace-down" onclick={() => void moveWorkspace(1)} disabled={!current}><Icon name="arrowDown" size={18} /></button>
        <button class="icon-btn" type="button" aria-label="Remove notebook" title="Remove notebook" data-testid="workspace-remove" onclick={() => void askRemoveWorkspace()} disabled={!current || workspaces.length <= 1}><Icon name="trash" size={18} /></button>
      </div>
      {#if current && (current.permission === 'prompt' || current.permission === 'denied')}
        <button class="btn" type="button" data-testid="workspace-permission" onclick={() => void requestPermission(current)}>Allow access to this folder</button>
      {/if}
    </div>

    <!-- Current folder -->
    <div class="wb-dir">
      <button class="icon-btn" type="button" aria-label="Folder up" title="Folder up" data-testid="folder-up" disabled={segments.length === 0} onclick={() => void up()}><Icon name="upLevel" size={18} /></button>
      <span class="wb-path" data-testid="folder-path">{current?.name ?? ''}{#if segments.length > 0}<span class="muted"> / {segments.join(' / ')}</span>{/if}</span>
      <button class="icon-btn" type="button" aria-label="New note" title="New note" data-testid="new-note" onclick={() => void createNote()}><Icon name="new" size={18} /></button>
      <button class="icon-btn" type="button" aria-label="New folder" title="New folder" data-testid="new-folder" onclick={startNewFolder}><Icon name="folder" size={18} /></button>
      <button class="icon-btn" class:on={trashOpen} type="button" aria-label="Trash" title="Trash" data-testid="open-trash" onclick={() => (trashOpen ? (trashOpen = false) : void openTrash())}><Icon name="trash" size={18} /></button>
    </div>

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
    </div>

    {#if loadError}
      <div class="wb-msg wb-error" role="alert">{loadError}</div>
    {/if}

    {#if trashOpen}
      <div class="wb-list" role="list" aria-label="Trash" data-testid="trash-list">
        <div class="list-head">
          <span class="list-title">Trash</span>
          <button class="text-btn" type="button" data-testid="trash-empty" disabled={trashBusy || trash.length === 0} onclick={() => void emptyTrash()}>Empty trash</button>
        </div>
        {#if trashBusy}<div class="wb-msg">Loading…</div>{/if}
        {#if !trashBusy && trash.length === 0}<div class="wb-msg">The trash is empty.</div>{/if}
        {#each trash as item (item.name)}
          <div class="row-wrap" role="listitem">
            <span class="row">
              <span class="row-ic"><Icon name="trash" size={18} /></span>
              <span class="row-main">
                <span class="row-name">{item.name}</span>
                <span class="row-sub">{item.kind === 'folder' ? 'Folder' : formatBytes(item.size)}</span>
              </span>
            </span>
            <span class="row-actions">
              <button class="icon-btn" type="button" aria-label="Put {item.name} back" title="Put back" data-testid="trash-restore" onclick={() => void restoreTrash(item)}><Icon name="fresh" size={16} /></button>
              <button class="icon-btn" type="button" aria-label="Delete {item.name} for good" title="Delete for good" data-testid="trash-delete" onclick={() => void deleteTrash(item)}><Icon name="close" size={16} /></button>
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
            class="row"
            type="button"
            data-testid="search-hit"
            onclick={() => onOpenNote({ workspace: hit.workspace, segments: [...hit.segments], name: hit.entry.name })}
          >
            <span class="row-ic"><Icon name={hit.entry.kind === 'folder' ? 'folder' : iconFor({ ...hit.entry, workspace: hit.workspace, segments: [] })} size={18} /></span>
            <span class="row-main"><span class="row-name">{hit.entry.name}</span><span class="row-sub">{hit.segments.join(' / ') || '/'}</span></span>
          </button>
        {/each}
      </div>
    {:else}
      <div
        class="wb-list"
        class:droptarget={dropTarget === null && dragFrom !== null}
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
        {#each entries as entry (entry.name)}
          <div
            class="row-wrap"
            class:droptarget={dropTarget === entry.name}
            role="listitem"
            draggable="true"
            ondragstart={(e) => onDragStart(e, entry)}
            ondragover={(e) => { if (entry.kind === 'folder') allowDrop(e, entry.name); }}
            ondragleave={() => { if (dropTarget === entry.name) dropTarget = null; }}
            ondrop={(e) => { if (entry.kind !== 'folder') return; e.preventDefault(); dropTarget = null; void onDropOn(entry.name); }}
          >
            <button class="row" type="button" data-testid="entry-{entry.name}" onclick={() => void activate(entry)}>
              <span class="row-ic"><Icon name={iconFor(entry)} size={18} /></span>
              <span class="row-main">
                <span class="row-name">{entry.name}</span>
                <span class="row-sub">{entry.kind === 'folder' ? 'Folder' : formatBytes(entry.size)}</span>
              </span>
            </button>
            <span class="row-actions">
              <button class="icon-btn" type="button" aria-label="Rename {entry.name}" title="Rename" data-testid="entry-rename-{entry.name}" onclick={() => startRename(entry)}><Icon name="rename" size={16} /></button>
              <button class="icon-btn" type="button" aria-label="Duplicate {entry.name}" title="Duplicate" data-testid="entry-duplicate-{entry.name}" onclick={() => void duplicate(entry)}><Icon name="duplicate" size={16} /></button>
              <button class="icon-btn" type="button" aria-label="Move {entry.name} to the trash" title="Move to trash" data-testid="entry-trash-{entry.name}" onclick={() => void moveToTrash(entry)}><Icon name="trash" size={16} /></button>
            </span>
          </div>
        {/each}
      </div>
    {/if}

    <div class="wb-foot">
      {#if storage}
        <span class="muted" data-testid="storage-info">{formatBytes(storage.usage)} used{storage.quota ? ` of ${formatBytes(storage.quota)}` : ''}</span>
        {#if !storage.persistent}
          <button class="text-btn" type="button" data-testid="persist-request" onclick={() => void makePermanent()}>Keep on this device</button>
        {/if}
      {/if}
    </div>
  {/if}
</div>

{#if editing?.kind === 'new-folder'}
  <Dialog id="new-folder-dialog" title="New Folder" onEscape={() => (editing = null)}>
    <label class="field-label" for="folder-name">Folder Name</label>
    <input id="folder-name" class="input" type="text" autocomplete="off" data-autofocus bind:value={editName} data-testid="new-folder-name" onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); void createFolder(); } }} />
    {#if editError}<p class="form-error" role="alert">{editError}</p>{/if}
    {#snippet actions()}
      <button class="btn" type="button" onclick={() => (editing = null)}>Cancel</button>
      <button class="btn btn-primary" type="button" data-testid="new-folder-create" onclick={() => void createFolder()}>Create</button>
    {/snippet}
  </Dialog>
{:else if editing?.kind === 'rename'}
  {@const name = editing.name}
  <Dialog id="rename-dialog" title="Rename" onEscape={() => (editing = null)}>
    <label class="field-label" for="rename-field">New name</label>
    <input id="rename-field" class="input" type="text" autocomplete="off" data-autofocus bind:value={editName} data-testid="rename-input" onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); void doRename(name); } }} />
    {#if editError}<p class="form-error" role="alert">{editError}</p>{/if}
    {#snippet actions()}
      <button class="btn" type="button" onclick={() => (editing = null)}>Cancel</button>
      <button class="btn btn-primary" type="button" data-testid="rename-apply" onclick={() => void doRename(name)}>Rename</button>
    {/snippet}
  </Dialog>
{:else if editing?.kind === 'new-workspace' || editing?.kind === 'edit-workspace'}
  <Dialog id="workspace-dialog" title={editing.kind === 'new-workspace' ? 'Add Notebook' : 'Edit Notebook'} onEscape={() => (editing = null)}>
    <label class="field-label" for="ws-name">Notebook Name</label>
    <input id="ws-name" class="input" type="text" autocomplete="off" data-autofocus bind:value={editName} data-testid="workspace-name-input" />
    <div class="field-row"><label class="field-label" for="ws-color">Colour</label>
      <input id="ws-color" class="color-input" type="color" bind:value={editColor} data-testid="workspace-color-input" /></div>
    <span class="field-label">Icon</span>
    <div class="icon-grid" role="group" aria-label="Notebook icon">
      {#each WORKSPACE_ICONS as ic (ic)}
        <button class="icon-btn" class:on={editIcon === ic} type="button" aria-label="{ic}" title="{ic}" aria-pressed={editIcon === ic} data-testid="workspace-icon-{ic}" onclick={() => (editIcon = ic)}><Icon name={workspaceIcon(ic)} size={18} /></button>
      {/each}
    </div>
    {#if editError}<p class="form-error" role="alert">{editError}</p>{/if}
    {#snippet actions()}
      <button class="btn" type="button" onclick={() => (editing = null)}>Cancel</button>
      <button class="btn btn-primary" type="button" data-testid="workspace-apply" onclick={() => { if (editing?.kind === 'new-workspace') void createWorkspace(); else void saveWorkspace(); }}>Apply</button>
    {/snippet}
  </Dialog>
{:else if editing?.kind === 'remove-workspace'}
  {@const text = editing.text}
  {@const kind = current?.kind ?? 'private'}
  <Dialog id="remove-workspace-dialog" title={'Remove ' + (current?.name ?? 'Notebook')} onEscape={() => (editing = null)}>
    <p data-testid="remove-workspace-text">{text}</p>
    {#if editError}<p class="form-error" role="alert">{editError}</p>{/if}
    {#snippet actions()}
      <button class="btn" type="button" data-autofocus onclick={() => (editing = null)}>Cancel</button>
      <button class="btn btn-danger" type="button" data-testid="remove-workspace-confirm" onclick={() => void removeWorkspace(kind)}>Remove</button>
    {/snippet}
  </Dialog>
{/if}

<style>
  .wb { display: flex; flex-direction: column; height: 100%; min-height: 0; }
  .wb-msg { padding: 12px 14px; color: var(--text-dim); font-size: 0.86rem; }
  .wb-error { color: var(--danger); }
  .ws-bar { display: flex; flex-direction: column; gap: 4px; padding: 8px 8px 6px; border-bottom: 1px solid var(--border-soft); flex: 0 0 auto; }
  .ws-rows { display: flex; flex-direction: column; gap: 2px; max-height: 170px; overflow: auto; }
  .ws-row {
    display: flex; align-items: center; gap: 8px; width: 100%; min-height: 38px; padding: 4px 8px;
    border: 0; border-radius: 9px; background: transparent; color: var(--text); font: inherit; font-size: 0.88rem; cursor: pointer; text-align: left;
  }
  .ws-row:hover { background: var(--hover); }
  .ws-row.on { background: var(--accent-soft); }
  .ws-ic { display: inline-flex; align-items: center; justify-content: center; width: 26px; height: 26px; border-radius: 8px; background: var(--ws-color, var(--accent)); color: #fff; flex: 0 0 auto; }
  .ws-name { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .ws-kind { color: var(--text-dim); display: inline-flex; }
  .ws-actions { display: flex; align-items: center; gap: 2px; }
  .wb-dir { display: flex; align-items: center; gap: 2px; padding: 4px 8px; }
  .wb-path { flex: 1; min-width: 0; font-size: 0.84rem; font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .wb-search { display: flex; align-items: center; gap: 6px; padding: 4px 10px 8px; position: relative; }
  .search-ic { position: absolute; left: 18px; color: var(--text-dim); display: inline-flex; pointer-events: none; }
  .search-input { flex: 1; padding-left: 32px; min-width: 0; }
  .wb-list { flex: 1; min-height: 0; overflow: auto; padding: 4px 6px 8px; display: flex; flex-direction: column; gap: 2px; }
  .list-head { display: flex; align-items: center; justify-content: space-between; padding: 2px 4px 4px; }
  .list-title { font-size: 0.78rem; font-weight: 700; text-transform: uppercase; letter-spacing: 0.04em; color: var(--text-dim); }
  .row-wrap { display: flex; align-items: center; gap: 2px; border-radius: 10px; }
  .row-wrap:hover { background: var(--hover); }
  .row-wrap.droptarget, .wb-list.droptarget { background: var(--accent-soft); outline: 1px dashed var(--accent); }
  .row { display: flex; align-items: center; gap: 8px; flex: 1; min-width: 0; min-height: 44px; padding: 4px 8px; border: 0; border-radius: 10px; background: transparent; color: var(--text); font: inherit; cursor: pointer; text-align: left; }
  .row-ic { display: inline-flex; color: var(--text-dim); flex: 0 0 auto; }
  .row-main { display: flex; flex-direction: column; min-width: 0; flex: 1; }
  .row-name { font-size: 0.88rem; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .row-sub { font-size: 0.74rem; color: var(--text-dim); }
  .row-actions { display: flex; align-items: center; gap: 0; padding-right: 2px; }
  .row-actions :global(.icon-btn) { min-width: 32px; min-height: 32px; padding: 4px; }
  .wb-foot { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; padding: 8px 12px; border-top: 1px solid var(--border-soft); font-size: 0.78rem; flex: 0 0 auto; }
  .field-label { font-size: 0.82rem; color: var(--text-dim); }
  .field-row { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
  .form-error { margin: 0; color: var(--danger); font-size: 0.84rem; }
  .icon-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(40px, 1fr)); gap: 4px; max-height: 200px; overflow: auto; }
  .icon-grid :global(.icon-btn) { min-width: 40px; min-height: 40px; border: 1px solid var(--border); border-radius: 9px; background: var(--surface-2); color: var(--text); }
  .icon-grid :global(.icon-btn.on) { background: var(--accent-soft); border-color: var(--accent-line); color: var(--accent-strong); }
  @media (hover: none) and (pointer: coarse) {
    .row-actions :global(.icon-btn) { min-width: 40px; min-height: 40px; }
  }
</style>
