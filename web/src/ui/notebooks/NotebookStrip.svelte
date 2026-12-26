<script lang="ts">
  // The strip of notebooks at the edge of the Workspace page, like desktop Rnote's
  // workspaces bar (crates/rnote-ui/data/ui/workspacesbar/workspacesbar.ui): the
  // books scroll in a column, and the buttons sit below them.
  import type { Workspace } from '../../workspace';
  import Icon from '../Icon.svelte';
  import NotebookBook from './NotebookBook.svelte';

  interface Props {
    workspaces: Workspace[];
    currentId: string | null;
    onSelect: (id: string) => void;
    onMove: (delta: -1 | 1) => void;
    onReorder: (id: string, toIndex: number) => void;
    onAdd: () => void;
    onRemove: () => void;
    onEdit: () => void;
  }
  let { workspaces, currentId, onSelect, onMove, onReorder, onAdd, onRemove, onEdit }: Props = $props();

  const index = $derived(Math.max(0, workspaces.findIndex((w) => w.id === currentId)));
  const canRemove = $derived(workspaces.length > 1 && currentId !== null);
  let dragging = $state<string | null>(null);
  let dropAt = $state<number | null>(null);

  function onDragStart(e: DragEvent, w: Workspace): void {
    dragging = w.id;
    dropAt = null;
    e.dataTransfer?.setData('application/x-rnote-notebook', w.id);
    if (e.dataTransfer) e.dataTransfer.effectAllowed = 'move';
  }
  function overIndex(e: DragEvent, i: number): void {
    if (dragging === null) return;
    e.preventDefault();
    if (e.dataTransfer) e.dataTransfer.dropEffect = 'move';
    const box = (e.currentTarget as HTMLElement).getBoundingClientRect();
    dropAt = e.clientY < box.top + box.height / 2 ? i : i + 1;
  }
  function drop(e: DragEvent): void {
    if (dragging === null || dropAt === null) { dragging = null; dropAt = null; return; }
    e.preventDefault();
    const from = workspaces.findIndex((w) => w.id === dragging);
    let to = dropAt;
    if (from >= 0 && from < to) to -= 1;
    const id = dragging;
    dragging = null;
    dropAt = null;
    if (from >= 0 && to !== from) onReorder(id, Math.max(0, Math.min(workspaces.length - 1, to)));
  }
  function clear(): void { dragging = null; dropAt = null; }
</script>

<!-- A drag that ends outside the strip must not leave a mark behind. -->
<svelte:window ondragend={clear} ondrop={clear} />

<div class="strip" aria-label="Workspaces" data-testid="workspace-list">
  <div class="books" role="listbox" aria-label="Workspaces" aria-orientation="vertical">
    {#each workspaces as w, i (w.id)}
      {#if dropAt === i && dragging !== null}<div class="drop-line" aria-hidden="true"></div>{/if}
      <div
        class="book-wrap"
        class:dragging={dragging === w.id}
        draggable="true"
        ondragstart={(e) => onDragStart(e, w)}
        ondragover={(e) => overIndex(e, i)}
        ondrop={drop}
      >
        <NotebookBook workspace={w} selected={w.id === currentId} onSelect={() => onSelect(w.id)} />
      </div>
    {/each}
    {#if dropAt === workspaces.length && dragging !== null}<div class="drop-line" aria-hidden="true"></div>{/if}
  </div>
  <div class="strip-actions">
    <div class="linked-col">
      <button
        class="strip-btn"
        type="button"
        aria-label="Move Selected Workspace Up"
        title="Move Selected Workspace Up"
        data-testid="workspace-up"
        disabled={index <= 0}
        onclick={() => onMove(-1)}
      ><Icon name="dir-up" size={16} /></button>
      <button
        class="strip-btn"
        type="button"
        aria-label="Move Selected Workspace Down"
        title="Move Selected Workspace Down"
        data-testid="workspace-down"
        disabled={index >= workspaces.length - 1}
        onclick={() => onMove(1)}
      ><Icon name="dir-down" size={16} /></button>
    </div>
    <button
      class="strip-btn"
      type="button"
      aria-label="Add Workspace"
      title="Add Workspace"
      data-testid="workspace-add"
      onclick={onAdd}
    ><Icon name="plus" size={16} /></button>
    <button
      class="strip-btn danger"
      type="button"
      aria-label="Remove Selected Workspace"
      title="Remove Selected Workspace"
      data-testid="workspace-remove"
      disabled={!canRemove}
      onclick={onRemove}
    ><Icon name="trash" size={16} /></button>
    <button
      class="strip-btn"
      type="button"
      aria-label="Edit Selected Workspace"
      title="Edit Selected Workspace"
      data-testid="workspace-edit"
      disabled={currentId === null}
      onclick={onEdit}
    ><Icon name="edit" size={16} /></button>
  </div>
</div>

<style>
  .strip {
    display: flex;
    flex-direction: column;
    min-height: 0;
    height: 100%;
    border-right: 1px solid var(--border-soft);
    background: var(--surface-2);
  }
  .books {
    flex: 1 1 auto;
    min-height: 0;
    overflow-y: auto;
    overflow-x: hidden;
    overscroll-behavior: contain;
    padding: 4px 0;
    scrollbar-width: thin;
  }
  .book-wrap { flex: 0 0 auto; }
  .book-wrap.dragging { opacity: 0.4; }
  .drop-line { height: 2px; margin: 0 4px; border-radius: 1px; background: var(--accent); }
  .strip-actions {
    flex: 0 0 auto;
    display: flex;
    flex-direction: column;
    align-items: stretch;
    gap: 4px;
    padding: 6px 0 8px;
    border-top: 1px solid var(--border-soft);
  }
  .linked-col {
    display: flex;
    flex-direction: column;
    border-radius: var(--radius-control);
    overflow: clip;
    margin: 0 5px;
  }
  .linked-col .strip-btn { border-radius: 0; margin: 0; }
  .linked-col .strip-btn + .strip-btn { border-top: 1px solid var(--border-soft); }
  .strip-btn {
    display: inline-grid;
    place-items: center;
    min-height: 34px;
    margin: 0 5px;
    padding: 4px 0;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--text);
    cursor: pointer;
    transition: background var(--fast) var(--ease), color var(--fast) var(--ease), opacity var(--fast) var(--ease);
  }
  .strip-btn:hover:not(:disabled) { background: var(--hover); }
  .strip-btn:active:not(:disabled) { background: var(--pressed); }
  .strip-btn:focus-visible { outline: 2px solid var(--accent-line); outline-offset: -2px; }
  .strip-btn:disabled { opacity: 0.4; cursor: default; }
  .strip-btn.danger { color: var(--danger); }
  @media (hover: none) and (pointer: coarse) {
    .strip-btn { min-height: var(--tap); }
  }
</style>
