<script lang="ts">
  // Asks where a note goes: into a notebook, or to a file on the computer.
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
    onsubmit={(e) => {
      e.preventDefault();
      if (text.trim()) void (workspace ? notebook() : computer());
    }}
  >
    <label>
      Name
      <input class="input" data-testid="save-name" data-autofocus bind:value={text} onfocus={(e) => e.currentTarget.select()} />
    </label>
    {#if workspaces.length > 0}
      <label>
        Notebook
        <select class="input" data-testid="save-workspace" bind:value={workspace} onchange={() => (segments = [])}>
          {#each workspaces as w (w.id)}<option value={w.id}>{w.name}</option>{/each}
        </select>
      </label>
      <div class="folders" aria-label="Folder">
        <p data-testid="save-folder">Folder: {['/', ...segments].join(' ')}</p>
        {#if segments.length > 0}
          <button class="btn" type="button" onclick={() => (segments = segments.slice(0, -1))}>Up</button>
        {/if}
        {#each folders as folder (folder.name)}
          <button class="btn" type="button" onclick={() => (segments = [...segments, folder.name])}>{folder.name}</button>
        {/each}
      </div>
    {:else}
      <p class="muted">There is no notebook here, so the note is saved as a file.</p>
    {/if}
    {#if problem}<p role="alert">{problem}</p>{/if}
    <button type="submit" hidden aria-hidden="true" tabindex="-1">Save</button>
  </form>
  {#snippet actions()}
    <button class="btn" type="button" onclick={onClose}>Cancel</button>
    <button class="btn" type="button" data-testid="save-computer" disabled={working || !text.trim()} onclick={() => void computer()}>Save as file</button>
    {#if workspace}
      <button class="btn btn-primary" type="button" data-testid="save-notebook" disabled={working || !text.trim()} onclick={() => void notebook()}>Save in notebook</button>
    {/if}
  {/snippet}
</Dialog>

<style>
  .save { display: flex; flex-direction: column; gap: 14px; }
  label { display: flex; flex-direction: column; gap: 4px; font-size: 0.86rem; }
  .folders { display: flex; flex-wrap: wrap; gap: 6px; max-height: 30vh; overflow: auto; }
  .folders p { flex: 1 0 100%; margin: 0; font-size: 0.86rem; overflow-wrap: anywhere; }
</style>
