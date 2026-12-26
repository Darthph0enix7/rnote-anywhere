<script lang="ts">
  // The sidebar of the window: two tabs, Workspace and Settings, as on
  // desktop Rnote. The Workspace tab lists the notebooks and files, the
  // Settings tab holds the preferences of the app and the page.
  import type { EngineConfig } from '../editor/config';
  import type { WorkspaceStore } from '../workspace';
  import { fade } from 'svelte/transition';
  import { duration, SIDEBAR_MS, spring } from './motion';
  import { ui, setPref } from './state.svelte';
  import Icon from './Icon.svelte';
  import WorkspaceBrowser from './WorkspaceBrowser.svelte';
  import SettingsPanel from './SettingsPanel.svelte';

  interface Props {
    store: WorkspaceStore | null;
    page: 'workspace' | 'settings';
    config: EngineConfig | null;
    fonts: string[];
    onChangeConfig: (next: EngineConfig) => void;
    onOpenNote: (ref: { workspace: string; segments: string[]; name: string }) => void;
    onFollowMove: (from: { workspace: string; segments: string[]; name: string }, to: { workspace: string; segments: string[]; name: string }) => void;
    onForgetEntry: (where: { workspace: string; segments: string[]; name: string }) => void;
    onNewNote: () => void;
    onCreateNote: (workspace: string, segments: string[]) => Promise<void>;
    /** The note of the active tab, if it is in a notebook. */
    openNote: { workspace: string; segments: string[]; name: string } | null;
    onClose: () => void;
    appMenuOpen: boolean;
    onAppMenu: (anchor: HTMLElement) => void;
  }

  let { store, page, config, fonts, onChangeConfig, onOpenNote, onFollowMove, onForgetEntry, onNewNote, onCreateNote, openNote, onClose, appMenuOpen, onAppMenu }: Props = $props();

  function pick(next: 'workspace' | 'settings'): void {
    setPref('sidebarPage', next);
  }
  const right = $derived(ui.prefs.v.leftHanded);
  /** Next to the page, the page moves along and gets narrower. Over the page, only the sidebar moves. */
  function slide(node: HTMLElement) {
    const width = node.offsetWidth;
    const over = ui.narrow.v;
    const side = right ? 'right' : 'left';
    return {
      duration: duration(SIDEBAR_MS),
      easing: spring,
      css: (_: number, u: number) => (over ? `transform: translateX(${(right ? u : -u) * width}px)` : `margin-${side}: ${-u * width}px`),
    };
  }
  /** Notes can be dragged from the list onto the page, also through the dimmed area. */
  let dragging = $state(false);
  let menuButton = $state<HTMLButtonElement | null>(null);
</script>

<svelte:window ondragstart={() => (dragging = true)} ondragend={() => (dragging = false)} ondrop={() => (dragging = false)} />

{#if ui.narrow.v}
  <!-- Over the page there is no room for both, so the rest is dimmed and closes the sidebar -->
  <div class={['shade', { dragging }]} role="presentation" transition:fade={{ duration: duration(SIDEBAR_MS), easing: spring }} onpointerdown={onClose}></div>
{/if}
<!-- On the left, unless the user chose the other side in the app menu -->
<aside
  class={['sidebar chrome', { right, over: ui.narrow.v }]}
  aria-label="Sidebar"
  data-testid="sidebar"
  transition:slide
>
  <div class="sb-head">
    <div class="sb-tabs" role="tablist" aria-label="Sidebar pages">
      <button class="sb-tab" type="button" role="tab" aria-selected={page === 'workspace'} data-testid="sidebar-tab-workspace" onclick={() => pick('workspace')}>
        <Icon name="workspacebrowser" size={16} /><span>Workspace</span>
      </button>
      <button class="sb-tab" type="button" role="tab" aria-selected={page === 'settings'} data-testid="sidebar-tab-settings" onclick={() => pick('settings')}>
        <Icon name="settings" size={16} /><span>Settings</span>
      </button>
    </div>
    {#if ui.narrow.v}
      <button class="icon-btn" type="button" aria-label="Close sidebar" title="Close sidebar" data-testid="sidebar-close" onclick={onClose}>
        <Icon name={right ? 'dir-right' : 'dir-left'} size={18} />
      </button>
    {:else}
      <button class="icon-btn" class:on={appMenuOpen} bind:this={menuButton} type="button" aria-label="Main menu" aria-haspopup="menu" aria-expanded={appMenuOpen} title="App Menu (F10)" data-testid="app-menu-toggle" onclick={() => menuButton && onAppMenu(menuButton)}>
        <svg viewBox="0 0 16 16" width="18" height="18" fill="currentColor" aria-hidden="true"><rect x="1" y="2" width="14" height="2" /><rect x="1" y="7" width="14" height="2" /><rect x="1" y="12" width="14" height="2" /></svg>
      </button>
    {/if}
  </div>
  <div class="sb-page">
    {#if page === 'workspace'}
      <div class="sb-fill sb-in"><WorkspaceBrowser {store} {onOpenNote} {onFollowMove} {onForgetEntry} {onNewNote} {onCreateNote} {openNote} /></div>
    {:else}
      <div class="sb-in"><SettingsPanel {config} {fonts} {onChangeConfig} /></div>
    {/if}
  </div>
</aside>

<style>
  .sidebar {
    flex: 0 0 var(--sidebar-width);
    width: var(--sidebar-width);
    height: 100%;
    min-height: 0;
    display: flex;
    flex-direction: column;
    background: var(--app-bg);
    border-right: 1px solid var(--border-soft);
    z-index: calc(var(--z-header) + 2);
    /* Its many rows need no new layout while it moves */
    contain: layout style;
  }
  .sidebar.right { border-right: 0; border-left: 1px solid var(--border-soft); }
  .sidebar.over { position: absolute; top: 0; bottom: 0; left: 0; width: min(var(--sidebar-width), 92vw); box-shadow: var(--shadow-2); }
  .sidebar.over.right { left: auto; right: 0; }
  .shade { position: absolute; inset: 0; z-index: calc(var(--z-header) + 1); background: var(--scrim); }
  .shade.dragging { pointer-events: none; }
  .sb-head { display: flex; align-items: center; gap: 6px; flex: 0 0 auto; height: var(--header-height); padding: 0 6px; background: var(--header-bg); border-bottom: 1px solid var(--border-soft); }
  .sb-tabs { flex: 1; display: flex; justify-content: center; gap: 4px; }
  .sb-tab {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 2px;
    width: 100px;
    height: calc(var(--header-height) - 7px);
    padding: 2px 8px;
    border: 0;
    border-radius: 9px;
    background: transparent;
    color: var(--text);
    font-size: 0.72rem;
    font-weight: 700;
    cursor: pointer;
    transition: background var(--normal) var(--ease);
  }
  .sb-tab:hover { background: var(--hover); }
  .sb-tab[aria-selected='true'] { background: var(--selected); }
  .sb-page { flex: 1 1 auto; min-height: 0; overflow: auto; overscroll-behavior: contain; }
  .sb-fill { height: 100%; }
  /* Not a Svelte transition: that reads the style of the page, which costs a layout of all its rows */
  .sb-in { animation: sb-in var(--fast) var(--ease); }
  @keyframes sb-in { from { opacity: 0; } }
</style>
