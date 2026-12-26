<script lang="ts">
  // One notebook in the strip: a small coloured book with the desktop's shape
  // (crates/rnote-ui/data/ui/style.css .workspacerow), the notebook icon and the
  // first two letters of its name.
  import type { Workspace } from '../../workspace';
  import { notebookIconName } from '../../workspace';
  import { bookStyle, firstTwoLetters } from './notebook-model';
  import Icon from '../Icon.svelte';

  interface Props {
    workspace: Workspace;
    selected: boolean;
    onSelect: () => void;
  }
  let { workspace, selected, onSelect }: Props = $props();

  const letters = $derived(firstTwoLetters(workspace.name));
  const needsPermission = $derived(workspace.kind === 'folder' && (workspace.permission === 'prompt' || workspace.permission === 'denied'));
  const where = $derived(workspace.kind === 'folder' ? 'A folder on this computer' : 'In this browser');
  const tip = $derived(`${workspace.name}\n${where}`);
</script>

<button
  class="book-row"
  class:on={selected}
  type="button"
  role="option"
  aria-selected={selected}
  aria-label={workspace.name + (needsPermission ? ', needs access allowed' : '')}
  title={tip}
  data-testid="workspace-{workspace.id}"
  onclick={onSelect}
>
  <span class="book" style={bookStyle(workspace.color)} aria-hidden="true">
    <span class="book-icon"><Icon name={notebookIconName(workspace.icon)} size={16} /></span>
    <span class="book-name">{letters}</span>
    {#if needsPermission}<span class="book-lock"><Icon name="lock" size={11} /></span>{/if}
  </span>
</button>

<style>
  .book-row {
    display: flex;
    align-items: center;
    justify-content: center;
    flex: 0 0 auto;
    width: 100%;
    height: 50px;
    min-height: 44px;
    padding: 0;
    border: 0;
    background: transparent;
    cursor: pointer;
    outline: none;
    transition: background var(--fast) var(--ease);
  }
  .book-row:hover { background: var(--hover); }
  .book-row.on { background: var(--selected); }
  .book-row:focus-visible { box-shadow: inset 0 0 0 2px var(--accent-line); }
  .book {
    position: relative;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 1px;
    width: 34px;
    height: 44px;
    padding: 3px;
    box-sizing: border-box;
    border-radius: 0 3px 3px 0;
    background-image: var(--book-bg);
    box-shadow: var(--book-shadow);
    color: var(--book-fg);
    opacity: 0.75;
    /* The desktop's .workspacerow: transition: opacity .1s (crates/rnote-ui/data/ui/style.css). */
    transition: opacity 100ms var(--ease), transform var(--fast) var(--ease);
  }
  .book-row:hover .book, .book-row.on .book, .book-row:focus-visible .book { opacity: 1; }
  @media (prefers-reduced-motion: reduce) {
    .book { transition: none; }
  }
  .book-row:active .book { transform: scale(0.96); }
  .book-icon { display: inline-flex; line-height: 0; }
  .book-name {
    font-size: 11px;
    line-height: 11px;
    font-weight: 700;
    max-width: 100%;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    text-align: center;
  }
  .book-lock {
    position: absolute;
    right: 1px;
    bottom: 1px;
    display: inline-flex;
    color: var(--book-fg);
  }
  @media (hover: none) and (pointer: coarse) {
    .book-row { height: 58px; }
    .book { width: 38px; height: 48px; }
  }
</style>
