<script lang="ts">
  // The Keyboard Shortcuts window, grouped as on the desktop: General,
  // Navigation, View, Document, Drawing. Keys the browser keeps for itself are
  // listed with the way to do the same thing here.
  import Dialog from './Dialog.svelte';
  import { keyHint, IS_MAC } from './platform';

  interface Props { onClose: () => void }
  let { onClose }: Props = $props();

  // [key description, action, note]
  const groups: { title: string; rows: [string, string, string?][] }[] = [
    { title: 'General', rows: [
      [keyHint('Ctrl', '?'), 'Show Keyboard Shortcuts'],
      [keyHint('Ctrl', 'N'), 'New note'],
      ['Tab button +', 'New note (the browser keeps Ctrl+T for a new browser tab)'],
      ['Tab close button', 'Close the note (the browser keeps Ctrl+W to close the browser tab)'],
      [keyHint('Ctrl', 'Shift', 'O'), 'View open notes'],
      ['F9', 'Canvas menu'],
      ['F10', 'Main menu'],
      ['F11', 'Fullscreen'],
      [keyHint('Ctrl', 'Q'), 'Not available in a browser (it quits the browser)'],
    ] },
    { title: 'Navigation', rows: [
      ['Alt + drag', 'Move the page'],
      [keyHint('Ctrl', 'scroll'), 'Zoom at the pointer'],
      ['Alt + Shift + drag', 'Zoom (drag down zooms out, drag up zooms in)'],
      ['Two-finger pinch', 'Zoom the page'],
      [keyHint('Ctrl', '0'), 'Reset the zoom to 100%'],
      [keyHint('Ctrl', '+'), 'Zoom in'],
      [keyHint('Ctrl', '−'), 'Zoom out'],
    ] },
    { title: 'View', rows: [
      ['Left/right arrow buttons in the header', 'Go to the previous or next page'],
      ['Sidebar button', 'Show or hide the sidebar'],
      ['Focus button', 'Focus mode: hide the bars while drawing'],
    ] },
    { title: 'Document', rows: [
      [keyHint('Ctrl', 'O'), 'Open a note'],
      [keyHint('Ctrl', 'S'), 'Save the note'],
      [keyHint('Ctrl', 'Shift', 'S'), 'Save the note under a new name'],
      [keyHint('Ctrl', 'P'), 'Print the note (as PDF)'],
      [keyHint('Ctrl', 'Shift', 'I'), 'Import a file'],
      [keyHint('Ctrl', 'Shift', 'P'), 'Snap positions'],
      [keyHint('Ctrl', 'Shift', 'A'), 'Add a page (fixed size layout)'],
      [keyHint('Ctrl', 'Shift', 'R'), 'Remove the last page (fixed size layout)'],
      [keyHint('Ctrl', 'A'), 'Select all strokes'],
      [keyHint('Ctrl', 'D'), 'Duplicate the selection'],
      [keyHint('Ctrl', 'L'), 'Clear the note: use the canvas menu (the browser keeps Ctrl+L for the address bar)'],
      [keyHint('Ctrl', 'Z'), 'Undo'],
      [keyHint('Ctrl', 'Shift', 'Z'), 'Redo'],
      [keyHint('Ctrl', 'C'), 'Copy'],
      [keyHint('Ctrl', 'X'), 'Cut'],
      [keyHint('Ctrl', 'V'), 'Paste'],
    ] },
    { title: 'Drawing', rows: [
      [keyHint('Ctrl', '1'), 'Brush'],
      [keyHint('Ctrl', '2'), 'Shaper'],
      [keyHint('Ctrl', '3'), 'Typewriter'],
      [keyHint('Ctrl', '4'), 'Eraser'],
      [keyHint('Ctrl', '5'), 'Selector'],
      [keyHint('Ctrl', '6'), 'Tools'],
      [keyHint('Ctrl', ' '), 'Toggle the Tools pen'],
      [keyHint('Ctrl', 'B'), 'Bold text'],
      [keyHint('Ctrl', 'I'), 'Italic text'],
      [keyHint('Ctrl', 'U'), 'Underline text (the browser keeps Ctrl+U for the page source; use the Typewriter settings)'],
    ] },
  ];
</script>

<Dialog id="shortcuts-dialog" title="Keyboard Shortcuts" subtitle="On a Mac, use the Command key where Ctrl is shown." wide onEscape={onClose}>
  <div class="sc-wrap" data-testid="shortcuts-dialog">
    {#each groups as g (g.title)}
      <section class="sc-group">
        <h3>{g.title}</h3>
        <dl>
          {#each g.rows as [keys, action, note] (keys + action)}
            <dt><kbd>{keys}</kbd></dt>
            <dd>{action}{#if note}<span class="sc-note">{note}</span>{/if}</dd>
          {/each}
        </dl>
      </section>
    {/each}
    <p class="sc-foot muted">The address bar and the browser's own keys always stay with the browser. {IS_MAC ? 'On a Mac the main key is ⌘.' : ''}</p>
  </div>
  {#snippet actions()}
    <button class="btn btn-primary" type="button" data-autofocus onclick={onClose}>Close</button>
  {/snippet}
</Dialog>

<style>
  .sc-wrap { display: flex; flex-direction: column; gap: 14px; }
  .sc-group h3 { margin: 0 0 6px; font-size: 0.8rem; text-transform: uppercase; letter-spacing: 0.04em; color: var(--text-dim); }
  dl { display: grid; grid-template-columns: minmax(90px, max-content) 1fr; gap: 4px 12px; margin: 0; align-items: baseline; }
  dt { margin: 0; }
  dd { margin: 0; font-size: 0.86rem; }
  kbd { display: inline-block; padding: 1px 7px; border: 1px solid var(--border); border-bottom-width: 2px; border-radius: 6px; background: var(--surface-2); font-family: ui-monospace, Menlo, Consolas, monospace; font-size: 0.78rem; white-space: nowrap; }
  .sc-note { display: block; color: var(--text-dim); font-size: 0.76rem; }
  .sc-foot { font-size: 0.78rem; }
  @media (max-width: 560px) { dl { grid-template-columns: 1fr; } dd { margin-bottom: 6px; } }
</style>
