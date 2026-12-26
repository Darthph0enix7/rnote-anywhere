<script lang="ts">
  // Asks where a note goes: into a notebook, or to a file on the computer.
  // Laid out with the shared libadwaita rows: an entry row for the name, a
  // notebook row when there are notebooks, and a boxed list of the folders
  // in the chosen notebook, each a button row.
  import type { FolderEntry, Workspace, WorkspaceStore } from '../workspace';
  import Dialog from './Dialog.svelte';
  import { errorText } from './platform';

  interface Props {
    store: WorkspaceStore | null;
    name: string;
    /** Both return whether the note was saved. */
    onNotebook: (workspace: string, segments: string[], name: string) => Promise<boolean>;
    onComputer: (name: string) => Promise<boolean>;
    onClose: () => void;
  }

  let { store, name, onNotebook, onComputer, onClose }: Props = $props();
  // svelte-ignore state_referenced_locally
  let text = $state(name);
  let workspaces = $state.raw<Workspace[]>([]);
  let workspace = $state('');
  let segments = $state.raw<string[]>([]);
  let folders = $state.raw<FolderEntry[]>([]);
  let problem = $state('');
  let working = $state(false);

  $effect(() => {
    void store?.listWorkspaces().then((all) => {
      workspaces = all.filter((w) => w.permission === 'granted' || w.permission === 'private');
      workspace = workspaces[0]?.id ?? '';
    });
  });

  $effect(() => {
    const [id, path] = [workspace, segments];
    if (!store || !id) return;
    problem = '';
    store.listEntries(id, path, 'folders').then(
      (list) => {
        if (id === workspace && path === segments) folders = list;
      },
      (e: unknown) => (problem = errorText(e)),
    );
  });

  async function run(save: () => Promise<boolean>): Promise<void> {
    if (working) return;
    working = true;
    const saved = await save().catch(() => false);
    working = false;
    if (saved) onClose();
  }

  const notebook = () => run(() => onNotebook(workspace, segments, text.trim()));
  const computer = () => run(() => onComputer(text.trim()));
</script>

<Dialog id="save-dialog" title="Save note" onEscape={onClose}>
  <form
    class="save"
    data-testid="save-form"
    onsubmit={(e) => {
      e.preventDefault();
      if (text.trim()) void (workspace ? notebook() : computer());
    }}
  >
    <section class="group">
      <div class="boxed">
        <label class="boxed-row">
          <span class="texts">
            <span class="title">Name</span>
          </span>
          <input class="input save-name" data-testid="save-name" data-autofocus bind:value={text} onfocus={(e) => e.currentTarget.select()} />
        </label>
        {#if workspaces.length > 0}
          <div class="boxed-row">
            <label class="texts" for="save-workspace">
              <span class="title">Notebook</span>
            </label>
            <select id="save-workspace" class="input save-select" data-testid="save-workspace" bind:value={workspace} onchange={() => (segments = [])}>
              {#each workspaces as w (w.id)}<option value={w.id}>{w.name}</option>{/each}
            </select>
          </div>
        {/if}
      </div>
    </section>
    {#if workspaces.length > 0}
      <section class="group" aria-labelledby="save-folder-title">
        <h3 class="group-title" id="save-folder-title">Folder</h3>
        <p class="save-path" data-testid="save-folder">{['/', ...segments].join(' ')}</p>
        <div class="boxed save-folders">
          {#if segments.length > 0}
            <button class="boxed-row save-folder-row" type="button" onclick={() => (segments = segments.slice(0, -1))}>
              <span class="folder-icon" aria-hidden="true">↰</span>
              <span class="texts"><span class="title">Up</span></span>
            </button>
          {/if}
          {#each folders as folder (folder.name)}
            <button class="boxed-row save-folder-row" type="button" data-testid="save-folder-{folder.name}" onclick={() => (segments = [...segments, folder.name])}>
              <span class="folder-icon" aria-hidden="true">▸</span>
              <span class="texts"><span class="title">{folder.name}</span></span>
            </button>
          {/each}
          {#if folders.length === 0}
            <p class="boxed-row save-folder-empty"><span class="texts"><span class="subtitle">No folders here.</span></span></p>
          {/if}
        </div>
      </section>
    {:else}
      <p class="muted save-note">There is no notebook here, so the note is saved as a file.</p>
    {/if}
    {#if problem}<p class="form-error" role="alert">{problem}</p>{/if}
    <button type="submit" hidden aria-hidden="true" tabindex="-1">Save</button>
  </form>
  {#snippet actions()}
    <button class="pill" type="button" onclick={onClose}>Cancel</button>
    <button class="pill" type="button" data-testid="save-computer" disabled={working || !text.trim()} onclick={() => void computer()}>Save as file</button>
    {#if workspace}
      <button class="pill suggested" type="button" data-testid="save-notebook" disabled={working || !text.trim()} onclick={() => void notebook()}>Save in notebook</button>
    {/if}
  {/snippet}
</Dialog>

<style>
  .save { display: flex; flex-direction: column; gap: 14px; }
  .save-name { flex: 1 1 200px; min-width: 0; width: auto; text-align: right; }
  .save-select { flex: 0 1 210px; min-width: 0; max-width: 62%; }
  .save-path { margin: 0; font-size: 0.82rem; color: var(--text-dim); overflow-wrap: anywhere; }
  .save-folders { max-height: 30vh; overflow: auto; }
  .save-folder-row { border: 0; background: transparent; font: inherit; text-align: left; width: 100%; }
  .folder-icon { color: var(--text-dim); width: 18px; text-align: center; flex: 0 0 auto; }
  .save-folder-empty { cursor: default; }
  .save-folder-empty:hover { background: transparent; }
  .save-note { margin: 0; font-size: 0.86rem; }
  .form-error { margin: 0; color: var(--danger); font-size: 0.86rem; }
</style>
