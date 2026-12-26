<script lang="ts" module>
  // The dialogs that are open, in the order they opened (the last one is on
  // top). A capture listener on window sends Escape to the topmost dialog
  // only: App.svelte knows only the dialogs it opens itself, while a dialog
  // can be opened by any component (the colour dialog from the colour bar,
  // the rename and folder dialogs of the workspace browser). Escape never
  // reaches App's window handler, so a menu or a second dialog stays put.
  interface OpenDialog {
    closeOnEscape: (e: KeyboardEvent) => void;
  }
  const openDialogs: OpenDialog[] = [];
  let escapeBound = false;
  /** The controls the user pressed lately, newest last. A dialog often opens
      from a menu entry, and the entry is gone (the menu closed) by the time the
      dialog mounts; then the control that opened the menu is the opener. */
  const pressHistory: HTMLElement[] = [];
  function notePress(e: Event): void {
    if (e instanceof KeyboardEvent && e.key !== 'Enter' && e.key !== ' ') return;
    const t = e.target instanceof Element ? e.target.closest<HTMLElement>('button, a[href], input, select, textarea, [role="button"], [role="menuitem"], [tabindex]') : null;
    if (!t || t === document.body || t === document.documentElement || t.closest('.dialog-backdrop')) return;
    const i = pressHistory.indexOf(t);
    if (i >= 0) pressHistory.splice(i, 1);
    pressHistory.push(t);
    if (pressHistory.length > 6) pressHistory.shift();
  }
  if (typeof window !== 'undefined') {
    window.addEventListener('click', notePress, true);
    window.addEventListener('keydown', notePress, true);
  }

  /** The control that opened the dialog: the focused control, else the newest
      pressed control still in the page (for a menu entry: the menu button). */
  function openerFor(): HTMLElement | null {
    const a = document.activeElement;
    if (a instanceof HTMLElement && a !== document.body && a !== document.documentElement && !a.closest('.dialog')) return a;
    for (let i = pressHistory.length - 1; i >= 0; i -= 1) {
      const t = pressHistory[i]!;
      if (t.isConnected) return t;
    }
    return null;
  }

  /** The opener of the dialog that is being mounted: captured synchronously when
      the dialog component is initialised (before effects run), because an effect
      runs after the opener may already have been removed. */
  let pendingOpener: HTMLElement | null = null;
  function captureOpener(): void { pendingOpener = openerFor(); }

  function onWindowEscape(e: KeyboardEvent): void {
    if (e.key !== 'Escape' || e.defaultPrevented) return;
    const top = openDialogs[openDialogs.length - 1];
    if (!top) return;
    e.preventDefault();
    e.stopImmediatePropagation();
    top.closeOnEscape(e);
  }

  function bindEscape(): void {
    if (escapeBound || typeof window === 'undefined') return;
    escapeBound = true;
    // Capture on window: runs before any handler on the document or an element,
    // and stopImmediatePropagation keeps App's window listener from seeing it.
    window.addEventListener('keydown', onWindowEscape, true);
  }
</script>

<script lang="ts">
  // A dialog drawn into the overlay layer above the application, after
  // libadwaita's AdwDialog: title centred in the head with a close button,
  // rounded corners and a soft shadow over a dimmed background, buttons at the
  // bottom (Cancel at the left, the suggested action at the right) or, for a
  // short question, side by side across the bottom like AdwAlertDialog. On
  // phones it becomes a bottom sheet.
  //
  // Opening and closing are animated (at most 250 ms) and respect
  // prefers-reduced-motion. Focus stays inside while open and returns to the
  // control that opened the dialog afterwards. The dialog never grows taller
  // than the window; its body scrolls inside.
  import type { Snippet } from 'svelte';
  import { untrack } from 'svelte';
  import { ui } from './state.svelte';
  import Icon from './Icon.svelte';
  import { prefersReducedMotion } from './platform';

  interface Props {
    id: string;
    title: string;
    subtitle?: string;
    wide?: boolean;
    closeLabel?: string;
    onEscape?: () => void;
    /** Asked before Escape closes the dialog: true when the content consumed it
        (the colour dialog's editor page goes back to the palette first). */
    escapeHandled?: () => boolean;
    /** How wide the card is: the colour dialog is 484 px like GTK's, the default is AdwDialog's. */
    size?: 'narrow' | 'default' | 'wide' | 'color';
    /** A short question: the choices sit side by side at the bottom (AdwAlertDialog), stacked when they do not fit. */
    alert?: boolean;
    /** A desktop-style header bar: when set it replaces the head (title and
        close button) with the given content, drawn as a flat bar with a thin
        line under it, like the AdwHeaderBar of the Edit Workspace dialog. */
    headerBar?: Snippet<[]>;
    children: Snippet;
    actions?: Snippet;
  }

  let { id, title, subtitle = '', wide = false, closeLabel = 'Close', onEscape, escapeHandled, size, alert = false, headerBar, children, actions }: Props = $props();
  // Runs once per dialog instance, during initialisation: the opener is still there.
  captureOpener();
  let card = $state<HTMLDivElement | null>(null);
  /** The dialog is on its way out: no longer interactive, only the closing animation. */
  let closing = $state(false);
  let closeTimer: ReturnType<typeof setTimeout> | undefined;
  const CLOSE_MS = 200;

  const cardSize = size ?? (wide ? 'wide' : 'default');

  function finishClose(): void {
    if (closing) return;
    if (closeTimer !== undefined) clearTimeout(closeTimer);
    closeTimer = undefined;
    if (prefersReducedMotion()) {
      remove();
      return;
    }
    closing = true;
    closeTimer = setTimeout(remove, CLOSE_MS);
  }

  function remove(): void {
    if (closeTimer !== undefined) { clearTimeout(closeTimer); closeTimer = undefined; }
    if (onEscape) onEscape();
    else ui.closeModal(id);
  }

  function close(): void {
    finishClose();
  }

  /** Move the backdrop to the end of the body, out of any bar with a backdrop-filter
      or a transform chain, so position: fixed is relative to the window and
      the dialog cannot be clipped by the owning bar. */
  function portal(node: HTMLElement) {
    const parent = node.parentNode;
    const placeholder = document.createComment('dialog-portal');
    if (parent) parent.insertBefore(placeholder, node);
    document.body.appendChild(node);
    return {
      destroy() {
        node.remove();
        placeholder.remove();
      },
    };
  }

  // Clicking the dimmed area outside the card dismisses a short question
  // (AdwAlertDialog). A dialog with content is not closed that way: a stray
  // touch must not throw away what the user has entered.
  function onBackdrop(e: PointerEvent): void {
    if (alert && e.target === e.currentTarget) close();
  }

  // Registered in the module stack on mount; Escape goes to the topmost dialog
  // and closes it through the normal animated close. A dialog whose content
  // handles Escape itself (the colour dialog's editor page) gets the key first.
  const entry: OpenDialog = {
    closeOnEscape: () => {
      if (escapeHandled?.()) return;
      close();
    },
  };

  // App swaps the content of one dialog branch for another (Export Document ->
  // Export Document Pages): the same component instance gets a new title while
  // its close animation still runs. The closing sequence then belongs to the
  // old dialog and is dropped, so the new dialog opens cleanly.
  $effect(() => {
    const key = `${id}|${title}|${subtitle}`;
    void key;
    untrack(() => {
      if (closing) {
        closing = false;
        if (closeTimer !== undefined) { clearTimeout(closeTimer); closeTimer = undefined; }
      }
    });
  });

  $effect(() => {
    const el = card;
    if (!el) return;
    bindEscape();
    openDialogs.push(entry);
    // The element that opened the dialog is still focused while this effect
    // runs (the dialog renders in the same update). When it closes, the focus
    // is restored in restoreFocus() before the card is removed from the page.
    const previous = pendingOpener ?? openerFor();
    pendingOpener = null;
    const target = el.querySelector<HTMLElement>('[data-autofocus]') ?? el;
    target.focus({ preventScroll: true });
    return () => {
      const index = openDialogs.indexOf(entry);
      if (index >= 0) openDialogs.splice(index, 1);
      if (closeTimer !== undefined) { clearTimeout(closeTimer); closeTimer = undefined; }
      restoreFocusTo(previous);
    };
  });

  /** Put the focus back on the control that opened the dialog. Called from the
      effect cleanup before the card leaves the page, and again on the next
      frame if something else (the browser's own removal of the focused node)
      has moved the focus to the body since. */
  function restoreFocusTo(previous: HTMLElement | null): void {
    if (!previous || !previous.isConnected) return;
    const later = typeof requestAnimationFrame === 'function' ? requestAnimationFrame : null;
    const put = () => {
      if (previous.isConnected && document.activeElement !== previous) previous.focus({ preventScroll: true });
    };
    put();
    // Focus events, not the removal of the node, drop the focus to body the
    // next time the DOM update flushes. Try in a microtask and after a frame.
    queueMicrotask(put);
    if (later) later(put);
    setTimeout(put, 0);
  }

  /** Keep Tab and Shift+Tab inside the dialog. */
  function onKeyDown(e: KeyboardEvent): void {
    if (e.key !== 'Tab') return;
    const root = card;
    if (!root) return;
    const focusable = [...root.querySelectorAll<HTMLElement>(
      'a[href], button:not([disabled]), input:not([disabled]):not([type="hidden"]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"]), [contenteditable="true"]',
    )].filter((n) => n.offsetParent !== null && !n.hasAttribute('hidden') && getComputedStyle(n).visibility !== 'hidden');
    if (focusable.length === 0) {
      e.preventDefault();
      root.focus({ preventScroll: true });
      return;
    }
    const first = focusable[0]!;
    const last = focusable[focusable.length - 1]!;
    const active = document.activeElement;
    if (e.shiftKey) {
      if (active === first || active === root || !root.contains(active)) {
        e.preventDefault();
        last.focus({ preventScroll: true });
      }
    } else if (active === last || active === root || !root.contains(active)) {
      e.preventDefault();
      first.focus({ preventScroll: true });
    }
  }

  /** On phones the sheet can be dragged down by its grabber to close. */
  let dragStartY: number | null = null;
  let dragging = $state(false);
  let dragY = $state(0);
  function onGrabDown(e: PointerEvent): void {
    dragStartY = e.clientY;
    dragging = true;
    dragY = 0;
    (e.currentTarget as HTMLElement).setPointerCapture?.(e.pointerId);
  }
  function onGrabMove(e: PointerEvent): void {
    if (!dragging || dragStartY === null) return;
    dragY = Math.max(0, e.clientY - dragStartY);
  }
  function onGrabUp(): void {
    if (!dragging) return;
    dragging = false;
    dragStartY = null;
    if (dragY > 80) close();
    dragY = 0;
  }
</script>

<div
  class="dialog-backdrop"
  use:portal
  role="presentation"
  onpointerdown={onBackdrop}
>
  <div class="dialog-layer">
    <div
      class="dialog"
      class:dialog-wide={cardSize === 'wide'}
      class:dialog-color={cardSize === 'color'}
      class:alert-dialog={alert}
      class:closing
      bind:this={card}
      role="dialog"
      aria-modal="true"
      aria-labelledby="dialog-title-{id}"
      tabindex="-1"
      data-testid="dialog"
      data-dialog={id}
      onkeydown={onKeyDown}
    >
      <div class="sheet-grab" aria-hidden="true" onpointerdown={onGrabDown} onpointermove={onGrabMove} onpointerup={onGrabUp} onpointercancel={onGrabUp}>
        <span></span>
      </div>
      {#if headerBar}
        <header class="dialog-head dialog-headbar" aria-label={title}>
          {@render headerBar()}
        </header>
      {:else}
        <header class="dialog-head">
          <div class="dialog-titles">
            <h2 id="dialog-title-{id}">{title}</h2>
            {#if subtitle}<p class="dialog-sub">{subtitle}</p>{/if}
          </div>
          {#if !alert}
            <button class="icon-btn dialog-close" type="button" aria-label={closeLabel} onclick={close}>
              <Icon name="close" size={18} />
            </button>
          {/if}
        </header>
      {/if}
      <div class="dialog-body">
        {@render children()}
      </div>
      {#if actions}
        <footer class="dialog-actions" class:alert-actions={alert}>
          {@render actions()}
        </footer>
      {/if}
    </div>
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
    padding: 24px;
    background: var(--scrim);
    animation: backdrop-in 200ms var(--ease) both;
    transition: opacity 200ms var(--ease);
  }
  .dialog-backdrop:has(.dialog.closing) { opacity: 0; pointer-events: none; }
  @keyframes backdrop-in { from { opacity: 0; } }

  /* The layer centres the card and gives it a definite height to shrink
     against: the card's max-height: 100% only caps the window height when the
     parent has one. It is inset by the backdrop's own padding, because the
     absolute layer's containing block is the backdrop's padding box. */
  .dialog-layer {
    position: absolute;
    inset: 24px;
    display: flex;
    align-items: center;
    justify-content: center;
    min-width: 0;
    min-height: 0;
  }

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
    box-shadow: var(--shadow-3), 0 0 0 1px var(--border-soft);
    outline: none;
    /* One animation property: the dialog is never in two conflicting
       animations at once (which would jump back to the start when closing). */
    animation: dialog-in 220ms var(--ease-spring) both;
    transition: transform 200ms var(--ease);
    transform: translateY(var(--sheet-drag, 0px));
  }
  .dialog.closing { animation: dialog-out 200ms var(--ease) both; }
  .dialog-wide { width: min(760px, 100%); }
  .dialog-color { width: min(488px, calc(100vw - 48px)); }
  .dialog.alert-dialog { width: min(420px, 100%); }

  /* The head of an AdwDialog: a flat bar with the centred title and the close button at the right. */
  .dialog-head {
    flex: 0 0 auto;
    position: relative;
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 8px;
    min-height: 48px;
    padding: 10px 48px 10px 16px;
  }
  .dialog-titles { min-width: 0; text-align: center; }
  .dialog-head h2 {
    margin: 0;
    font-size: 1rem;
    font-weight: 700;
    letter-spacing: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .dialog-sub {
    margin: 2px 0 0;
    color: var(--text-dim);
    font-size: 0.82rem;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  /* A header bar supplied by the dialog's content (AdwHeaderBar): flat, equal
     margins, a thin line below, and no close button unless the content has one. */
  .dialog-headbar {
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 8px 8px;
    min-height: 48px;
    box-sizing: border-box;
    border-bottom: 1px solid var(--border-soft);
    text-align: left;
  }
  .dialog-headbar :global(.headbar-title) {
    flex: 1 1 0;
    min-width: 0;
    margin: 0;
    font-size: 1rem;
    font-weight: 700;
    text-align: center;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .dialog-close {
    position: absolute;
    top: 50%;
    right: 8px;
    transform: translateY(-50%);
    min-width: 34px;
    min-height: 34px;
    border-radius: 50%;
  }
  .dialog-body {
    flex: 1 1 auto;
    min-height: 0;
    padding: 4px 16px 14px;
    overflow: auto;
    overscroll-behavior: contain;
    display: flex;
    flex-direction: column;
    gap: 12px;
  }
  .dialog-actions {
    flex: 0 0 auto;
    display: flex;
    flex-wrap: wrap;
    justify-content: flex-end;
    gap: 8px;
    padding: 12px 16px 14px;
  }
  /* AdwAlertDialog: the choices side by side across the bottom, stacked when they do not fit. */
  .alert-dialog .dialog-body { padding-bottom: 8px; }
  .alert-dialog .dialog-body :global(p) { margin: 0; text-align: center; font-size: 0.92rem; }
  .dialog-actions.alert-actions {
    display: flex;
    flex-direction: row;
    justify-content: stretch;
    gap: 8px;
    padding: 8px 16px 16px;
  }
  .dialog-actions.alert-actions :global(button) { flex: 1 1 auto; }
  .alert-dialog .dialog-head { padding: 18px 16px 6px; }
  .alert-dialog .dialog-head h2 { white-space: normal; }

  .sheet-grab { display: none; }

  /* Phones: the dialog becomes a bottom sheet with rounded top corners. */
  @media (max-width: 620px) {
    .dialog-backdrop { padding: 0; }
    .dialog-layer { inset: 0; align-items: flex-end; }
    .dialog {
      width: 100%;
      max-width: 100%;
      max-height: 92dvh;
      border-radius: 22px 22px 0 0;
      animation: sheet-in 240ms var(--ease-spring) both;
    }
    .dialog.closing { animation: sheet-out 200ms var(--ease) both; }
    .dialog-head { min-height: 52px; padding-top: 18px; }
    .sheet-grab {
      display: flex;
      justify-content: center;
      padding: 8px 0 0;
      touch-action: none;
      cursor: grab;
    }
    .sheet-grab span { display: block; width: 36px; height: 4px; border-radius: 2px; background: var(--border); }
    .dialog-actions { flex-direction: row; justify-content: flex-end; padding-bottom: max(14px, env(safe-area-inset-bottom)); }
    .dialog-actions.alert-actions { flex-direction: column-reverse; }
    .dialog-actions.alert-actions :global(button) { flex: 0 0 auto; width: 100%; min-height: var(--tap, 44px); }
    .dialog-actions :global(button) { min-height: var(--tap, 44px); }
  }
  @keyframes dialog-in {
    from { opacity: 0; transform: translateY(12px) scale(0.96); }
  }
  @keyframes dialog-out {
    to { opacity: 0; transform: translateY(8px) scale(0.96); }
  }
  @keyframes sheet-in {
    from { transform: translateY(100%); }
  }
  @keyframes sheet-out {
    to { transform: translateY(100%); }
  }
  @media (max-height: 560px) {
    .dialog-backdrop { padding: 8px; }
    .dialog-layer { inset: 8px; }
    .dialog-head { padding: 8px 44px 8px 12px; min-height: 44px; }
    .dialog-body { padding: 4px 14px 10px; }
    .dialog-actions { padding: 8px 12px 10px; }
  }
  @media (prefers-reduced-motion: reduce) {
    .dialog-backdrop, .dialog, .dialog.closing, .dialog-layer { animation: none !important; transition: none !important; }
  }
</style>
