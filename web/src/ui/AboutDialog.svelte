<script lang="ts">
  // The About dialog, after desktop Rnote: name, version, description and links.
  import Dialog from './Dialog.svelte';
  import Icon from './Icon.svelte';

  interface Props { onClose: () => void }
  let { onClose }: Props = $props();

  const VERSION = '0.14.2 web';
</script>

<Dialog id="about-dialog" title="About Rnote" onEscape={onClose}>
  <div class="about">
    <div class="about-logo" aria-hidden="true"><Icon name="brush" size={34} /></div>
    <div>
      <h3 class="about-name">Rnote</h3>
      <p class="about-ver">Version {VERSION}</p>
      <p class="about-desc">Sketch and take handwritten notes in the browser. An open-source app to sketch and take handwritten notes, from the Rnote project.</p>
    </div>
  </div>
  <dl class="about-meta">
    <dt>Website</dt><dd><a href="https://rnote.flxzt.net" target="_blank" rel="noopener noreferrer">rnote.flxzt.net</a></dd>
    <dt>Issues</dt><dd><a href="https://github.com/flxzt/rnote/issues" target="_blank" rel="noopener noreferrer">github.com/flxzt/rnote/issues</a></dd>
    <dt>Licence</dt><dd>GNU General Public License, version 3 or later</dd>
  </dl>
  <p class="about-credit">
    Pen sound: <a href="https://freesound.org/people/InspectorJ/sounds/398271/" target="_blank" rel="noopener noreferrer">"Pencil, Writing, Close, A" by InspectorJ</a>,
    licensed under <a href="https://creativecommons.org/licenses/by/3.0/" target="_blank" rel="noopener noreferrer">CC BY 3.0</a>, changed to mono.
  </p>
  {#snippet actions()}
    <button class="btn btn-primary" type="button" data-autofocus onclick={onClose}>Close</button>
  {/snippet}
</Dialog>

<style>
  .about { display: flex; gap: 14px; align-items: flex-start; }
  .about-logo { display: inline-flex; align-items: center; justify-content: center; width: 56px; height: 56px; border-radius: 14px; background: var(--accent-soft); color: var(--accent-strong); flex: 0 0 auto; }
  .about-name { margin: 0; font-size: 1.1rem; }
  .about-ver { margin: 2px 0 6px; color: var(--text-dim); font-size: 0.84rem; }
  .about-desc { margin: 0; font-size: 0.88rem; }
  .about-meta { margin: 0; display: grid; grid-template-columns: max-content 1fr; gap: 6px 14px; font-size: 0.86rem; }
  .about-meta dt { color: var(--text-dim); }
  .about-meta dd { margin: 0; overflow-wrap: anywhere; }
  a { color: var(--accent-strong); }
  .about-credit { margin: 0; font-size: 0.78rem; color: var(--text-dim); }
</style>
