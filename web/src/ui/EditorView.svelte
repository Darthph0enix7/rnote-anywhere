<script lang="ts">
  // One open note: an Editor with its own drawing element. Hidden notes stay in the page, so they
  // keep their view and undo history, but take no input.
  import { onMount } from 'svelte';
  import { Editor, type EngineConfig } from '../editor/editor';
  import type { Note, Notes } from './notes.svelte';
  import { ui } from './state.svelte';
  import Scrollbars from './settings/Scrollbars.svelte';
  import { newDocumentConfig } from './settings/presets';

  interface Props {
    note: Note;
    /** Still visible, because the active note can not be drawn yet. */
    shown: boolean;
    notes: Notes;
    /** Pen settings a new note starts with. */
    config: () => EngineConfig | null;
    onReady: (note: Note, editor: Editor) => void;
  }

  let { note, shown, notes, config, onReady }: Props = $props();
  let host: HTMLDivElement;
  let error = $state<string | null>(null);
  /** The editor of this note, for the scrollbars once it exists. */
  let editor = $state<Editor | null>(null);

  onMount(() => {
    // The component belongs to one note for its whole life
    const own = note;
    let closed = false;
    let made: Editor | null = null;
    Editor.create(host).then(
      (created) => {
        if (closed) return created.dispose();
        made = created;
        editor = created;
        // A new note starts with the document look and page format that were saved as presets
        const first = created.documentConfig;
        const preset = newDocumentConfig(first, ui.prefs.v);
        if (JSON.stringify(preset) !== JSON.stringify(first)) {
          created.documentConfig = preset;
          // Choosing the look of a new note is not a change the user made
          void created.discardChanges();
        }
        created.setSecondButtonMovesPage(ui.prefs.v.secondButtonMovesPage);
        const stored = config();
        if (stored) {
          try {
            created.config = { ...created.config, ...stored };
          } catch (e) {
            console.warn('The stored pen settings could not be used.', e);
          }
        }
        notes.attach(own, created);
        onReady(own, created);
      },
      (e: unknown) => {
        error = e instanceof Error && e.message ? e.message : 'The drawing area could not start.';
        own.rejectReady(new Error(error));
      },
    );
    return () => {
      closed = true;
      notes.detach(own);
      made?.dispose();
      editor = null;
    };
  });

  // The settings that belong to the drawing area of every note
  $effect(() => {
    const moves = ui.prefs.v.secondButtonMovesPage;
    editor?.setSecondButtonMovesPage(moves);
  });
</script>

<div
  class={['editor-view', { hidden: !note.active && !shown }]}
  data-tab={note.id}
  data-ready={note.editor !== null}
  data-active={note.active}
  data-testid="tab-view"
  aria-hidden={!note.active}
  inert={!note.active}
>
  <div class="stage" bind:this={host} data-testid="stage" role="application" aria-label="Drawing area"></div>
  <Scrollbars {editor} visible={ui.prefs.v.showScrollbars} />
  {#if error}
    <div class="stage-error" role="alert">{error}</div>
  {/if}
</div>

<style>
  .editor-view {
    position: absolute;
    inset: 0;
  }
  .editor-view.hidden {
    visibility: hidden;
    pointer-events: none;
  }
  .stage {
    position: absolute;
    inset: 0;
    touch-action: none;
    cursor: var(--cursor-regular, crosshair);
  }
  .stage[data-drawing] {
    cursor: var(--cursor-drawing, crosshair);
  }
  .stage-error {
    position: absolute;
    inset: 0;
    display: grid;
    place-items: center;
    padding: 24px;
    text-align: center;
    color: var(--danger);
    background: var(--app-bg);
  }
</style>
