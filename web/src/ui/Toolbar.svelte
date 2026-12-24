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
        <Icon name={pen.icon} size={22} />
        <span class="tool-name">{pen.label}</span>
      </button>
    {/each}
  </div>
  <span class="tb-sep" aria-hidden="true"></span>
  <button
    class="tool-btn"
    type="button"
    aria-label="Undo"
    title="Undo ({keyHint('Ctrl', 'Z')})"
    data-testid="undo"
    disabled={!canUndo}
    onclick={onUndo}
  >
    <Icon name="undo" size={22} />
  </button>
  <button
    class="tool-btn"
    type="button"
    aria-label="Redo"
    title="Redo ({keyHint('Ctrl', 'Shift', 'Z')})"
    data-testid="redo"
    disabled={!canRedo}
    onclick={onRedo}
  >
    <Icon name="redo" size={22} />
  </button>
</div>

<style>
  .toolbar {
    position: absolute;
    left: 50%;
    bottom: 12px;
    transform: translateX(-50%);
    z-index: var(--z-floating);
    display: flex;
    align-items: center;
    gap: 2px;
    padding: 5px 8px;
    border-radius: 18px;
    background: var(--bar-bg);
    color: var(--text);
    box-shadow: var(--shadow-1);
    border: 1px solid var(--border-soft);
    backdrop-filter: blur(14px);
    max-width: calc(100vw - 16px);
  }
  .pens { display: flex; align-items: center; gap: 2px; }
  .tool-btn {
    display: inline-flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 2px;
    min-width: 46px;
    height: 52px;
    padding: 4px 4px;
    border: 0;
    border-radius: 12px;
    background: transparent;
    color: var(--text);
    cursor: pointer;
  }
  .tool-btn:hover:not(:disabled) { background: var(--hover); }
  .tool-btn.active { background: var(--accent-soft); color: var(--accent-strong); }
  .tool-btn:disabled { opacity: 0.35; cursor: default; }
  .tool-name { font-size: 0.64rem; line-height: 1; letter-spacing: 0.01em; }
  .tb-sep { width: 1px; height: 30px; background: var(--border); margin: 0 4px; }
  @media (max-width: 900px) { .tool-name { display: none; } .tool-btn { min-width: 42px; height: 44px; } }
  @media (max-width: 390px) { .tool-btn { min-width: 40px; height: 42px; } .toolbar { padding: 4px 5px; gap: 0; } }
  @media (hover: none) and (pointer: coarse) {
    .tool-btn { min-width: 48px; height: 52px; }
    .toolbar { bottom: max(10px, env(safe-area-inset-bottom, 0px)); }
  }
</style>
