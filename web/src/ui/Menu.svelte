<script lang="ts">
  // A popup menu anchored to a button. It is rendered in the overlay layer
  // with fixed positioning, so it never changes the layout of the page.
  import type { IconName } from './icons';
  import Icon from './Icon.svelte';

  export interface MenuItem {
    id: string;
    label: string;
    icon?: IconName;
    hint?: string;
    danger?: boolean;
    checked?: boolean;
    disabled?: boolean;
    separator?: false;
    run: () => void;
  }
  export interface MenuSeparator {
    id: string;
    separator: true;
  }
  export interface MenuHeader {
    id: string;
    header: string;
  }
  /** The desktop's zoom quick controls: Zoom out, a button with the current zoom that resets it, Zoom in. */
  export interface MenuZoom {
    id: string;
    zoom: true;
    /** The current zoom as a factor, 1 = 100%. */
    value: number;
    onOut: () => void;
    onReset: () => void;
    onIn: () => void;
    onFit: () => void;
  }
  /** The desktop's fixed-size quick actions: Remove Page, Add Page, Resize Document to Fit Content. */
  export interface MenuPages {
    id: string;
    pages: true;
    enabled: boolean;
    onRemove: () => void;
    onAdd: () => void;
    onResize: () => void;
  }
  export type MenuEntry = MenuItem | MenuSeparator | MenuHeader | MenuZoom | MenuPages;

  interface Props {
    title: string;
    entries: MenuEntry[];
    x: number;
    y: number;
    width?: number;
    testId?: string;
    onClose: () => void;
  }

  let { title, entries, x, y, width = 280, testId = 'menu', onClose }: Props = $props();
  let el = $state<HTMLDivElement | null>(null);
  let top = $state(y);
  let left = $state(x);
  let maxHeight = $state<number | null>(null);

  $effect(() => {
    const node = el;
    if (!node) return;
    const margin = 8;
    const vw = window.innerWidth;
    const vh = window.innerHeight;
    // Keep the menu inside the window: to the left when it would pass the
    // right edge, and never taller than the room above or below its anchor,
    // so it scrolls inside instead of running off the bottom.
    let l = x;
    if (l + width > vw - margin) l = Math.max(margin, vw - width - margin);
    let t = y;
    const below = vh - margin - y;
    const above = Math.max(0, y - margin);
    let room = below;
    if (below < 200 && above > below) {
      // Not enough room below the anchor: open upward, with its bottom at the anchor.
      room = above;
      t = y - room;
    }
    left = l;
    top = Math.max(margin, t);
    maxHeight = Math.max(120, Math.min(room, vh - 2 * margin));
    const first = node.querySelector<HTMLElement>('button:not(:disabled)');
    first?.focus({ preventScroll: true });
  });

  function onKeyDown(e: KeyboardEvent): void {
    const node = el;
    if (!node) return;
    if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); onClose(); return; }
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      const items = Array.from(node.querySelectorAll<HTMLElement>('button:not(:disabled)'));
      const index = items.indexOf(document.activeElement as HTMLElement);
      const next = (index + (e.key === 'ArrowDown' ? 1 : -1) + items.length) % items.length;
      items[next]?.focus({ preventScroll: true });
    }
  }

  function pick(item: MenuItem): void {
    onClose();
    item.run();
  }
</script>

<div
  class="menu "
  bind:this={el}
  role="menu"
  aria-label={title}
  tabindex="-1"
  data-popover
  data-testid={testId}
  style="left: {left}px; top: {top}px; width: {width}px;{maxHeight === null ? '' : ` max-height: ${maxHeight}px;`}"
  onkeydown={onKeyDown}
>
  {#each entries as entry (entry.id)}
    {#if 'separator' in entry}
      <div class="menu-sep" role="separator"></div>
    {:else if 'header' in entry}
      <div class="menu-head">{entry.header}</div>
    {:else if 'zoom' in entry}
      <div class="menu-quick" role="group" aria-label="Zoom">
        <div class="quick-zoom" role="group" aria-label="Zoom controls">
          <button class="quick-btn" type="button" aria-label="Zoom out" title="Zoom out" data-testid="cm-zoom-out" onclick={() => { onClose(); entry.onOut(); }}>
            <Icon name="zoom-out" size={16} />
          </button>
          <button class="quick-btn quick-zoom-reset" type="button" aria-label="Reset Zoom" title="Reset Zoom" data-testid="cm-zoom-reset" onclick={() => { onClose(); entry.onReset(); }}>
            {Math.round(100 * entry.value)}%
          </button>
          <button class="quick-btn" type="button" aria-label="Zoom in" title="Zoom in" data-testid="cm-zoom-in" onclick={() => { onClose(); entry.onIn(); }}>
            <Icon name="zoom-in" size={16} />
          </button>
          <button class="quick-btn" type="button" aria-label="Zoom to Page Width" title="Zoom to Page Width" data-testid="cm-fit" onclick={() => { onClose(); entry.onFit(); }}>
            <Icon name="zoom-fit-width" size={16} />
          </button>
        </div>
      </div>
    {:else if 'pages' in entry}
      <div class="menu-quick" role="group" aria-label="Document pages">
        <div class="quick-pages" role="group" aria-label="Page actions">
          <button class="quick-btn" type="button" aria-label="Remove Page" title="Remove Page" data-testid="cm-remove-page" disabled={!entry.enabled} onclick={() => { onClose(); entry.onRemove(); }}>
            <Icon name="remove-page" size={16} />
          </button>
          <button class="quick-btn" type="button" aria-label="Add Page" title="Add Page" data-testid="cm-add-page" disabled={!entry.enabled} onclick={() => { onClose(); entry.onAdd(); }}>
            <Icon name="add-page" size={16} />
          </button>
          <button class="quick-btn quick-fit" type="button" aria-label="Resize Document to Fit Content" title="Resize Document to Fit Content. Available in Fixed-Size Document Layout." data-testid="cm-resize-fit" disabled={!entry.enabled} onclick={() => { onClose(); entry.onResize(); }}>
            <Icon name="resize-to-fit-content" size={16} />
          </button>
        </div>
      </div>
    {:else}
      <button
        class="menu-item"
        class:danger={entry.danger}
        type="button"
        role={entry.checked === undefined ? 'menuitem' : 'menuitemcheckbox'}
        aria-checked={entry.checked === undefined ? undefined : entry.checked}
        disabled={entry.disabled === true}
        data-testid={entry.id}
        onclick={() => pick(entry)}
      >
        <span class="mi-icon">{#if entry.icon}<Icon name={entry.icon} size={18} />{/if}</span>
        <span class="mi-label">{entry.label}</span>
        {#if entry.checked}<span class="mi-check"><Icon name="check" size={16} /></span>{/if}
        {#if entry.hint}<span class="mi-hint">{entry.hint}</span>{/if}
      </button>
    {/if}
  {/each}
</div>

<style>
  .menu {
    position: fixed;
    z-index: var(--z-menu);
    max-height: min(80dvh, 100%);
    overflow: auto;
    overscroll-behavior: contain;
    max-width: calc(100vw - 16px);
    padding: 6px;
    border-radius: 14px;
    background: var(--surface);
    color: var(--text);
    box-shadow: var(--shadow-2);
    border: 1px solid var(--border);
    outline: none;
    display: flex;
    flex-direction: column;
    gap: 1px;
  }
  .menu-head { padding: 6px 10px 2px; font-size: 0.72rem; font-weight: 700; text-transform: uppercase; letter-spacing: 0.04em; color: var(--text-dim); }
  .menu-item {
    display: flex;
    align-items: center;
    gap: 10px;
    width: 100%;
    min-height: 40px;
    padding: 4px 10px;
    border: 0;
    border-radius: 9px;
    background: transparent;
    color: var(--text);
    font: inherit;
    font-size: 0.88rem;
    text-align: left;
    cursor: pointer;
  }
  .menu-item:hover:not(:disabled), .menu-item:focus-visible { background: var(--hover); }
  .menu-item:disabled { opacity: 0.4; cursor: default; }
  .menu-item.danger { color: var(--danger); }
  .mi-icon { width: 20px; display: inline-flex; justify-content: center; flex: 0 0 auto; }
  .mi-label { flex: 1; min-width: 0; }
  .mi-check { color: var(--accent-strong); display: inline-flex; }
  .mi-hint { color: var(--text-dim); font-size: 0.76rem; white-space: nowrap; }
  .menu-sep { height: 1px; background: var(--border-soft); margin: 5px 8px; }
  /* Zoom and page quick controls, laid out like the desktop's canvas menu box: full-width rows of buttons. */
  .menu-quick { padding: 3px 2px; }
  .quick-zoom, .quick-pages { display: flex; align-items: stretch; gap: 6px; }
  .quick-btn {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    gap: 4px;
    flex: 1 1 0;
    min-width: 0;
    min-height: 38px;
    padding: 4px 8px;
    border: 1px solid var(--border);
    border-radius: 9px;
    background: var(--surface-2);
    color: var(--text);
    font: inherit;
    font-size: 0.84rem;
    cursor: pointer;
  }
  .quick-btn:hover:not(:disabled), .quick-btn:focus-visible { background: var(--hover); }
  .quick-btn:disabled { opacity: 0.4; cursor: default; }
  .quick-zoom-reset { font-variant-numeric: tabular-nums; font-weight: 600; min-width: 64px; flex: 0 0 auto; }
  @media (hover: none) and (pointer: coarse) { .menu-item { min-height: 46px; } .quick-btn { min-height: 44px; } }
</style>
