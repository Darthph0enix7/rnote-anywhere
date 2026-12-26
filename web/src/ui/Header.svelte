<script lang="ts">
  // The header bar of the window, after desktop Rnote: sidebar toggle, new
  // tab, tab overview, focus mode, the centred title with its unsaved dot and
  // file line, save, the canvas menu, the app menu, and the zoom controls.
  import { ui, toggleSidebar, toggleFocusMode } from './state.svelte';
  import { keyHint } from './platform';
  import Icon from './Icon.svelte';

  interface Props {
    title: string;
    subtitle: string;
    dirty: boolean;
    canSave: boolean;
    saveState: string;
    zoom: number;
    hasEditor: boolean;
    fixedSize: boolean;
    canvasMenuOpen: boolean;
    appMenuOpen: boolean;
    onNewTab: () => void;
    onOverview: () => void;
    onSave: () => void;
    onCanvasMenu: (anchor: HTMLElement) => void;
    onAppMenu: (anchor: HTMLElement) => void;
    onZoomOut: () => void;
    onZoomReset: () => void;
    onZoomIn: () => void;
    onZoomFit: () => void;
    onAddPage: () => void;
    onRemovePage: () => void;
    onResizeFit: () => void;
  }

  let { title, subtitle, dirty, canSave, saveState, zoom, hasEditor, fixedSize,
    canvasMenuOpen, appMenuOpen, onNewTab, onOverview, onSave, onCanvasMenu, onAppMenu,
    onZoomOut, onZoomReset, onZoomIn, onZoomFit, onAddPage, onRemovePage, onResizeFit }: Props = $props();

  // Zoom and page buttons live in the canvas menu (App builds it); the header
  // only keeps the props so that callers stay unchanged.
  void zoom;
  void hasEditor;
  void fixedSize;
  void onZoomOut;
  void onZoomReset;
  void onZoomIn;
  void onZoomFit;
  void onAddPage;
  void onRemovePage;
  void onResizeFit;

  let canvasBtn = $state<HTMLButtonElement | null>(null);
  let appBtn = $state<HTMLButtonElement | null>(null);

  const sidebar = $derived(ui.prefs.v.sidebar);
  const focus = $derived(ui.prefs.v.focusMode);
  const leftHanded = $derived(ui.prefs.v.leftHanded);
  /** Beside the page, the sidebar has the app menu in its own header. */
  const menuInSidebar = $derived(sidebar && !ui.narrow.v);

  function saveLabel(): string {
    if (!canSave) return 'Save';
    if (saveState === 'saving') return 'Saving…';
    if (saveState === 'failed') return 'Save failed';
    return 'Save';
  }
</script>

<header class="headerbar chrome" data-testid="headerbar">
  <div class="hb-side hb-start">
    {#if !leftHanded}
      <button
        class="icon-btn"
        class:on={sidebar}
        type="button"
        aria-label="Show/Hide Sidebar"
        aria-pressed={sidebar}
        title="Show/Hide Sidebar"
        data-testid="sidebar-toggle"
        onclick={() => toggleSidebar(ui.prefs.v.sidebarPage)}
      >
        <Icon name="sidebar-reveal" size={18} />
      </button>
    {/if}
    <button class="icon-btn" type="button" aria-label="New tab" title="New tab ({keyHint('Ctrl', 'T')})" data-testid="new-tab" onclick={onNewTab}>
      <Icon name="tab-new" size={18} />
    </button>
    <button class="icon-btn" type="button" aria-label="View open tabs" title="View open tabs ({keyHint('Ctrl', 'Shift', 'O')})" data-testid="overview-toggle" onclick={onOverview}>
      <svg viewBox="0 0 16 16" width="18" height="18" fill="currentColor" aria-hidden="true"><rect x="1" y="1" width="6" height="6" rx="1" /><rect x="9" y="1" width="6" height="6" rx="1" /><rect x="1" y="9" width="6" height="6" rx="1" /><rect x="9" y="9" width="6" height="6" rx="1" /></svg>
    </button>
    <button class="icon-btn" class:on={focus} type="button" aria-label={focus ? 'Leave focus mode' : 'Focus mode'} aria-pressed={focus} title={focus ? 'Leave focus mode' : 'Focus mode'} data-testid="focus-toggle" onclick={toggleFocusMode}>
      <Icon name="focus-mode" size={18} />
    </button>
  </div>

  <div class="hb-title" data-testid="title-area">
    <div class="title-line">
      {#if dirty}<span class="unsaved-dot" aria-label="Unsaved changes" title="Unsaved changes" data-testid="unsaved-dot">•</span>{/if}
      <h1 class={['doc-title', { unsaved: dirty }]} data-testid="doc-title" title={title}>{title}</h1>
    </div>
    <p class="doc-sub" data-testid="doc-sub" title={subtitle}>{subtitle}</p>
  </div>

  <div class="hb-side hb-end">
    <button
      class="icon-btn save-btn"
      class:busy={saveState === 'saving'}
      class:failed={saveState === 'failed'}
      type="button"
      aria-label={saveLabel()}
      title="{saveLabel()} ({keyHint('Ctrl', 'S')})"
      data-testid="save-button"
      data-state={saveState}
      disabled={!canSave}
      onclick={onSave}
    >
      <Icon name="save" size={18} />
    </button>
    <button
      class="icon-btn"
      class:on={canvasMenuOpen}
      bind:this={canvasBtn}
      type="button"
      aria-label="Canvas menu"
      aria-haspopup="menu"
      aria-expanded={canvasMenuOpen}
      title="Canvas menu (F9)"
      data-testid="canvas-menu-toggle"
      onclick={() => canvasBtn && onCanvasMenu(canvasBtn)}
    >
      <Icon name="canvasmenu" size={18} />
    </button>
    {#if !menuInSidebar}
    <button
      class="icon-btn"
      class:on={appMenuOpen}
      bind:this={appBtn}
      type="button"
      aria-label="Main menu"
      aria-haspopup="menu"
      aria-expanded={appMenuOpen}
      title="Main menu (F10)"
      data-testid="app-menu-toggle"
      onclick={() => appBtn && onAppMenu(appBtn)}
    >
      <svg viewBox="0 0 16 16" width="18" height="18" fill="currentColor" aria-hidden="true"><rect x="1" y="2" width="14" height="2" /><rect x="1" y="7" width="14" height="2" /><rect x="1" y="12" width="14" height="2" /></svg>
    </button>
    {/if}
    {#if leftHanded}
      <button
        class="icon-btn"
        class:on={sidebar}
        type="button"
        aria-label="Show/Hide Sidebar"
        aria-pressed={sidebar}
        title="Show/Hide Sidebar"
        data-testid="sidebar-toggle-left"
        onclick={() => toggleSidebar(ui.prefs.v.sidebarPage)}
      >
        <Icon name="sidebar-reveal" size={18} />
      </button>
    {/if}
  </div>
</header>

<style>
  .headerbar {
    display: flex;
    align-items: center;
    gap: 8px;
    height: var(--header-height);
    padding: 0 6px;
    background: var(--header-bg);
    color: var(--text);
    border-bottom: 1px solid var(--border-soft);
    position: relative;
    z-index: var(--z-header);
    flex: 0 0 auto;
  }
  .hb-side { display: flex; align-items: center; gap: 2px; flex: 0 0 auto; }
  .hb-title {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    line-height: 1.15;
  }
  .title-line { display: flex; align-items: center; gap: 6px; max-width: 100%; }
  .unsaved-dot { font-size: 1.1rem; line-height: 0.6; }
  .doc-title {
    margin: 0;
    font-size: 0.95rem;
    font-weight: 700;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
    max-width: 100%;
  }
  .doc-title.unsaved { font-style: italic; }
  .doc-sub {
    margin: 0;
    font-size: 0.72rem;
    color: var(--text-dim);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
    max-width: 100%;
  }
  .save-btn.busy { opacity: 0.7; }
  .save-btn.failed { color: var(--danger); }
  @media (max-width: 720px) {
    .doc-sub { display: none; }
    .headerbar { padding: 0 4px; gap: 2px; }
  }
  @media (max-width: 420px) {
    .hb-start :global(button[data-testid='overview-toggle']) { display: none; }
  }
  @media (hover: none) and (pointer: coarse) {
    .headerbar :global(button) { min-width: 44px; min-height: 44px; }
  }
</style>
