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
  export type MenuEntry = MenuItem | MenuSeparator | MenuHeader;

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

  $effect(() => {
    const node = el;
    if (!node) return;
    const rect = node.getBoundingClientRect();
    const vw = window.innerWidth;
    const vh = window.innerHeight;
    // Keep the menu inside the window, opening to the left or upward when needed.
    let l = x;
    if (l + rect.width > vw - 8) l = Math.max(8, vw - rect.width - 8);
    let t = y;
    if (t + rect.height > vh - 8) t = Math.max(8, y - rect.height);
    left = l;
    top = t;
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
  style="left: {left}px; top: {top}px; width: {width}px"
  onkeydown={onKeyDown}
>
  {#each entries as entry (entry.id)}
    {#if 'separator' in entry}
      <div class="menu-sep" role="separator"></div>
    {:else if 'header' in entry}
      <div class="menu-head">{entry.header}</div>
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
  @media (hover: none) and (pointer: coarse) { .menu-item { min-height: 46px; } }
</style>
