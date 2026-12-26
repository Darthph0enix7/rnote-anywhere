<script lang="ts" module>
  import type { IconName } from './icons';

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
  /** Opens another page of the menu, like the submenus of desktop. */
  export interface MenuSub {
    id: string;
    label: string;
    entries: MenuEntry[];
  }
  /** The side of the sidebar, and fullscreen. */
  export interface MenuLayout {
    id: string;
    layout: true;
    right: boolean;
    fullscreen: boolean;
    onSide: (right: boolean) => void;
    onFullscreen: () => void;
  }
  export type MenuEntry = MenuItem | MenuSeparator | MenuHeader | MenuZoom | MenuPages | MenuSub | MenuLayout;
</script>

<script lang="ts">
  // A popup menu anchored to a button. It is rendered in the overlay layer
  // with fixed positioning, so it never changes the layout of the page.
  import { tick } from 'svelte';
  import Icon from './Icon.svelte';

  interface Props {
    title: string;
    entries: MenuEntry[];
    x: number;
    y: number;
    width?: number;
    /** Centre of the button that opened the menu. The menu points to it. */
    anchor?: number;
    testId?: string;
    onClose: () => void;
  }

  let { title, entries, x, y, width = 280, anchor, testId = 'menu', onClose }: Props = $props();
  let el = $state<HTMLDivElement | null>(null);
  let top = $state(y);
  let left = $state(x);
  let maxHeight = $state<number | null>(null);
  let path = $state<string[]>([]);
  const page = $derived(path.reduce<{ label: string; entries: MenuEntry[] }>((at, id) => {
    const next = at.entries.find((e) => e.id === id);
    return next && 'entries' in next ? next : at;
  }, { label: '', entries }));

  async function openPage(next: string[]): Promise<void> {
    path = next;
    await tick();
    el?.querySelector<HTMLElement>('button:not(:disabled)')?.focus({ preventScroll: true });
  }

  $effect(() => {
    const node = el;
    if (!node) return;
    const margin = 8;
    const vw = window.innerWidth;
    const vh = window.innerHeight;
    // Keep the menu inside the window: to the left when it would pass the
    // right edge, and never taller than the room above or below its anchor,
    // so it scrolls inside instead of running off the bottom.
    let l = anchor === undefined ? x : Math.max(margin, anchor - width / 2);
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
    if (e.key === 'ArrowLeft' && path.length > 0) { e.preventDefault(); void openPage(path.slice(0, -1)); return; }
    if (e.key === 'ArrowRight') { (document.activeElement as HTMLElement).closest<HTMLElement>('[data-submenu]')?.click(); return; }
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
  class="menu pop-in"
  bind:this={el}
  role="menu"
  aria-label={title}
  tabindex="-1"
  data-popover
  data-testid={testId}
  style="left: {left}px; top: {top}px; width: {width}px; transform-origin: {anchor === undefined ? 0 : anchor - left}px 0;"
  onkeydown={onKeyDown}
>
  {#if anchor !== undefined}<span class="arrow" style="left: {anchor - left}px" aria-hidden="true"></span>{/if}
  <div class="menu-scroll" style={maxHeight === null ? '' : `max-height: ${maxHeight}px`}>
    {#key path.length}
      <div class={['menu-page', { sub: path.length > 0 }]}>
        {#if path.length > 0}
          <button class="menu-item menu-back" type="button" role="menuitem" data-testid="menu-back" onclick={() => void openPage(path.slice(0, -1))}>
            <span class="mi-check"><Icon name="dir-left" size={16} /></span><span class="mi-label">{page.label}</span>
          </button>
          <div class="menu-sep" role="separator"></div>
        {/if}
        {#each page.entries as entry (entry.id)}
          {#if 'separator' in entry && entry.separator}
            <div class="menu-sep" role="separator"></div>
          {:else if 'header' in entry}
            <div class="menu-head">{entry.header}</div>
          {:else if 'layout' in entry}
            <div class="menu-quick" role="group" aria-label="Window">
              <div class="linked quick-main">
                <button class="pill" type="button" aria-label="Sidebar on the Left Side" title="Sidebar on the Left Side" aria-pressed={!entry.right} data-testid="menu-side-left" onclick={() => entry.onSide(false)}><Icon name="dock-left" size={16} /></button>
                <button class="pill" type="button" aria-label="Sidebar on the Right Side" title="Sidebar on the Right Side" aria-pressed={entry.right} data-testid="menu-side-right" onclick={() => entry.onSide(true)}><Icon name="dock-right" size={16} /></button>
              </div>
              <button class="pill quick-end" type="button" aria-label="Fullscreen" title="Fullscreen (F11)" aria-pressed={entry.fullscreen} data-testid="menu-fullscreen" onclick={() => { onClose(); entry.onFullscreen(); }}><Icon name="appwindow-fullscreen" size={16} /></button>
            </div>
          {:else if 'zoom' in entry}
            <!-- Stays open, because zooming usually takes several clicks -->
            <div class="menu-quick" role="group" aria-label="Zoom">
              <div class="linked quick-main">
                <button class="pill" type="button" aria-label="Zoom out" title="Zoom out" data-testid="cm-zoom-out" onclick={entry.onOut}><Icon name="zoom-out" size={16} /></button>
                <button class="pill quick-value" type="button" aria-label="Reset Zoom" title="Reset Zoom" data-testid="cm-zoom-reset" onclick={entry.onReset}>{Math.round(100 * entry.value)}%</button>
                <button class="pill" type="button" aria-label="Zoom in" title="Zoom in" data-testid="cm-zoom-in" onclick={entry.onIn}><Icon name="zoom-in" size={16} /></button>
              </div>
              <button class="pill quick-end" type="button" aria-label="Zoom to Page Width" title="Zoom to Page Width" data-testid="cm-fit" onclick={entry.onFit}><Icon name="zoom-fit-width" size={16} /></button>
            </div>
          {:else if 'pages' in entry}
            <div class="menu-quick" role="group" aria-label="Document pages">
              <button class="pill" type="button" aria-label="Remove Page" title="Remove Page" data-testid="cm-remove-page" disabled={!entry.enabled} onclick={entry.onRemove}><Icon name="remove-page" size={16} /></button>
              <button class="pill" type="button" aria-label="Add Page" title="Add Page" data-testid="cm-add-page" disabled={!entry.enabled} onclick={entry.onAdd}><Icon name="add-page" size={16} /></button>
              <button class="pill" type="button" aria-label="Resize Document to Fit Content" title="Resize Document to Fit Content. Available in Fixed-Size Document Layout." data-testid="cm-resize-fit" disabled={!entry.enabled} onclick={entry.onResize}><Icon name="resize-to-fit-content" size={16} /></button>
            </div>
          {:else if 'entries' in entry}
            <button class="menu-item" type="button" role="menuitem" aria-haspopup="menu" data-submenu data-testid={entry.id} onclick={() => void openPage([...path, entry.id])}>
              <span class="mi-check"></span><span class="mi-label">{entry.label}</span><Icon name="dir-right" size={16} />
            </button>
          {:else if 'run' in entry}
            <button
              class="menu-item"
              type="button"
              role={entry.checked === undefined ? 'menuitem' : 'menuitemcheckbox'}
              aria-checked={entry.checked === undefined ? undefined : entry.checked}
              disabled={entry.disabled === true}
              data-testid={entry.id}
              onclick={() => pick(entry)}
            >
              <span class="mi-check">{#if entry.checked}<Icon name="check" size={16} />{/if}</span>
              <span class="mi-label">{entry.label}</span>
              {#if entry.hint}<span class="mi-hint">{entry.hint}</span>{/if}
            </button>
          {/if}
        {/each}
      </div>
    {/key}
  </div>
</div>

<style>
  .menu {
    position: fixed;
    z-index: var(--z-menu);
    max-width: calc(100vw - 16px);
    border-radius: var(--radius-popover);
    background: var(--popover-bg);
    color: var(--text);
    box-shadow: 0 0 0 1px var(--border-soft), var(--shadow-1);
    outline: none;
  }
  .arrow { position: absolute; top: -6px; width: 14px; height: 14px; margin-left: -7px; border-radius: 3px 0 0; background: var(--popover-bg); transform: rotate(45deg); }
  .menu-scroll { position: relative; overflow: hidden auto; overscroll-behavior: contain; border-radius: inherit; }
  .menu-page { padding: 6px; display: flex; flex-direction: column; }
  .menu-page.sub { animation: page-in var(--normal) var(--ease); }
  @keyframes page-in { from { opacity: 0; transform: translateX(24px); } }
  .menu-head { padding: 6px 12px 2px 32px; font-size: 0.8rem; font-weight: 700; color: var(--text-dim); }
  .menu-item {
    display: flex;
    align-items: center;
    gap: 6px;
    width: 100%;
    min-height: 32px;
    padding: 2px 12px 2px 8px;
    border: 0;
    border-radius: 9px;
    background: transparent;
    color: var(--text);
    font-size: 0.93rem;
    text-align: left;
    cursor: pointer;
  }
  .menu-item:hover:not(:disabled), .menu-item:focus-visible { background: var(--hover); }
  .menu-item:active:not(:disabled) { background: var(--pressed); }
  .menu-item:disabled { opacity: 0.5; cursor: default; }
  .menu-back .mi-label { font-weight: 700; text-align: center; padding-right: 22px; }
  .mi-check { width: 18px; display: inline-flex; justify-content: center; flex: 0 0 auto; }
  .mi-label { flex: 1; min-width: 0; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .mi-hint { color: var(--text-dim); font-size: 0.87rem; white-space: nowrap; }
  .menu-sep { height: 1px; flex: 0 0 auto; background: var(--border); margin: 6px 0; }
  .menu-quick { display: flex; gap: 6px; padding: 3px; }
  .menu-quick > .pill { flex: 1 1 0; }
  .menu-quick .pill { min-width: 0; padding: 5px 4px; }
  .menu-quick .pill[aria-pressed='true'] { background: var(--button-hover); }
  .quick-main { flex: 1 1 0; }
  .menu-quick > .quick-end { flex: 0 0 34px; }
  .menu-quick .quick-value { flex: 2; font-variant-numeric: tabular-nums; }
  @media (hover: none) and (pointer: coarse) { .menu-item { min-height: 44px; } .menu-quick > .quick-end { flex-basis: 44px; } }
</style>
