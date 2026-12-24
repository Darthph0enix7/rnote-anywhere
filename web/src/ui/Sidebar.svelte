<script lang="ts">
  // The sidebar of the window: two tabs, Workspace and Settings, as on
  // desktop Rnote. The Workspace tab lists the notebooks and files, the
  // Settings tab holds the preferences of the app and the page.
  import type { EngineConfig } from '../editor/config';
  import type { WorkspaceStore } from '../workspace';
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
    onClose: () => void;
  }

  let { store, page, config, fonts, onChangeConfig, onOpenNote, onFollowMove, onForgetEntry, onNewNote, onClose }: Props = $props();

  function pick(next: 'workspace' | 'settings'): void {
    setPref('sidebarPage', next);
  }
</script>

<!-- Desktop puts the sidebar on the left for a right-handed user; left-handed swaps the side. -->
<aside class="sidebar chrome" class:right={ui.prefs.v.leftHanded} aria-label="Sidebar" data-testid="sidebar">
  <div class="sb-tabs" role="tablist" aria-label="Sidebar pages">
    <button
      class="sb-tab"
      class:on={page === 'workspace'}
      type="button"
      role="tab"
      aria-selected={page === 'workspace'}
      data-testid="sidebar-tab-workspace"
      onclick={() => pick('workspace')}
    >
      <Icon name="folder" size={18} /> <span>Workspace</span>
    </button>
    <button
      class="sb-tab"
      class:on={page === 'settings'}
      type="button"
      role="tab"
      aria-selected={page === 'settings'}
      data-testid="sidebar-tab-settings"
      onclick={() => pick('settings')}
    >
      <Icon name="gear" size={18} /> <span>Settings</span>
    </button>
    <button class="icon-btn sb-close" type="button" aria-label="Close sidebar" title="Close sidebar" data-testid="sidebar-close" onclick={onClose}>
      <Icon name="close" size={18} />
    </button>
  </div>
  <div class="sb-page">
    {#if page === 'workspace'}
      <WorkspaceBrowser {store} {onOpenNote} {onFollowMove} {onForgetEntry} {onNewNote} />
    {:else}
      <SettingsPanel {config} {fonts} {onChangeConfig} />
    {/if}
  </div>
</aside>

<style>
  .sidebar {
    flex: 0 0 auto;
    width: 340px;
    max-width: 42vw;
    height: 100%;
    display: flex;
    flex-direction: column;
    background: var(--surface-2);
    border-right: 1px solid var(--border-soft);
    order: -1;
    min-height: 0;
    z-index: 20;
  }
  .sidebar.right { border-right: 0; border-left: 1px solid var(--border-soft); order: 0; }
  .sb-tabs {
    display: flex;
    align-items: center;
    gap: 2px;
    padding: 6px 6px 0 10px;
    border-bottom: 1px solid var(--border-soft);
    flex: 0 0 auto;
  }
  .sb-tab {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    min-height: 40px;
    padding: 4px 12px;
    border: 0;
    border-bottom: 2px solid transparent;
    background: transparent;
    color: var(--text-dim);
    font: inherit;
    font-size: 0.86rem;
    font-weight: 600;
    cursor: pointer;
  }
  .sb-tab:hover { color: var(--text); }
  .sb-tab.on { color: var(--text); border-bottom-color: var(--accent); }
  .sb-close { margin-left: auto; }
  .sb-page { flex: 1 1 auto; min-height: 0; overflow: auto; overscroll-behavior: contain; }
  @media (max-width: 900px) {
    .sidebar { width: 300px; max-width: 86vw; }
  }
  @media (max-width: 620px) {
    .sidebar {
      position: absolute;
      top: 0; left: 0; bottom: 0;
      width: min(340px, 92vw);
      max-width: none;
      z-index: 30;
      box-shadow: var(--shadow-2);
    }
    .sidebar.right { right: 0; left: auto; }
    .sb-tab span { display: none; }
  }
</style>
