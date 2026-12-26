<script lang="ts">
  // The About dialog, after desktop Rnote's adw::AboutDialog
  // (crates/rnote-ui/src/dialogs/mod.rs:23-50 with the metadata of meson.build):
  // the app icon, name, version and comments, then the rows for the website,
  // support, issues and licence, then the pencil sound credit desktop's
  // about window shows.
  import Dialog from './Dialog.svelte';
  import Icon from './Icon.svelte';

  interface Props { onClose: () => void }
  let { onClose }: Props = $props();

  const VERSION = '0.14.2';
</script>

<Dialog id="about-dialog" title="About Rnote" onEscape={onClose}>
  <div class="about">
    <div class="about-logo" aria-hidden="true"><Icon name="brush" size={38} /></div>
    <div class="about-head">
      <h3 class="about-name">Rnote</h3>
      <p class="about-ver">Version {VERSION} (web)</p>
      <p class="about-desc">Sketch and take handwritten notes</p>
      <p class="about-dev">Developed by Felix Zwettler</p>
    </div>
  </div>
  <div class="boxed about-box">
    <div class="boxed-row">
      <span class="texts"><span class="title">Website</span><a class="subtitle about-link" href="https://rnote.flxzt.net" target="_blank" rel="noopener noreferrer">rnote.flxzt.net</a></span>
    </div>
    <div class="boxed-row">
      <span class="texts"><span class="title">Support Questions</span><a class="subtitle about-link" href="https://github.com/flxzt/rnote/discussions" target="_blank" rel="noopener noreferrer">github.com/flxzt/rnote/discussions</a></span>
    </div>
    <div class="boxed-row">
      <span class="texts"><span class="title">Report an Issue</span><a class="subtitle about-link" href="https://github.com/flxzt/rnote/issues" target="_blank" rel="noopener noreferrer">github.com/flxzt/rnote/issues</a></span>
    </div>
    <div class="boxed-row">
      <span class="texts"><span class="title">License</span><span class="subtitle">GNU General Public License, version 3 or later</span></span>
    </div>
  </div>
  <p class="about-credit">
    Pen sound: <a href="https://freesound.org/people/InspectorJ/sounds/398271/" target="_blank" rel="noopener noreferrer">"Pencil, Writing, Close, A" by InspectorJ</a>,
    licensed under <a href="https://creativecommons.org/licenses/by/3.0/" target="_blank" rel="noopener noreferrer">CC BY 3.0</a>, changed to mono.
  </p>
  {#snippet actions()}
    <button class="pill suggested" type="button" data-autofocus onclick={onClose}>Close</button>
  {/snippet}
</Dialog>

<style>
  .about { display: flex; gap: 16px; align-items: center; }
  .about-logo {
    display: inline-flex; align-items: center; justify-content: center;
    width: 72px; height: 72px; border-radius: 18px;
    background: var(--accent-soft); color: var(--accent-strong); flex: 0 0 auto;
  }
  .about-head { min-width: 0; }
  .about-name { margin: 0; font-size: 1.25rem; }
  .about-ver { margin: 2px 0 6px; color: var(--text-dim); font-size: 0.84rem; }
  .about-desc { margin: 0; font-size: 0.9rem; }
  .about-dev { margin: 2px 0 0; color: var(--text-dim); font-size: 0.8rem; }
  .about-box .boxed-row { min-height: var(--row-height); }
  .about-link { color: var(--accent-strong); text-decoration: none; overflow-wrap: anywhere; }
  .about-link:hover { text-decoration: underline; }
  a { color: var(--accent-strong); }
  .about-credit { margin: 0; font-size: 0.78rem; color: var(--text-dim); }
</style>
