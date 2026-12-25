<script lang="ts">
  // The overview of open notes, after the desktop's tab overview: a card per
  // note, with a small picture of what the note shows, and a + card to make a
  // new one. The pictures are taken by the opening window (App), not here, so
  // they are only made when the overview opens or a note changed.
  import type { TabView } from './types';
  import Icon from './Icon.svelte';

  interface Props {
    tabs: TabView[];
    activeId: number;
    onSelect: (id: number) => void;
    onClose: (id: number) => void;
    onNewTab: () => void;
    onCloseOverview: () => void;
    /** A small canvas of what each note shows, by note id. */
    thumbs?: Map<number, HTMLCanvasElement>;
  }
  let { tabs, activeId, onSelect, onClose, onNewTab, onCloseOverview, thumbs = new Map() }: Props = $props();

  /** Moves the note's picture into the card, and removes the one before. */
  function showThumb(node: HTMLElement, canvas: HTMLCanvasElement | null | undefined) {
    let current: HTMLCanvasElement | null = null;
    const apply = (next: HTMLCanvasElement | null | undefined) => {
      const c = next ?? null;
      if (c === current) return;
      node.replaceChildren();
      current = c;
      if (c) {
        c.classList.add('ov-thumb-canvas');
        node.append(c);
      }
    };
    apply(canvas);
    return { update: apply };
  }
</script>

<div class="overview" role="dialog" aria-label="Open notes" aria-modal="true" data-testid="overview">
  <div class="ov-head">
    <h2>Open notes</h2>
    <button class="icon-btn" type="button" aria-label="Close overview" data-testid="overview-close" onclick={onCloseOverview}><Icon name="close" size={20} /></button>
  </div>
  <div class="ov-grid">
    {#each tabs as tab (tab.id)}
      {@const picture = tab.kind === 'empty' ? undefined : thumbs.get(tab.id)}
      <div class="ov-card" class:active={tab.id === activeId} data-testid="overview-card-{tab.id}">
        <button class="ov-main" type="button" aria-label="{tab.title}" onclick={() => onSelect(tab.id)}>
          <span class="ov-thumb" aria-hidden="true">
            {#if tab.dirty}<span class="ov-dot" title="Unsaved changes"></span>{/if}
            {#if picture}
              <span class="ov-pic" data-testid="overview-thumb-{tab.id}" use:showThumb={picture}></span>
            {:else}
              <Icon name={tab.kind === 'empty' ? 'new' : tab.ref ? 'note' : 'file'} size={40} />
            {/if}
          </span>
          <span class="ov-title">{tab.title}</span>
          <span class="ov-sub">{tab.ref ? 'In the notebook' : tab.fileName ?? 'Not saved yet'}</span>
        </button>
        <button class="icon-btn ov-close" type="button" aria-label="Close {tab.title}" onclick={() => onClose(tab.id)}><Icon name="close" size={16} /></button>
      </div>
    {/each}
    <button class="ov-card ov-new" type="button" data-testid="overview-new" onclick={onNewTab}>
      <span class="ov-thumb"><Icon name="plus" size={36} /></span>
      <span class="ov-title">New note</span>
    </button>
  </div>
</div>

<style>
  .overview {
    position: absolute;
    inset: 0;
    z-index: 35;
    background: var(--app-bg);
    display: flex;
    flex-direction: column;
  }
  .ov-head { display: flex; align-items: center; justify-content: space-between; padding: 12px 16px; }
  .ov-head h2 { margin: 0; font-size: 1.05rem; }
  .ov-grid {
    flex: 1;
    overflow: auto;
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(180px, 1fr));
    gap: 14px;
    padding: 8px 16px 24px;
    align-content: start;
  }
  .ov-card {
    position: relative;
    display: flex;
    flex-direction: column;
    align-items: stretch;
    gap: 6px;
    padding: 10px;
    border: 1px solid var(--border);
    border-radius: 14px;
    background: var(--surface);
    color: var(--text);
    cursor: pointer;
    text-align: center;
  }
  .ov-card:hover { border-color: var(--accent); }
  .ov-card.active { border-color: var(--accent); box-shadow: 0 0 0 2px var(--accent-soft); }
  .ov-main { display: flex; flex-direction: column; align-items: center; gap: 6px; min-height: 0; border: 0; background: transparent; color: inherit; font: inherit; cursor: pointer; padding: 4px; }
  .ov-thumb { position: relative; display: inline-flex; align-items: center; justify-content: center; width: 100%; aspect-ratio: 4 / 3; border-radius: 10px; background: var(--surface-2); color: var(--text-dim); overflow: hidden; }
  .ov-pic { display: inline-flex; align-items: center; justify-content: center; width: 100%; height: 100%; padding: 6px; }
  .ov-pic :global(.ov-thumb-canvas) { display: block; max-width: 100%; max-height: 100%; width: auto; height: auto; object-fit: contain; border-radius: 4px; box-shadow: 0 1px 4px rgb(0 0 0 / 20%); background: #fff; }
  .ov-dot { position: absolute; top: 6px; right: 6px; width: 9px; height: 9px; border-radius: 50%; background: var(--accent-strong); }
  .ov-title { font-weight: 600; font-size: 0.88rem; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 100%; }
  .ov-sub { font-size: 0.74rem; color: var(--text-dim); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 100%; }
  .ov-close { position: absolute; top: 4px; right: 4px; min-width: 32px; min-height: 32px; padding: 4px; background: var(--surface); }
  .ov-new { justify-content: center; align-items: center; min-height: 120px; border-style: dashed; }
</style>
