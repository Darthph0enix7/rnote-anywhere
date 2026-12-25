<script lang="ts">
  // The emoji chooser of the typewriter. The list is only loaded when it is opened.
  interface Props {
    onPick: (emoji: string) => void;
  }

  let { onPick }: Props = $props();
  let search = $state('');
  const list = import('./emoji').then((m) => m.EMOJI);

  function matching(items: [string, string][]): [string, string][] {
    const words = search.toLowerCase().split(/\s+/).filter(Boolean);
    return words.length ? items.filter(([, name]) => words.every((w) => name.toLowerCase().includes(w))) : items;
  }
</script>

<input class="input" type="search" placeholder="Search emoji" aria-label="Search emoji" data-testid="emoji-search" bind:value={search} />
{#await list then groups}
  {#each groups as [group, all] (group)}
    {@const items = matching(all)}
    {#if items.length > 0}
      <div class="group">{group}</div>
      <div class="grid">
        {#each items as [emoji, name] (emoji)}
          <button type="button" title={name} aria-label={name} data-emoji={emoji} onclick={() => onPick(emoji)}>{emoji}</button>
        {/each}
      </div>
    {/if}
  {/each}
{:catch}
  <p>The emoji could not be loaded.</p>
{/await}

<style>
  .input { width: 100%; flex: 0 0 auto; }
  .group { font-size: 0.7rem; font-weight: 700; color: var(--text-dim); }
  .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(38px, 1fr)); }
  button {
    height: 38px;
    padding: 0;
    border: 0;
    border-radius: 8px;
    background: transparent;
    color: var(--text);
    font-size: 1.35rem;
    line-height: 1;
    cursor: pointer;
    content-visibility: auto;
  }
  button:hover { background: var(--hover); }
  @media (hover: none) and (pointer: coarse) {
    .grid { grid-template-columns: repeat(auto-fill, minmax(44px, 1fr)); }
    button { height: 44px; }
  }
</style>
