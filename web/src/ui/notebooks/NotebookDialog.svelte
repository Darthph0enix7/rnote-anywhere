<script lang="ts">
  // Add or edit a notebook, like the desktop's dialog (crates/rnote-ui/src/dialogs/mod.rs
  // dialog_edit_selected_workspace): a preview of the book, its name, its colour,
  // and the 51 icons of the desktop in a picker with their names.
  import { untrack } from 'svelte';
  import type { Workspace, WorkspaceKind } from '../../workspace';
  import { NOTEBOOK_ICON_GROUPS, NOTEBOOK_ICON_NAMES, desktopIconName, toNotebookIcon, type NotebookIconKey } from '../../workspace';
  import { DEFAULT_WORKSPACE_COLOR } from '../../workspace';
  import type { IconName } from '../icons';
  import { bookStyle, firstTwoLetters, hexToColor, colorToHex, bookTextColor } from './notebook-model';
  import { ui } from '../state.svelte';
  import Icon from '../Icon.svelte';
  import Dialog from '../Dialog.svelte';
  import ColorDialog from '../ColorDialog.svelte';

  interface Props {
    mode: 'new' | 'edit';
    workspace?: Workspace | null;
    hasFolderAccess: boolean;
    /** Saves the notebook; returns a message when it could not be saved. */
    onApply: (fields: { name: string; color: string; icon: NotebookIconKey; kind: WorkspaceKind }) => Promise<string | null>;
    onCancel: () => void;
  }
  let { mode, workspace = null, hasFolderAccess, onApply, onCancel }: Props = $props();

  let name = $state(workspace?.name ?? '');
  let color = $state(workspace?.color ?? DEFAULT_WORKSPACE_COLOR);
  let icon = $state<NotebookIconKey>(toNotebookIcon(workspace?.icon));
  let kind = $state<WorkspaceKind>(workspace?.kind === 'folder' ? 'folder' : 'private');
  let error = $state('');
  let busy = $state(false);
  let picking = $state(false);

  const id = mode === 'new' ? 'add-notebook-dialog' : 'workspace-dialog';
  const title = mode === 'new' ? 'Add Notebook' : 'Edit Notebook';
  /** One plain sentence where the notes are kept. */
  const where = $derived(kind === 'folder'
    ? 'The notes are kept as ordinary files in a folder on this computer that you choose; this browser can only read them once you allow it.'
    : 'The notes are kept inside this browser on this device, and this browser can clear them if its storage runs out.');

  // Register in the modal layer so Escape reaches this dialog first. The
  // registry is reactive state; untrack keeps this effect from looping on its
  // own registration.
  $effect(() => {
    const m = untrack(() => ui.openModal({ kind: 'dialog', label: title, restore: true, onEscape: onCancel }));
    return () => untrack(() => ui.closeModal(m));
  });

  async function apply(): Promise<void> {
    if (busy) return;
    const trimmed = name.trim();
    if (trimmed.length === 0 && kind === 'private') { error = 'A notebook needs a name.'; return; }
    busy = true;
    error = '';
    try {
      const problem = await onApply({ name: trimmed, color, icon, kind });
      if (problem) error = problem;
    } finally { busy = false; }
  }
  function pickColor(c: { r: number; g: number; b: number; a: number }): void {
    color = colorToHex(c);
    picking = false;
  }
</script>

<Dialog {id} {title} onEscape={onCancel}>
  <div class="nb-preview" aria-hidden="true">
    <span class="nb-book" style={bookStyle(color)}>
      <span class="nb-book-ic"><Icon name={desktopIconName(icon)} size={18} /></span>
      <span class="nb-book-name">{firstTwoLetters(name || workspace?.name || 'Notebook')}</span>
    </span>
    <span class="nb-preview-name" style="color: {bookTextColor(color)}">{name || workspace?.name || 'Notebook'}</span>
  </div>

  <div class="nb-field">
    <label class="field-label" for="ws-name">Notebook Name</label>
    <input
      id="ws-name"
      class="input"
      type="text"
      autocomplete="off"
      data-autofocus
      placeholder={kind === 'folder' ? 'The name of the folder' : 'Notebook'}
      bind:value={name}
      data-testid="workspace-name-input"
      onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); void apply(); } }}
    />
  </div>

  <div class="nb-field nb-colour">
    <span class="field-label">Colour</span>
    <button
      class="nb-swatch"
      type="button"
      aria-label="Colour of the notebook: {color}"
      title="Choose a colour"
      data-testid="workspace-color-button"
      onclick={() => (picking = true)}
    >
      <span class="nb-swatch-dot" style="background: {color}"></span>
      <span class="nb-swatch-hex">{color}</span>
    </button>
  </div>

  {#if mode === 'new'}
    <div class="nb-field">
      <span class="field-label">Where the notes are kept</span>
      <div class="linked" role="group" aria-label="Where the notes are kept">
        <button
          class="pill"
          type="button"
          aria-pressed={kind === 'private'}
          data-testid="workspace-kind-private"
          onclick={() => (kind = 'private')}
        >In this browser</button>
        <button
          class="pill"
          type="button"
          aria-pressed={kind === 'folder'}
          disabled={!hasFolderAccess}
          title={hasFolderAccess ? 'Choose a folder on this computer' : 'This browser can not open folders on the computer; use Chrome or Edge.'}
          data-testid="workspace-kind-folder"
          onclick={() => (kind = 'folder')}
        >A folder on this computer</button>
      </div>
      <p class="nb-where" data-testid="workspace-storage-sentence">{where}</p>
      {#if !hasFolderAccess}<p class="nb-where dim">Chrome and Edge can open a folder on the computer as a notebook too.</p>{/if}
    </div>
  {:else}
    <p class="nb-where" data-testid="workspace-storage-sentence">
      {workspace?.kind === 'folder'
        ? 'The notes are kept as ordinary files in a folder on this computer. This browser needs your permission to read them again after it restarts.'
        : 'The notes are kept inside this browser on this device.'}
    </p>
  {/if}

  <div class="nb-field">
    <span class="field-label">Icon</span>
    {#each NOTEBOOK_ICON_GROUPS as group (group.name)}
      <div class="icon-group" role="group" aria-label={group.name}>
        <span class="icon-group-name">{group.name}</span>
        <div class="icon-grid">
          {#each group.icons as ic (ic)}
            <button
              class="icon-btn"
              class:on={icon === ic}
              type="button"
              aria-label={NOTEBOOK_ICON_NAMES[ic]}
              title={NOTEBOOK_ICON_NAMES[ic]}
              aria-pressed={icon === ic}
              data-testid="workspace-icon-{ic}"
              onclick={() => (icon = ic)}
            ><Icon name={desktopIconName(ic) as IconName} size={18} /></button>
          {/each}
        </div>
      </div>
    {/each}
  </div>

  {#if error}<p class="form-error" role="alert">{error}</p>{/if}
  {#snippet actions()}
    <button class="pill" type="button" onclick={onCancel}>Cancel</button>
    <button class="pill suggested" type="button" disabled={busy} data-testid="workspace-apply" onclick={() => void apply()}>
      {mode === 'new' && kind === 'folder' ? 'Choose Folder' : 'Apply'}
    </button>
  {/snippet}
</Dialog>

{#if picking}
  <ColorDialog title="Notebook Colour" color={hexToColor(color)} alpha={false} onSelect={pickColor} onCancel={() => (picking = false)} />
{/if}

<style>
  .nb-preview {
    display: flex;
    align-items: center;
    gap: 16px;
    padding: 12px 16px;
    border-radius: var(--radius-card);
    background: var(--card-bg);
    box-shadow: 0 0 0 1px var(--card-line);
  }
  .nb-book {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 2px;
    width: 40px;
    height: 50px;
    border-radius: 0 4px 4px 0;
    background-image: var(--book-bg);
    box-shadow: var(--book-shadow);
    color: var(--book-fg);
    opacity: 0.85;
  }
  .nb-book-ic { display: inline-flex; line-height: 0; }
  .nb-book-name { font-size: 12px; font-weight: 700; line-height: 12px; }
  .nb-preview-name { font-size: 1.05rem; font-weight: 700; overflow-wrap: anywhere; }
  .nb-field { display: flex; flex-direction: column; gap: 6px; }
  .nb-colour { flex-direction: row; align-items: center; justify-content: space-between; }
  .nb-swatch {
    display: inline-flex;
    align-items: center;
    gap: 10px;
    min-height: var(--control-height);
    padding: 4px 12px 4px 6px;
    border: 1px solid var(--border);
    border-radius: var(--radius-control);
    background: var(--button-bg);
    color: var(--text);
    font-variant-numeric: tabular-nums;
    cursor: pointer;
  }
  .nb-swatch:hover { background: var(--button-hover); }
  .nb-swatch-dot { width: 24px; height: 24px; border-radius: 6px; box-shadow: inset 0 0 0 1px var(--swatch-border); }
  .nb-where { margin: 0; font-size: 0.82rem; color: var(--text-dim); line-height: 1.35; }
  .nb-where.dim { opacity: 0.8; }
  .field-label { font-size: 0.82rem; color: var(--text-dim); }
  .form-error { margin: 0; color: var(--danger); font-size: 0.84rem; }
  .icon-group { display: flex; flex-direction: column; gap: 4px; }
  .icon-group-name { font-size: 0.76rem; font-weight: 700; color: var(--text-dim); letter-spacing: 0.02em; }
  .icon-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(44px, 1fr)); gap: 4px; }
  .icon-grid :global(.icon-btn) {
    display: inline-grid;
    place-items: center;
    width: 100%;
    min-width: 40px;
    min-height: 40px;
    padding: 0;
    border: 1px solid var(--border-soft);
    border-radius: 9px;
    background: var(--surface-2);
    color: var(--text);
    cursor: pointer;
    transition: background var(--fast) var(--ease), border-color var(--fast) var(--ease), color var(--fast) var(--ease);
  }
  .icon-grid :global(.icon-btn:hover) { background: var(--hover); }
  .icon-grid :global(.icon-btn.on) { background: var(--accent-soft); border-color: var(--accent-line); color: var(--accent-strong); }
  @media (hover: none) and (pointer: coarse) {
    .icon-grid { grid-template-columns: repeat(auto-fill, minmax(48px, 1fr)); }
    .icon-grid :global(.icon-btn) { min-width: 44px; min-height: 44px; }
  }
</style>
