<script lang="ts">
  // The overlay layer: dialogs, menus and toasts. It sits above the whole
  // application and is part of the stable layout of the page, so showing or
  // hiding anything in it never resizes the drawing area.
  //
  // Toasts follow AdwToast (libadwaita): a rounded pill at the bottom centre
  // above the tool bar, an optional button, a close button, sliding in and
  // out and piling up to a few messages.
  import type { Snippet } from 'svelte';
  import { ui, dismissToast } from './state.svelte';
  import Icon from './Icon.svelte';
  import { prefersReducedMotion } from './platform';

  const TOAST_OUT_MS = 180;

  let { children }: { children?: Snippet } = $props();

  /** Messages on their way out: their text and kind while the slide-out plays. */
  let leaving = $state<{ id: number; message: string; kind: 'info' | 'error' }[]>([]);

  function closeToast(id: number): void {
    const found = ui.toasts.v.find((t) => t.id === id);
    if (!found) return;
    if (!prefersReducedMotion()) {
      leaving = [...leaving, { id, message: found.message, kind: found.kind }];
      setTimeout(() => { leaving = leaving.filter((x) => x.id !== id); }, TOAST_OUT_MS);
    }
    dismissToast(id);
  }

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
  {#each leaving as t (t.id)}
    <div class="toast toast-leaving {t.kind === 'error' ? 'toast-error' : ''}" aria-hidden="true" data-testid="toast-leaving">
      <span class="toast-text">{t.message}</span>
    </div>
  {/each}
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
          onclick={() => { const a = t.action; if (a) a.run(); closeToast(t.id); }}
        >{t.action.label}</button>
      {/if}
      <button
        class="toast-close"
        type="button"
        aria-label="Dismiss message"
        onclick={() => closeToast(t.id)}
      >
        <Icon name="close" size={14} />
      </button>
    </div>
  {/each}
</div>

<style>
  .toast-stack {
    position: fixed;
    left: 0;
    right: 0;
    bottom: calc(var(--toolbar-space, 76px) + 12px);
    margin: 0 auto;
    width: fit-content;
    z-index: var(--z-toast);
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 8px;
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
    max-width: 100%;
    border-radius: 22px;
    background: var(--toast-bg);
    color: var(--toast-text);
    box-shadow: var(--shadow-2);
    font-size: 0.9rem;
    animation: toast-in 200ms var(--ease-spring) both;
  }
  .toast-error { background: var(--toast-error-bg); color: #fff; }
  .toast-leaving { animation: toast-out 180ms var(--ease) both; }
  @keyframes toast-out { to { opacity: 0; transform: translateY(10px) scale(0.96); } }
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
  .toast-action:hover, .toast-close:hover { background: rgb(127 127 127 / 0.22); }
  @keyframes toast-in { from { opacity: 0; transform: translateY(10px) scale(0.96); } to { opacity: 1; transform: none; } }
  @media (hover: none) and (pointer: coarse) {
    .toast-action, .toast-close { min-height: var(--tap, 44px); min-width: var(--tap, 44px); }
  }
  @media (prefers-reduced-motion: reduce) {
    .toast { animation: none; }
    .toast-leaving { display: none; }
  }
</style>
