<script lang="ts">
  // Add or edit a workspace, laid out like the desktop's dialog
  // (crates/rnote-ui/data/ui/dialogs/dialogs.ui dialog_edit_selected_workspace
  // and crates/rnote-ui/src/dialogs/mod.rs dialog_edit_selected_workspace):
  // a header bar with Cancel, the centred bold title and a blue Apply; a large
  // preview of the book (style.css .workspacerow.preview: 60x80, icon 32 px,
  // letters 22 px); and one card with the name, icon, colour and directory rows.
  import { untrack } from 'svelte';
  import type { Workspace, WorkspaceKind } from '../../workspace';
  import { NOTEBOOK_ICON_KEYS, NOTEBOOK_ICON_NAMES, desktopIconName, toNotebookIcon, type NotebookIconKey } from '../../workspace';
  import { DEFAULT_WORKSPACE_COLOR } from '../../workspace';
  import type { IconName } from '../icons';
  import { bookStyle, firstTwoLetters, hexToColor, colorToHex } from './notebook-model';
  import { ui } from '../state.svelte';
  import Icon from '../Icon.svelte';
  import Dialog from '../Dialog.svelte';
  import ColorDialog from '../ColorDialog.svelte';

  interface Props {
    mode: 'new' | 'edit';
    workspace?: Workspace | null;
    /** What the directory row shows and changes. */
    directory: {
      /** The folder name for a real folder, null for private storage. */
      folder: string | null;
      /** False when the browser has no folder picker. */
      canPick: boolean;
      /** False when the workspace may not be switched to a folder (it has notes); `why` says why. */
      canSwitch: boolean;
      why: string;
      /** How many notes and other entries keep a private workspace from switching. */
      onChoose: () => Promise<void>;
    };
    /** Saves the workspace; returns a message when it could not be saved. */
    onApply: (fields: { name: string; color: string; icon: NotebookIconKey; kind: WorkspaceKind }) => Promise<string | null>;
    onCancel: () => void;
  }
  let { mode, workspace = null, directory, onApply, onCancel }: Props = $props();

  let name = $state(workspace?.name ?? '');
  let color = $state(workspace?.color ?? DEFAULT_WORKSPACE_COLOR);
  let icon = $state<NotebookIconKey>(toNotebookIcon(workspace?.icon));
  let error = $state('');
  let busy = $state(false);
  let picking = $state(false);
  let iconOpen = $state(false);
  let iconButton = $state<HTMLButtonElement | null>(null);
  let iconPop = $state<HTMLDivElement | null>(null);
  let iconGrid = $state<HTMLDivElement | null>(null);
  let popLeft = $state(0);
  let popTop = $state(0);
  let popAbove = $state(false);
  /** Where the arrow is, from the left edge of the popover. */
  let arrowX = $state(120);

  const id = mode === 'new' ? 'add-notebook-dialog' : 'workspace-dialog';
  const title = mode === 'new' ? 'New Workspace' : 'Edit Workspace';
  const kind: WorkspaceKind = $derived(directory.folder !== null || (workspace?.kind === 'folder') ? 'folder' : 'private');

  // Register in the modal layer so Escape reaches this dialog first. The
  // registry is reactive state; untrack keeps this effect from looping on its
  // own registration.
  $effect(() => {
    const m = untrack(() => ui.openModal({ kind: 'dialog', label: title, restore: true, onEscape: cancel }));
    return () => untrack(() => ui.closeModal(m));
  });

  // The icon popover: placed below the icon button (or above it when there is
  // more room there), like a GtkPopover pointing at its button. Escape closes
  // the popover first and leaves the dialog open (see Dialog's escapeHandled).
  $effect(() => {
    if (!iconOpen) return;
    const btn = iconButton;
    const pop = iconPop;
    if (!btn || !pop) return;
    const place = (): void => {
      const r = btn.getBoundingClientRect();
      const margin = 8;
      const vw = window.innerWidth;
      const vh = window.innerHeight;
      // The popover keeps its size whatever it holds, so it is measured once.
      const w = pop.offsetWidth || 240;
      const h = pop.offsetHeight || 280;
      const cx = r.left + r.width / 2;
      let left = cx - w / 2;
      left = Math.max(margin, Math.min(vw - margin - w, left));
      const below = vh - margin - (r.bottom + 8);
      const above = r.top - 8 - margin;
      popAbove = below < h && above > below;
      const top = popAbove ? Math.max(margin, r.top - 8 - h) : Math.min(vh - margin - h, r.bottom + 8);
      popLeft = Math.round(left);
      arrowX = Math.max(16, Math.min(w - 16, cx - popLeft));
      popTop = Math.round(top);
    };
    place();
    // The grid takes a frame to settle its height.
    requestAnimationFrame(place);
    const onResize = (): void => place();
    window.addEventListener('resize', onResize);
    const onOutside = (e: PointerEvent): void => {
      const t = e.target as Node | null;
      if (t && (pop?.contains(t) || btn.contains(t))) return;
      iconOpen = false;
    };
    window.addEventListener('pointerdown', onOutside, true);
    // Focus the selected icon so arrow keys work at once.
    const sel = iconGrid?.querySelector<HTMLElement>('button[aria-pressed="true"]') ?? iconGrid?.querySelector<HTMLElement>('button');
    sel?.focus({ preventScroll: true });
    return () => {
      window.removeEventListener('resize', onResize);
      window.removeEventListener('pointerdown', onOutside, true);
    };
  });

  async function apply(): Promise<void> {
    if (busy) return;
    const trimmed = name.trim();
    if (trimmed.length === 0 && kind === 'private') { error = 'A workspace needs a name.'; return; }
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
  function cancel(): void {
    if (iconOpen) { iconOpen = false; return; }
    onCancel();
  }
  function pickIcon(key: NotebookIconKey): void {
    icon = key;
    iconOpen = false;
    iconButton?.focus({ preventScroll: true });
  }
  function onIconKey(e: KeyboardEvent): void {
    const node = iconGrid;
    if (!node) return;
    const cols = 6;
    const items = Array.from(node.querySelectorAll<HTMLElement>('button'));
    const at = items.indexOf(document.activeElement as HTMLElement);
    let next = -1;
    if (e.key === 'ArrowRight') next = at + 1;
    else if (e.key === 'ArrowLeft') next = at - 1;
    else if (e.key === 'ArrowDown') next = at + cols;
    else if (e.key === 'ArrowUp') next = at - cols;
    else if (e.key === 'Home') next = 0;
    else if (e.key === 'End') next = items.length - 1;
    else return;
    e.preventDefault();
    if (next >= 0 && next < items.length) items[next]!.focus();
  }

  // The book preview: the desktop's .workspacerow with .preview, live with name, icon and colour.
  const letters = $derived(firstTwoLetters(name || workspace?.name || directory.folder || ''));
  const dirText = $derived(directory.folder ?? 'In this browser');
  const dirDisabled = $derived(directory.folder === null && !directory.canSwitch);
  const dirReason = $derived(
    !directory.canPick
      ? 'This browser can not open a folder on the computer. Chrome, Edge or Brave can.'
      : directory.why,
  );
</script>

<Dialog
  {id}
  {title}
  size="wide"
  onEscape={cancel}
  escapeHandled={() => { if (iconOpen) { iconOpen = false; return true; } return false; }}
>
  {#snippet headerBar()}
    <button class="pill headbar-btn" type="button" data-testid="workspace-cancel" onclick={onCancel}>Cancel</button>
    <h2 class="headbar-title" id="dialog-title-{id}">{title}</h2>
    <button class="pill suggested headbar-btn" type="button" disabled={busy} data-testid="workspace-apply" onclick={() => void apply()}>Apply</button>
  {/snippet}

  <div class="ws-dialog">
    <div class="ws-preview" aria-hidden="true" data-testid="workspace-preview">
      <span class="ws-book" style={bookStyle(color)}>
        <span class="ws-book-ic"><Icon name={desktopIconName(icon) as IconName} size={32} /></span>
        <span class="ws-book-name">{letters}</span>
      </span>
    </div>

    <div class="boxed ws-rows">
      <div class="boxed-row ws-name-row">
        <div class="texts">
          <label class="title ws-name-label" for="ws-name">Workspace Name</label>
          <input
            id="ws-name"
            class="input ws-name-input"
            type="text"
            autocomplete="off"
            data-autofocus
            placeholder={kind === 'folder' ? 'The name of the folder' : 'Workspace'}
            bind:value={name}
            data-testid="workspace-name-input"
            onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); void apply(); } }}
          />
        </div>
        <span class="row-end-icon" aria-hidden="true"><Icon name="pencil" size={16} /></span>
      </div>

      <div class="boxed-row">
        <div class="texts">
          <span class="title" id="ws-icon-label">Icon</span>
          <span class="subtitle">Change the workspace icon</span>
        </div>
        <button
          class="pill ws-icon-button"
          type="button"
          aria-haspopup="dialog"
          aria-expanded={iconOpen}
          aria-label={"Icon: " + NOTEBOOK_ICON_NAMES[icon]}
          title={NOTEBOOK_ICON_NAMES[icon]}
          bind:this={iconButton}
          data-testid="workspace-icon-button"
          onclick={() => (iconOpen = !iconOpen)}
        >
          <Icon name={desktopIconName(icon) as IconName} size={18} />
        </button>
      </div>

      <div class="boxed-row">
        <div class="texts">
          <span class="title">Color</span>
          <span class="subtitle">Change the workspace color</span>
        </div>
        <button
          class="ws-color-button"
          type="button"
          aria-label="Color of the workspace: {color}"
          title="Choose a color"
          data-testid="workspace-color-button"
          onclick={() => (picking = true)}
        >
          <span class="ws-swatch" style="background: {color}"></span>
        </button>
      </div>

      <div class="boxed-row ws-dir-row" class:disabled={dirDisabled}>
        <div class="texts">
          <span class="title">Directory</span>
          <span class="subtitle">Change the workspace directory</span>
        </div>
        <span class="ws-dir-label" data-testid="workspace-directory" title={dirText}>{dirText}</span>
        <button
          class="pill ws-dir-button"
          type="button"
          aria-label="Change the directory"
          title="Change the directory"
          disabled={dirDisabled || !directory.canPick}
          data-testid="workspace-directory-button"
          onclick={() => void directory.onChoose()}
        ><Icon name="folderOpen" size={18} /></button>
      </div>
    </div>

    {#if dirReason}<p class="ws-dir-why" data-testid="workspace-directory-reason">{dirReason}</p>{/if}
    {#if error}<p class="form-error" role="alert">{error}</p>{/if}
  </div>
</Dialog>

{#if iconOpen}
  <div
    class="icon-pop pop-in"
    class:above={popAbove}
    role="dialog"
    aria-label="Choose an icon"
    data-testid="workspace-icon-popover"
    bind:this={iconPop}
    style="left: {popLeft}px; top: {popTop}px;"
  >
    <div class="icon-pop-grid" role="listbox" aria-label="Icons" bind:this={iconGrid} onkeydown={onIconKey} tabindex="-1">
      {#each NOTEBOOK_ICON_KEYS as key (key)}
        <button
          class="icon-btn"
          class:on={icon === key}
          type="button"
          role="option"
          aria-label={NOTEBOOK_ICON_NAMES[key]}
          title={NOTEBOOK_ICON_NAMES[key]}
          aria-selected={icon === key}
          data-testid="workspace-icon-{key}"
          onclick={() => pickIcon(key)}
        ><Icon name={desktopIconName(key) as IconName} size={18} /></button>
      {/each}
    </div>
    <span class="icon-pop-name" data-testid="workspace-icon-name" data-icon={icon}>{NOTEBOOK_ICON_NAMES[icon]}</span>
    <span class="icon-pop-arrow" class:bottom={popAbove} style="left: {arrowX}px" aria-hidden="true"></span>
  </div>
{/if}

{#if picking}
  <ColorDialog title="Workspace Color" color={hexToColor(color)} alpha={false} onSelect={pickColor} onCancel={() => (picking = false)} />
{/if}

<style>
  .headbar-btn { min-width: 0; }
  .ws-dialog { display: flex; flex-direction: column; gap: 24px; padding: 12px; align-items: stretch; }
  @media (min-width: 700px) { .ws-dialog { max-width: 800px; margin: 0 auto; width: 100%; box-sizing: border-box; } }

  /* As wide as on desktop */
  @media (min-width: 621px) { :global(.dialog.dialog-wide:has(.ws-dialog)) { width: min(586px, 100%); } }
  :global(.dialog:has(.ws-dialog) .dialog-headbar) { border-bottom: 0; }

  /* workspacerow.preview: 60x80 and a padding of 6, which GTK adds to the size. */
  .ws-preview { display: flex; justify-content: center; }
  .ws-book {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 4px;
    min-width: 72px;
    min-height: 92px;
    margin: 6px;
    padding: 6px;
    box-sizing: border-box;
    border-radius: 0 3px 3px 0;
    background-image: var(--book-bg);
    box-shadow: var(--book-shadow);
    color: var(--book-fg);
    opacity: 0.75;
    transition: opacity 100ms var(--ease);
  }
  .ws-book-ic { display: inline-flex; line-height: 0; }
  .ws-book-name { font-size: 22px; font-weight: 400; line-height: 1.1; max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

  .ws-rows { flex: 1 1 auto; }
  .ws-name-row { cursor: text; }
  .ws-name-row:hover { background: transparent; }
  .ws-name-row:focus-within { background: transparent; }
  .ws-name-label { font-size: 0.82rem; color: var(--text-dim); }
  .ws-name-input { padding: 2px 0; margin: 0; width: 100%; min-width: 0; border: 0; border-radius: 0; background: transparent; font-size: 1rem; color: var(--text); outline: none; }
  .ws-name-input::placeholder { color: var(--text-dim); opacity: 0.7; }
  .ws-name-row:focus-within .ws-name-input { box-shadow: 0 1px 0 0 var(--accent); }
  .row-end-icon { display: inline-flex; color: var(--text); flex: 0 0 auto; }

  .ws-icon-button { min-width: var(--control-height); padding: 4px; min-height: var(--control-height); }
  .ws-color-button {
    display: inline-grid; place-items: center; flex: 0 0 auto; min-width: var(--control-height); min-height: var(--control-height);
    padding: 4px; border: 0; border-radius: var(--radius-control); background: var(--button-bg); cursor: pointer;
    transition: background var(--normal) var(--ease);
  }
  .ws-color-button:hover { background: var(--button-hover); }
  .ws-swatch { width: 26px; height: 26px; border-radius: 6px; box-shadow: inset 0 0 0 1px var(--swatch-border); }

  .ws-dir-row.disabled > .texts { opacity: 0.5; }
  .ws-dir-label {
    flex: 0 1 auto; max-width: 50%; min-width: 0; font-size: 0.85rem; color: var(--text-dim);
    white-space: nowrap; overflow: hidden; direction: rtl; text-align: left; unicode-bidi: plaintext;
  }
  .ws-dir-button { padding: 4px; min-width: var(--control-height); }
  .ws-dir-why { margin: -14px 2px 0; font-size: 0.78rem; color: var(--text-dim); line-height: 1.35; }
  .form-error { margin: 0; color: var(--danger); font-size: 0.84rem; }

  /* The icon popover: a GtkPopover around the desktop's RnIconPicker:
     a grid of at most 6 columns, at most 240 px tall and scrollable, and the
     name of the picked icon below it in dim text. */
  .icon-pop {
    position: fixed;
    /* Above the dialog (and its backdrop): a popover attached to a control inside it. */
    z-index: calc(var(--z-dialog) + 1);
    display: flex;
    flex-direction: column;
    gap: 6px;
    width: 240px;
    padding: 8px;
    box-sizing: border-box;
    border-radius: var(--radius-popover);
    background: var(--popover-bg);
    color: var(--popover-fg, #ffffff);
    box-shadow: 0 0 0 1px var(--popover-line, rgb(0 0 0 / 14%)), var(--shadow-1);
  }
  /* A popover in GTK is its own surface: its text is light on the dark popover background in both themes. */
  .icon-pop { --popover-fg: #ffffff; --popover-line: rgb(255 255 255 / 10%); }
  .icon-pop .icon-pop-name { color: rgb(255 255 255 / 62%); }
  .icon-pop-grid {
    display: grid;
    grid-template-columns: repeat(6, 1fr);
    align-content: start;
    gap: 4px;
    height: 240px;
    overflow: auto;
    overscroll-behavior: contain;
    border-radius: 6px;
    outline: none;
  }
  .icon-pop-grid :global(.icon-btn) {
    display: inline-grid; place-items: center; width: 100%; min-width: 0; min-height: 34px; padding: 0;
    border: 0; border-radius: 6px; background: transparent; color: var(--text); cursor: pointer;
    transition: background var(--fast) var(--ease);
  }
  .icon-pop-grid :global(.icon-btn:hover) { background: rgb(255 255 255 / 8%); }
  .icon-pop-grid :global(.icon-btn:active) { background: rgb(255 255 255 / 16%); }
  .icon-pop-grid :global(.icon-btn:focus-visible) { outline: 2px solid var(--accent-line); outline-offset: -2px; }
  /* The popover sits over the dialog backdrop, so the selected icon is marked in the popover's own colours. */
  .icon-pop-grid :global(.icon-btn.on) { background: rgb(255 255 255 / 12%); box-shadow: inset 0 0 0 1.5px var(--accent); }
  .icon-pop-name { font-size: 0.8rem; color: var(--text-dim); text-align: center; min-height: 1.25em; line-height: 1.25; overflow-wrap: anywhere; }
  .icon-pop-arrow {
    position: absolute; top: -6px; width: 14px; height: 14px; margin-left: -7px;
    background: var(--popover-bg); border-radius: 3px 0 0 0; transform: rotate(45deg);
  }
  .icon-pop-arrow.bottom { top: auto; bottom: -6px; border-radius: 0 0 3px 0; }

  @media (hover: none) and (pointer: coarse) {
    .icon-pop-grid :global(.icon-btn) { min-height: 40px; }
    .headbar-btn { min-height: var(--tap); }
  }
  @media (prefers-reduced-motion: reduce) {
    .icon-pop, .ws-book { animation: none; transition: none; }
  }
</style>
