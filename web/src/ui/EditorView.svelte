<script lang="ts">
  // One open note: an Editor with its own drawing element. Hidden notes stay in the page, so they
  // keep their view and undo history, but take no input.
  import { onMount } from 'svelte';
  import { Editor, type EngineConfig } from '../editor/editor';
  import type { Note, Notes } from './notes.svelte';

  interface Props {
    note: Note;
    notes: Notes;
    /** Pen settings a new note starts with. */
    config: () => EngineConfig | null;
    onReady: (note: Note, editor: Editor) => void;
  }

  let { note, notes, config, onReady }: Props = $props();
  let host: HTMLDivElement;
  let error = $state<string | null>(null);

  onMount(() => {
    // The component belongs to one note for its whole life
    const own = note;
    let closed = false;
    let editor: Editor | null = null;
    Editor.create(host).then(
      (created) => {
        if (closed) return created.dispose();
        editor = created;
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
      editor?.dispose();
    };
  });
</script>

<div
  class={['editor-view', { hidden: !note.active }]}
  data-tab={note.id}
  data-ready={note.editor !== null}
  data-active={note.active}
  data-testid="tab-view"
  aria-hidden={!note.active}
  inert={!note.active}
>
  <div class="stage" bind:this={host} data-testid="stage" role="application" aria-label="Drawing area"></div>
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
  }
</style>
