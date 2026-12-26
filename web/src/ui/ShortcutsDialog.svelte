<script lang="ts">
  // The Keyboard Shortcuts window, grouped like the desktop's
  // crates/rnote-ui/data/ui/shortcuts.ui: General, Navigation, View, Document
  // and Drawing (the drawing group is a sub-group of Document there, as
  // copy, cut, paste, duplicate, undo and redo are what the drawing tools
  // do). Keys are drawn as keys, one cap per key of the chord.
  //
  // Words and shortcuts the browser keeps for itself are shown with the way
  // to do the same thing here.
  import Dialog from './Dialog.svelte';
  import { IS_MAC } from './platform';

  interface Props { onClose: () => void }
  let { onClose }: Props = $props();

  /** One key of a chord; `label` is what is printed, `aria` what a screen reader says. */
  interface Key { label: string; aria?: string }

  interface Row {
    /** The action, worded as on the desktop (shortcuts.ui). */
    action: string;
    /** The keys of the shortcut, or null for a mouse/gesture move. */
    keys: Key[] | null;
    /** A gesture description when there are no keys (Alt + Drag, pinch, scroll). */
    gesture?: string;
    /** The way to do it here when the browser keeps the desktop key. */
    note?: string;
  }

  interface Group { title: string; rows: Row[]; sub?: Group[] }

  const ctrl: Key = IS_MAC ? { label: '⌘', aria: 'Command' } : { label: 'Ctrl', aria: 'Control' };
  const shift: Key = IS_MAC ? { label: '⇧', aria: 'Shift' } : { label: 'Shift', aria: 'Shift' };
  const key = (label: string, aria?: string): Key => ({ label, aria: aria ?? label });

  const groups: Group[] = [
    { title: 'General', rows: [
      { action: 'Show Keyboard Shortcuts', keys: [ctrl, key('?')] },
      { action: 'New Window', keys: [ctrl, key('N')] },
      { action: 'New Tab', keys: [ctrl, key('T')], note: 'The browser keeps this key; use the + button in the tab bar or in the overview.' },
      { action: 'Close the Active Tab', keys: [ctrl, key('W')], note: 'The browser keeps this key; use the close button on the tab.' },
      { action: 'Quit the Application', keys: [ctrl, key('Q')], note: 'Not available in a browser.' },
      { action: 'Toggle Tabs Overview', keys: [ctrl, shift, key('O')] },
      { action: 'Open the Canvas Menu', keys: [key('F9')] },
      { action: 'Open the App Menu', keys: [key('F10')] },
      { action: 'Toggle Fullscreen', keys: [key('F11')] },
    ] },
    { title: 'Navigation', rows: [
      { action: "Switch to the 'Brush'", keys: [ctrl, key('1')] },
      { action: "Switch to the 'Shaper'", keys: [ctrl, key('2')] },
      { action: "Switch to the 'Typewriter'", keys: [ctrl, key('3')] },
      { action: "Switch to the 'Eraser'", keys: [ctrl, key('4')] },
      { action: "Switch to the 'Selector'", keys: [ctrl, key('5')] },
      { action: "Switch to the 'Tools'", keys: [ctrl, key('6')] },
      { action: 'Toggle the Tools Pen', keys: [ctrl, key('Space', 'Space')] },
    ] },
    { title: 'View', rows: [
      { action: 'Move View', keys: null, gesture: 'Alt + Drag' },
      { action: 'Zoom in', keys: [ctrl, key('Scroll up', 'Scroll up')] },
      { action: 'Zoom in', keys: [ctrl, key('+')] },
      { action: 'Zoom in', keys: null, gesture: 'Pinch open' },
      { action: 'Zoom out', keys: [ctrl, key('Scroll down', 'Scroll down')] },
      { action: 'Zoom out', keys: [ctrl, key('−')] },
      { action: 'Zoom out', keys: null, gesture: 'Pinch close' },
      { action: 'Zoom in/out', keys: null, gesture: 'Alt + Shift + Drag' },
      { action: 'Reset the Zoom to 100%', keys: [ctrl, key('0')] },
    ] },
    { title: 'Document', rows: [
      { action: 'Open Document', keys: [ctrl, key('O')] },
      { action: 'Save Document', keys: [ctrl, key('S')] },
      { action: 'Save Document As', keys: [ctrl, shift, key('S')] },
      { action: 'Snap Positions', keys: [ctrl, shift, key('P')] },
      { action: 'Clear Document', keys: [ctrl, key('L')], note: 'The browser keeps this key; use Clear Document in the canvas menu.' },
      { action: 'Add Page (When in Fixed-Size Layout)', keys: [ctrl, shift, key('A')] },
      { action: 'Remove Last Page (When in Fixed-Size Layout)', keys: [ctrl, shift, key('R')] },
      { action: 'Print Document', keys: [ctrl, key('P')] },
      { action: 'Import File', keys: [ctrl, shift, key('I')] },
      { action: 'Bold', keys: [ctrl, key('B')] },
      { action: 'Italic', keys: [ctrl, key('I')] },
      { action: 'Underline', keys: [ctrl, key('U')] },
    ], sub: [
      { title: 'Drawing', rows: [
        { action: 'Copy to Clipboard', keys: [ctrl, key('C')] },
        { action: 'Cut to Clipboard', keys: [ctrl, key('X')] },
        { action: 'Paste Clipboard', keys: [ctrl, key('V')] },
        { action: 'Duplicate Selection', keys: [ctrl, key('D')] },
        { action: 'Undo', keys: [ctrl, key('Z')] },
        { action: 'Redo', keys: [ctrl, shift, key('Z')] },
        { action: 'Select All', keys: [ctrl, key('A')] },
      ] },
    ] },
  ];

  const label = (row: Row): string => (row.keys ? row.keys.map((k) => k.aria ?? k.label).join(' + ') : row.gesture ?? '');
</script>

<Dialog id="shortcuts-dialog" title="Keyboard Shortcuts" wide onEscape={onClose}>
  <div class="sc-wrap" data-testid="shortcuts-dialog">
    {#each groups as g (g.title)}
      <section class="group sc-group" aria-labelledby="sc-{g.title}">
        <h3 class="group-title sc-title" id="sc-{g.title}">{g.title}</h3>
        <div class="boxed">
          {#each g.rows as r (r.action + label(r))}
            <div class="boxed-row sc-row">
              <span class="title">{r.action}</span>
              <span class="sc-keys">
                {#if r.keys}
                  {#each r.keys as k, i (i)}
                    {#if i > 0}<span class="sc-plus" aria-hidden="true">+</span>{/if}
                    <kbd class="sc-key" aria-label={k.aria ?? k.label}>{k.label}</kbd>
                  {/each}
                {:else}
                  <kbd class="sc-gesture">{r.gesture}</kbd>
                {/if}
              </span>
              {#if r.note}<span class="subtitle sc-note">{r.note}</span>{/if}
            </div>
          {/each}
        </div>
        {#each g.sub ?? [] as s (s.title)}
          <h4 class="sc-subtitle" id="sc-{s.title}">{s.title}</h4>
          <div class="boxed">
            {#each s.rows as r (r.action + label(r))}
              <div class="boxed-row sc-row">
                <span class="title">{r.action}</span>
                <span class="sc-keys">
                  {#if r.keys}
                    {#each r.keys as k, i (i)}
                      {#if i > 0}<span class="sc-plus" aria-hidden="true">+</span>{/if}
                      <kbd class="sc-key" aria-label={k.aria ?? k.label}>{k.label}</kbd>
                    {/each}
                  {:else}
                    <kbd class="sc-gesture">{r.gesture}</kbd>
                  {/if}
                </span>
              </div>
            {/each}
          </div>
        {/each}
      </section>
    {/each}
    <p class="sc-foot muted">The address bar and the browser's own keys always stay with the browser. {IS_MAC ? 'On a Mac the main key is ⌘.' : ''}</p>
  </div>
  {#snippet actions()}
    <button class="pill suggested" type="button" data-autofocus onclick={onClose}>Close</button>
  {/snippet}
</Dialog>

<style>
  .sc-wrap { display: flex; flex-direction: column; gap: 18px; }
  .sc-group { gap: 8px; }
  .sc-title { font-size: 0.95rem; }
  .sc-subtitle { margin: 8px 0 0; font-size: 0.88rem; font-weight: 700; }
  .sc-row { flex-wrap: wrap; gap: 4px 12px; min-height: 44px; padding: 6px 14px; }
  .sc-keys { display: inline-flex; align-items: center; gap: 4px; flex: 0 0 auto; margin-left: auto; }
  .sc-plus { color: var(--text-dim); font-size: 0.8rem; }
  /* Keys drawn as keys: a rounded cap with a lower edge, like GtkShortcutsWindow. */
  .sc-key, .sc-gesture {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 26px;
    height: 26px;
    padding: 0 7px;
    border-radius: 6px;
    background: var(--surface);
    box-shadow: inset 0 -2px 0 0 var(--border), 0 0 0 1px var(--border);
    color: var(--text);
    font-family: var(--font);
    font-size: 0.8rem;
    font-weight: 600;
    white-space: nowrap;
  }
  .sc-gesture { font-weight: 500; color: var(--text-dim); box-shadow: 0 0 0 1px var(--border-soft); background: transparent; }
  .sc-note { flex: 1 0 100%; font-size: 0.78rem; color: var(--text-dim); }
  .sc-foot { font-size: 0.78rem; }
  @media (max-width: 520px) {
    .sc-keys { margin-left: 0; }
    .sc-row { flex-direction: column; align-items: flex-start; gap: 6px; }
  }
</style>
