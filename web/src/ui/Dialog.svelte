<script lang="ts">
  // A dialog drawn into the overlay layer above the application. It is
  // positioned over the window, so opening or closing it never moves the
  // drawing area.
  import type { Snippet } from 'svelte';
  import { ui } from './state.svelte';
  import Icon from './Icon.svelte';

  interface Props {
    id: string;
    title: string;
    subtitle?: string;
    wide?: boolean;
    closeLabel?: string;
    onEscape?: () => void;
    children: Snippet;
    actions?: Snippet;
  }

  let { id, title, subtitle = '', wide = false, closeLabel = 'Close', onEscape, children, actions }: Props = $props();
  let card = $state<HTMLDivElement | null>(null);

  $effect(() => {
    const el = card;
    if (!el) return;
    const target = el.querySelector<HTMLElement>('[data-autofocus]') ?? el;
    target?.focus({ preventScroll: true });
  });

  function close(): void {
    if (onEscape) onEscape();
    else ui.closeModal(id);
  }

  function onBackdrop(e: PointerEvent): void {
    if (e.target === e.currentTarget) close();
  }
</script>

<div class="dialog-backdrop" role="presentation" onpointerdown={onBackdrop}>
  <div
    class="dialog {wide ? 'dialog-wide' : ''}"
    bind:this={card}
    role="dialog"
    aria-modal="true"
    aria-labelledby="dialog-title-{id}"
    tabindex="-1"
    data-testid="dialog"
    data-dialog={id}
  >
    <header class="dialog-head">
      <div class="dialog-titles">
        <h2 id="dialog-title-{id}">{title}</h2>
        {#if subtitle}<p class="dialog-sub">{subtitle}</p>{/if}
      </div>
      <button class="icon-btn dialog-close" type="button" aria-label={closeLabel} onclick={close}>
        <Icon name="close" size={18} />
      </button>
    </header>
    <div class="dialog-body">
      {@render children()}
    </div>
    {#if actions}
      <footer class="dialog-actions">
        {@render actions()}
      </footer>
    {/if}
  </div>
</div>

<style>
  .dialog-backdrop {
    position: fixed;
    inset: 0;
    z-index: var(--z-dialog);
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 16px;
    background: var(--scrim);
  }
  /* A flex item with a fixed basis is centred, but a block box that is taller
     than the backdrop would run off the bottom and its top would be cut off.
     The dialog therefore never grows past the backdrop and scrolls inside. */
  .dialog {
    display: flex;
    flex-direction: column;
    flex: 0 1 auto;
    min-height: 0;
    width: min(520px, 100%);
    max-height: 100%;
    overflow: hidden;
    border-radius: 14px;
    background: var(--surface);
    color: var(--text);
    box-shadow: var(--shadow-3);
    border: 1px solid var(--border);
    outline: none;
  }
  .dialog-wide { width: min(680px, 100%); }
  .dialog-head {
    flex: 0 0 auto;
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 12px;
    padding: 16px 14px 6px 22px;
  }
  .dialog-titles { min-width: 0; }
  .dialog-head h2 { margin: 0; font-size: 1.12rem; font-weight: 700; letter-spacing: -0.01em; }
  .dialog-sub { margin: 3px 0 0; color: var(--text-dim); font-size: 0.86rem; overflow-wrap: anywhere; }
  .dialog-close { min-width: 40px; min-height: 40px; }
  .dialog-body {
    flex: 1 1 auto;
    min-height: 0;
    padding: 6px 22px 16px;
    overflow: auto;
    overscroll-behavior: contain;
    display: flex;
    flex-direction: column;
    gap: 14px;
  }
  .dialog-actions {
    flex: 0 0 auto;
    display: flex;
    flex-wrap: wrap;
    justify-content: flex-end;
    gap: 8px;
    padding: 12px 18px 16px;
    border-top: 1px solid var(--border-soft);
  }
  @media (max-height: 560px) {
    .dialog-backdrop { padding: 8px; }
    .dialog-head { padding: 10px 10px 4px 16px; }
    .dialog-body { padding: 4px 16px 10px; }
    .dialog-actions { padding: 8px 12px 10px; }
  }
  @media (max-width: 520px) {
    .dialog-actions { flex-direction: column-reverse; }
    .dialog-actions :global(.btn) { width: 100%; min-height: 46px; }
  }
</style>
