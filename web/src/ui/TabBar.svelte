<script lang="ts">
  // The row of open tabs under the header, as on desktop Rnote, with a
  // per-tab menu (Move Left, Move Right, Close). Hidden when only one empty
  // tab is open.
  import type { TabView } from './types';
  import Icon from './Icon.svelte';

  interface Props {
    tabs: TabView[];
    activeId: number;
    onSelect: (id: number) => void;
    onClose: (id: number) => void;
    onMenu: (id: number, anchor: HTMLElement) => void;
    onNewTab: () => void;
  }

  let { tabs, activeId, onSelect, onClose, onMenu, onNewTab }: Props = $props();
</script>

{#if tabs.length > 1}
  <div class="tabbar chrome" role="tablist" aria-label="Open notes" data-testid="tabbar">
    {#each tabs as tab (tab.id)}
      <div class="tab" class:active={tab.id === activeId} role="presentation">
        <button
          class="tab-btn"
          type="button"
          role="tab"
          aria-selected={tab.id === activeId}
          title={tab.title}
          data-testid="tab-{tab.id}"
          onclick={() => onSelect(tab.id)}
        >
          {#if tab.dirty}<span class="tab-dot" aria-label="Unsaved changes"></span>{/if}
          <span class="tab-title">{tab.title}</span>
        </button>
        <button
          class="tab-close"
          type="button"
          aria-label="Close {tab.title}"
          title="Close ({tab.id === activeId ? 'Ctrl+W' : ''})"
          data-testid="tab-close-{tab.id}"
          onclick={(e) => { e.stopPropagation(); onClose(tab.id); }}
        >
          <Icon name="close" size={14} />
        </button>
        <button
          class="tab-more"
          type="button"
          aria-label="Tab menu for {tab.title}"
          aria-haspopup="menu"
          data-testid="tab-menu-{tab.id}"
          onclick={(e) => onMenu(tab.id, e.currentTarget as HTMLElement)}
        >
          <Icon name="dots" size={14} />
        </button>
      </div>
    {/each}
    <button class="tab-add" type="button" aria-label="New tab" title="New tab" data-testid="tab-add" onclick={onNewTab}>
      <Icon name="plus" size={16} />
    </button>
  </div>
{/if}

<style>
  .tabbar {
    display: flex;
    align-items: stretch;
    gap: 2px;
    height: 40px;
    padding: 4px 8px 0;
    background: var(--header-bg);
    border-bottom: 1px solid var(--border-soft);
    overflow-x: auto;
    scrollbar-width: thin;
    flex: 0 0 auto;
  }
  .tab {
    display: flex;
    align-items: center;
    min-width: 0;
    max-width: 240px;
    border-radius: 10px 10px 0 0;
    background: transparent;
  }
  .tab.active { background: var(--surface); box-shadow: 0 -1px 0 var(--border-soft), 1px 0 0 var(--border-soft), -1px 0 0 var(--border-soft); }
  .tab-btn {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    min-width: 0;
    height: 36px;
    padding: 0 4px 0 12px;
    border: 0;
    background: transparent;
    color: var(--text-dim);
    font: inherit;
    font-size: 0.84rem;
    cursor: pointer;
  }
  .tab.active .tab-btn { color: var(--text); font-weight: 600; }
  .tab-title { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .tab-dot { width: 7px; height: 7px; border-radius: 50%; background: var(--accent-strong); flex: 0 0 auto; }
  .tab-close, .tab-more {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 28px;
    height: 28px;
    min-width: 28px;
    padding: 0;
    border: 0;
    border-radius: 50%;
    background: transparent;
    color: var(--text-dim);
    cursor: pointer;
    flex: 0 0 auto;
  }
  .tab-close:hover, .tab-more:hover { background: var(--hover); color: var(--text); }
  .tab-add {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 32px;
    height: 32px;
    margin-top: 3px;
    border: 0;
    border-radius: 8px;
    background: transparent;
    color: var(--text-dim);
    cursor: pointer;
  }
  .tab-add:hover { background: var(--hover); color: var(--text); }
  @media (max-width: 560px) {
    .tab { max-width: 170px; }
    .tab-more { display: none; }
  }
</style>
