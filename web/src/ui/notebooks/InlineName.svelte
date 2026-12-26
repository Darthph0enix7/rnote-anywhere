<script lang="ts">
  // A small pop-up with one name field, placed at the row or button that asked
  // for it, like the desktop's inline rename / new folder popovers. It is not a
  // dialog with a dark backdrop; the list stays visible around it.
  import { tick } from 'svelte';
  import type { Snippet } from 'svelte';

  interface Props {
    title: string;
    label: string;
    value: string;
    placeholder?: string;
    confirmLabel: string;
    /** Where to put it: the anchor rectangle of the row or button. */
    anchor: { left: number; top: number; right: number; bottom: number };
    /** Select this many characters at the start, so the extension stays. */
    selectFirst?: number;
    inputTestId?: string;
    confirmTestId?: string;
    error?: string;
    busy?: boolean;
    onConfirm: () => void;
    onCancel: () => void;
    /** Extra content above the field (e.g. where the notebook is stored). */
    children?: Snippet;
  }
  let { title, label, value = $bindable(''), placeholder = '', confirmLabel, anchor, selectFirst, inputTestId = 'inline-name-input', confirmTestId = 'inline-name-confirm', error = '', busy = false, onConfirm, onCancel, children }: Props = $props();

  let el = $state<HTMLDivElement | null>(null);
  let input = $state<HTMLInputElement | null>(null);
  let left = $state(anchor.left);
  let top = $state(anchor.bottom + 4);
  const width = 268;

  $effect(() => {
    const node = el;
    const a = anchor;
    if (!node) return;
    const margin = 8;
    const vw = window.innerWidth;
    const vh = window.innerHeight;
    const h = node.offsetHeight || 96;
    let l = Math.min(a.left, vw - width - margin);
    l = Math.max(margin, l);
    let t = a.bottom + 4;
    if (t + h > vh - margin && a.top - h - 4 > margin) t = a.top - h - 4;
    left = l;
    top = Math.max(margin, t);
  });

  $effect(() => {
    const field = input;
    if (!field) return;
    void tick().then(() => {
      field.focus({ preventScroll: true });
      if (selectFirst !== undefined) field.setSelectionRange(0, Math.min(selectFirst, field.value.length));
      else field.select();
    });
  });

  $effect(() => {
    function down(e: PointerEvent): void {
      const node = el;
      if (node && e.target instanceof Node && node.contains(e.target)) return;
      onCancel();
    }
    const added = { done: false };
    void tick().then(() => {
      if (!added.done) { added.done = true; window.addEventListener('pointerdown', down, true); }
    });
    return () => window.removeEventListener('pointerdown', down, true);
  });

  function key(e: KeyboardEvent): void {
    if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); onCancel(); return; }
    if (e.key === 'Enter') { e.preventDefault(); onConfirm(); }
  }
</script>

<div
  class="inline-pop pop-in"
  bind:this={el}
  role="dialog"
  aria-label={title}
  data-popover
  data-testid="inline-name"
  style="left: {left}px; top: {top}px; width: {width}px;"
  onkeydown={key}
>
  <span class="pop-title">{title}</span>
  {@render children?.()}
  <label class="pop-label" for="inline-name-field-{inputTestId}">{label}</label>
  <input
    id="inline-name-field-{inputTestId}"
    class="input"
    type="text"
    autocomplete="off"
    spellcheck="false"
    bind:this={input}
    bind:value
    {placeholder}
    data-testid={inputTestId}
  />
  {#if error}<p class="pop-error" role="alert">{error}</p>{/if}
  <div class="pop-actions">
    <button class="pill" type="button" data-testid="inline-name-cancel" onclick={onCancel}>Cancel</button>
    <button class="pill suggested" type="button" data-testid={confirmTestId} disabled={busy} onclick={onConfirm}>{confirmLabel}</button>
  </div>
</div>

<style>
  .inline-pop {
    position: fixed;
    z-index: var(--z-menu);
    display: flex;
    flex-direction: column;
    gap: 8px;
    padding: 12px 14px 12px;
    border-radius: var(--radius-popover);
    background: var(--popover-bg);
    color: var(--text);
    border: 1px solid var(--border-soft);
    box-shadow: var(--shadow-2);
  }
  .pop-title { font-weight: 700; font-size: 0.95rem; }
  .pop-label { font-size: 0.8rem; color: var(--text-dim); }
  .pop-error { margin: 0; color: var(--danger); font-size: 0.84rem; }
  .pop-actions { display: flex; justify-content: flex-end; gap: 8px; }
</style>
