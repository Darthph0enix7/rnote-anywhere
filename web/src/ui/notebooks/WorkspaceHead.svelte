<script lang="ts">
  // The head of the file list, as on desktop Rnote (crates/rnote-ui/data/ui/workspacebrowser.ui):
  // the folder name centred, the path below it in small dim text shortened at
  // the start, a button to go up and a menu of folder actions.
  import { folderPath } from './notebook-model';
  import Icon from '../Icon.svelte';

  interface Props {
    name: string;
    segments: string[];
    canUp: boolean;
    onUp: () => void;
    searchOpen: boolean;
    onToggleSearch: () => void;
    onMenu: (anchor: { left: number; top: number; right: number; bottom: number }) => void;
  }
  let { name, segments, canUp, onUp, searchOpen, onToggleSearch, onMenu }: Props = $props();

  const path = $derived(segments.length === 0 ? './' : folderPath(segments));
  function menuFromButton(e: Event): void {
    const r = (e.currentTarget as HTMLElement).getBoundingClientRect();
    onMenu({ left: r.left, top: r.top, right: r.right, bottom: r.bottom });
  }
</script>

<div class="wb-head" data-testid="workspace-head">
  <button
    class="head-btn"
    type="button"
    aria-label="Move Directory up"
    title="Move Directory up"
    data-testid="folder-up"
    disabled={!canUp}
    onclick={onUp}
  ><Icon name="dir-up" size={16} /></button>
  <div class="head-titles">
    <span class="head-name" data-testid="folder-name" title={name}>{name}</span>
    <span class="head-path" data-testid="folder-path" title={path}><span class="path-text">{path}</span></span>
  </div>
  <div class="head-actions">
    <button
      class="head-btn"
      class:on={searchOpen}
      type="button"
      aria-label="Search notes"
      title="Search notes"
      aria-pressed={searchOpen}
      data-testid="workspace-search-toggle"
      onclick={onToggleSearch}
    ><Icon name="search" size={16} /></button>
    <button
      class="head-btn"
      type="button"
      aria-label="Folder actions"
      title="Workspace Directory Actions"
      aria-haspopup="menu"
      data-testid="folder-menu-toggle"
      onclick={menuFromButton}
    ><Icon name="dir-actions" size={16} /></button>
  </div>
</div>

<style>
  .wb-head {
    display: grid;
    grid-template-columns: 34px minmax(0, 1fr) auto;
    align-items: center;
    gap: 2px;
    padding: 4px 4px 5px 6px;
    min-height: 43px;
    box-sizing: border-box;
  }
  .head-titles { display: flex; flex-direction: column; align-items: center; gap: 1px; min-width: 0; }
  .head-name {
    max-width: 100%;
    font-size: 0.95rem;
    font-weight: 700;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .head-path {
    display: block;
    max-width: 100%;
    font-size: 0.76rem;
    color: var(--text-dim);
    direction: rtl;
    text-align: left;
    overflow: hidden;
    white-space: nowrap;
    text-overflow: ellipsis;
  }
  .path-text { direction: ltr; unicode-bidi: isolate; }
  .head-actions { display: flex; align-items: center; gap: 0; }
  .head-btn {
    display: inline-grid;
    place-items: center;
    min-width: 32px;
    min-height: 32px;
    padding: 0;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--text);
    cursor: pointer;
    transition: background var(--fast) var(--ease), opacity var(--fast) var(--ease);
  }
  .head-btn:hover:not(:disabled) { background: var(--hover); }
  .head-btn:active:not(:disabled) { background: var(--pressed); }
  .head-btn:focus-visible { outline: 2px solid var(--accent-line); outline-offset: -2px; }
  .head-btn:disabled { opacity: 0.35; cursor: default; }
  .head-btn.on { background: var(--accent-soft); color: var(--accent-strong); }
  @media (hover: none) and (pointer: coarse) {
    .wb-head { grid-template-columns: var(--tap) minmax(0, 1fr) auto; min-height: 52px; }
    .head-btn { min-width: var(--tap); min-height: var(--tap); }
  }
</style>
