<script lang="ts">
  // The live preview inside the export dialogs, after desktop Rnote's
  // RnStrokeContentPreview: a picture of the current page and, when there is
  // more than one page, the paging controls: previous, a Page entry, the page
  // count, next. The page number is 1-based for the user, as on desktop; an
  // entry outside the range or not a number is marked as an error.
  import { untrack } from 'svelte';
  import Icon from './Icon.svelte';

  interface Props {
    /** 1-based page being shown. */
    page: number;
    /** How many pages there are. */
    count: number;
    /** The picture of the current page, or null while it is being made. */
    src: string | null;
    busy?: boolean;
    error?: string | null;
    onPage: (page: number) => void;
  }
  let { page, count, src, busy = false, error = null, onPage }: Props = $props();

  /** The text in the Page entry, separate from the page until it parses. */
  let entry = $state(String(page));
  let entryError = $state(false);
  let lastPage = page;

  // Show the page number when the page changes from somewhere else (a button,
  // or the count shrank after an option changed). A typed entry stays as it is
  // so an error can be seen and corrected.
  $effect(() => {
    const next = page;
    untrack(() => {
      if (next === lastPage) return;
      lastPage = next;
      entry = String(next);
      entryError = false;
    });
  });

  function valid(value: string): number | null {
    if (!/^\d+$/.test(value.trim())) return null;
    const n = Number(value.trim());
    if (!Number.isInteger(n) || n < 1 || n > count) return null;
    return n;
  }

  function onEntryInput(value: string): void {
    entry = value;
    const n = valid(value);
    entryError = n === null;
    if (n !== null) onPage(n);
  }

  function onEntryDone(): void {
    const n = valid(entry);
    if (n === null) {
      // Back to the page that is shown, like desktop's update_paintable_content.
      entry = String(page);
      entryError = false;
    } else {
      onPage(n);
      entry = String(n);
    }
  }

  const prevDisabled = $derived(page <= 1);
  const nextDisabled = $derived(page >= count || count <= 0);
</script>

<div class="preview" data-testid="export-preview">
  <div class="pv-frame" data-testid="export-preview-frame" aria-label="Preview">
    {#if error}
      <p class="pv-error" role="alert" data-testid="export-preview-error">{error}</p>
    {:else if src}
      <img class="pv-image" src={src} alt="Page {page} of {count}" draggable="false" data-testid="export-preview-image" />
    {:else}
      <span class="pv-msg" data-testid="export-preview-busy">{busy ? 'Preparing the preview…' : 'Nothing to show'}</span>
    {/if}
    {#if busy && src && !error}<span class="pv-spinner" aria-hidden="true"></span>{/if}
  </div>
  {#if count > 1}
    <div class="pv-controls" role="group" aria-label="Pages" data-testid="export-preview-controls">
      <button class="pv-btn" type="button" aria-label="Previous page" title="Previous page" data-testid="export-preview-prev" disabled={prevDisabled} onclick={() => onPage(page - 1)}>
        <Icon name="left" size={16} />
      </button>
      <input
        class="pv-entry"
        class:error={entryError}
        type="text"
        inputmode="numeric"
        autocomplete="off"
        maxlength="4"
        aria-label="Page"
        aria-invalid={entryError}
        placeholder="Page"
        data-testid="export-preview-page"
        value={entry}
        oninput={(e) => onEntryInput((e.currentTarget as HTMLInputElement).value)}
        onblur={onEntryDone}
        onkeydown={(e) => {
          if (e.key === 'Enter') { e.preventDefault(); onEntryDone(); (e.currentTarget as HTMLInputElement).blur(); }
          else if (e.key === 'ArrowUp' && !nextDisabled) { e.preventDefault(); onPage(page + 1); }
          else if (e.key === 'ArrowDown' && !prevDisabled) { e.preventDefault(); onPage(page - 1); }
        }}
      />
      <button class="pv-btn pv-count" type="button" disabled aria-label="Page count" data-testid="export-preview-count">{count}</button>
      <button class="pv-btn" type="button" aria-label="Next page" title="Next page" data-testid="export-preview-next" disabled={nextDisabled} onclick={() => onPage(page + 1)}>
        <Icon name="right" size={16} />
      </button>
    </div>
  {/if}
</div>

<style>
  .preview { display: flex; flex-direction: column; gap: 6px; min-height: 0; }
  .pv-frame {
    position: relative;
    display: flex;
    align-items: center;
    justify-content: center;
    width: 100%;
    height: min(340px, 46vh);
    min-height: 160px;
    border: 1px solid var(--border-soft);
    border-radius: 12px;
    background: var(--surface-2);
    overflow: hidden;
  }
  .pv-image { max-width: 96%; max-height: 96%; width: auto; height: auto; object-fit: contain; box-shadow: 0 1px 4px rgb(0 0 0 / 18%); background: #fff; }
  .pv-msg, .pv-error { margin: 0; padding: 12px; font-size: 0.84rem; color: var(--text-dim); text-align: center; }
  .pv-error { color: var(--danger); }
  .pv-spinner {
    position: absolute;
    top: 8px;
    right: 8px;
    width: 16px;
    height: 16px;
    border-radius: 50%;
    border: 2px solid var(--border);
    border-top-color: var(--accent);
    animation: pv-spin 800ms linear infinite;
  }
  @keyframes pv-spin { to { transform: rotate(360deg); } }
  @media (prefers-reduced-motion: reduce) { .pv-spinner { animation: none; } }
  .pv-controls { display: flex; align-items: center; justify-content: center; gap: 8px; }
  .pv-btn {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 38px;
    height: 38px;
    padding: 0 8px;
    border: 1px solid var(--border);
    border-radius: 9px;
    background: var(--surface-2);
    color: var(--text);
    font: inherit;
    font-size: 0.84rem;
    font-variant-numeric: tabular-nums;
    cursor: pointer;
  }
  .pv-btn:hover:not(:disabled) { background: var(--hover); }
  .pv-btn:disabled { opacity: 0.45; cursor: default; }
  .pv-count { cursor: default; min-width: 34px; }
  .pv-entry {
    width: 64px;
    height: 38px;
    padding: 0 6px;
    border: 1px solid var(--border);
    border-radius: 9px;
    background: var(--surface);
    color: var(--text);
    font: inherit;
    font-size: 0.9rem;
    font-variant-numeric: tabular-nums;
    text-align: center;
  }
  .pv-entry:focus-visible { border-color: var(--accent); outline: none; box-shadow: 0 0 0 3px var(--accent-soft); }
  .pv-entry.error { border-color: var(--danger); box-shadow: 0 0 0 2px var(--danger-soft); }
  @media (max-height: 600px) {
    .pv-frame { height: min(28vh, 190px); }
  }
  @media (max-width: 699px) {
    .pv-frame { height: min(220px, 32vh); }
  }
</style>
