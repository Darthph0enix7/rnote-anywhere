<script lang="ts">
  // The overlay layer: dialogs, menus and toasts. It sits above the whole
  // application and is part of the stable layout of the page, so showing or
  // hiding anything in it never resizes the drawing area.
  import type { Snippet } from 'svelte';
  import { ui, dismissToast } from './state.svelte';
  import Icon from './Icon.svelte';

  let { children }: { children?: Snippet } = $props();

  function onPointerDown(e: PointerEvent): void {
    // Menus close when the pointer goes down outside them.
    const target = e.target as Element | null;
    if (target && target.closest('[data-popover]')) return;
    for (const entry of [...ui.modals.list]) {
      if (entry.kind !== 'menu') continue;
      if (entry.onOutside) entry.onOutside(e);
      else ui.closeModal(entry.id);
    }
  }
</script>

<svelte:window onpointerdown={onPointerDown} />

{@render children?.()}

<div class="toast-stack" aria-live="polite" aria-atomic="false">
  {#each ui.toasts.v as t (t.id)}
    <div
      class="toast {t.kind === 'error' ? 'toast-error' : ''}"
      role={t.kind === 'error' ? 'alert' : 'status'}
      data-testid="toast"
      data-kind={t.kind}
    >
      <span class="toast-text">{t.message}</span>
      {#if t.action}
        <button
          class="toast-action"
          type="button"
          onclick={() => { const a = t.action; if (a) a.run(); }}
        >{t.action.label}</button>
      {/if}
      <button
        class="toast-close"
        type="button"
        aria-label="Dismiss message"
        onclick={() => dismissToast(t.id)}
      >
        <Icon name="close" size={14} />
      </button>
    </div>
  {/each}
</div>

<style>
  .toast-stack {
    position: fixed;
    left: 50%;
    bottom: calc(var(--toolbar-space, 76px) + 12px);
    transform: translateX(-50%);
    z-index: var(--z-toast);
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 8px;
    width: max-content;
    max-width: min(92vw, 560px);
    pointer-events: none;
  }
  .toast {
    pointer-events: auto;
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 4px 4px 4px 16px;
    min-height: 44px;
    border-radius: 22px;
    background: var(--toast-bg);
    color: var(--toast-text);
    box-shadow: var(--shadow-2);
    font-size: 0.9rem;
    max-width: 100%;
    animation: toast-in 160ms ease-out;
  }
  .toast-error { background: var(--toast-error-bg); }
  .toast-text { padding: 6px 0; overflow-wrap: anywhere; }
  .toast-action, .toast-close {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-height: 36px;
    min-width: 36px;
    padding: 0 12px;
    border: 0;
    border-radius: 18px;
    background: transparent;
    color: inherit;
    font: inherit;
    font-weight: 600;
    cursor: pointer;
  }
  .toast-action:hover, .toast-close:hover { background: rgb(255 255 255 / 0.14); }
  @keyframes toast-in { from { opacity: 0; transform: translateY(6px); } to { opacity: 1; transform: none; } }
  @media (prefers-reduced-motion: reduce) { .toast { animation: none; } }
</style>
