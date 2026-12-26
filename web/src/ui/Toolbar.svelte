<script lang="ts">
  // The toolbar at the bottom centre: the six pens, then undo and redo.
  import type { PenStyle } from '../editor/editor';
  import { ui } from './state.svelte';
  import { keyHint } from './platform';
  import Icon from './Icon.svelte';

  interface Props {
    tool: PenStyle | null;
    canUndo: boolean;
    canRedo: boolean;
    onTool: (tool: PenStyle) => void;
    onUndo: () => void;
    onRedo: () => void;
    onToolBlocked: () => void;
  }

  let { tool, canUndo, canRedo, onTool, onUndo, onRedo, onToolBlocked }: Props = $props();

  // The six pens, in the order of the desktop pen picker (penpicker.ui). The icons are desktop's.
  const pens: { id: PenStyle; label: string; icon: string; hint: string }[] = [
    { id: 'brush', label: 'Brush', icon: 'pen-brush', hint: '1' },
    { id: 'shaper', label: 'Shaper', icon: 'pen-shaper', hint: '2' },
    { id: 'typewriter', label: 'Typewriter', icon: 'pen-typewriter', hint: '3' },
    { id: 'eraser', label: 'Eraser', icon: 'pen-eraser', hint: '4' },
    { id: 'selector', label: 'Selector', icon: 'pen-selector', hint: '5' },
    { id: 'tools', label: 'Tools', icon: 'pen-tools', hint: '6' },
  ];

  function pick(id: PenStyle): void {
    onToolBlocked();
    if (ui.config.v && ui.settingsPinned.v) {
      // The user opened another tool's settings bar; keep it open.
    }
    onTool(id);
  }
</script>

<div class="toolbar floating chrome" role="toolbar" aria-label="Drawing tools" data-testid="toolbar">
  <div class="pens" role="radiogroup" aria-label="Pen">
    {#each pens as pen (pen.id)}
      <button
        class="tool-btn"
        class:active={tool === pen.id}
        type="button"
        role="radio"
        aria-checked={tool === pen.id}
        aria-label={pen.label}
        title="{pen.label} ({keyHint('Ctrl', pen.hint)})"
        data-testid="tool-{pen.id}"
        onclick={() => pick(pen.id)}
      >
        <Icon name={pen.icon} size={18} />
      </button>
    {/each}
  </div>
  <span class="tb-sep" aria-hidden="true"></span>
  <button
    class="tool-btn step"
    type="button"
    aria-label="Undo"
    title="Undo ({keyHint('Ctrl', 'Z')})"
    data-testid="undo"
    disabled={!canUndo}
    onclick={onUndo}
  >
    <Icon name="edit-undo" size={18} />
  </button>
  <button
    class="tool-btn step"
    type="button"
    aria-label="Redo"
    title="Redo ({keyHint('Ctrl', 'Shift', 'Z')})"
    data-testid="redo"
    disabled={!canRedo}
    onclick={onRedo}
  >
    <Icon name="edit-redo" size={18} />
  </button>
</div>

<style>
  .toolbar {
    position: absolute;
    left: 50%;
    bottom: 9px;
    transform: translateX(-50%);
    z-index: var(--z-floating);
    display: flex;
    align-items: center;
    gap: 5px;
    padding: 6px;
    border-radius: var(--radius-bar);
    background: var(--bar-bg);
    color: var(--text);
    box-shadow: 0 3px 6px rgb(0 0 6 / 25%);
    border: 1px solid var(--border);
    max-width: calc(100vw - 16px);
  }
  .pens { display: flex; align-items: center; gap: 5px; }
  .tool-btn {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 54px;
    height: 34px;
    padding: 4px;
    border: 0;
    border-radius: 9px;
    transition: background var(--normal) var(--ease), opacity var(--normal) var(--ease);
    background: transparent;
    color: var(--text);
    cursor: pointer;
  }
  .tool-btn:hover:not(:disabled) { background: var(--hover); }
  .tool-btn.active { background: var(--selected); }
  .tool-btn:disabled { opacity: 0.35; cursor: default; }
  .tool-btn.step { min-width: 34px; }
  .tb-sep { width: 1px; align-self: stretch; background: var(--border); }
  @media (max-width: 560px) { .toolbar, .pens { gap: 2px; } .tool-btn { min-width: 40px; } }
  @media (max-width: 390px) { .toolbar { padding: 4px; } .toolbar, .pens { gap: 0; } }
  @media (hover: none) and (pointer: coarse) {
    .tool-btn { height: 44px; }
    .toolbar { bottom: max(10px, env(safe-area-inset-bottom, 0px)); }
  }
</style>
