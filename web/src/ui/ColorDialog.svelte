<script lang="ts">
  // Choose a colour. Used by the colour bar, the settings and the notebooks.
  import type { Color } from '../editor/background';
  import { untrack } from 'svelte';
  import Dialog from './Dialog.svelte';

  interface Props {
    title?: string;
    color: Color;
    /** Whether the colour can be translucent. */
    alpha?: boolean;
    onSelect: (color: Color) => void;
    onCancel: () => void;
  }

  let { title = 'Pick a Color', color, alpha = true, onSelect, onCancel }: Props = $props();
  let picked = $state<Color>(untrack(() => ({ ...color })));
  const hex = $derived('#' + [picked.r, picked.g, picked.b].map((v) => Math.round(v * 255).toString(16).padStart(2, '0')).join(''));

  function setHex(value: string): void {
    const n = parseInt(value.slice(1), 16);
    picked = { r: (n >> 16) / 255, g: ((n >> 8) & 255) / 255, b: (n & 255) / 255, a: alpha ? picked.a : 1 };
  }
</script>

<Dialog id="color-dialog" {title} onEscape={onCancel}>
  <input type="color" value={hex} aria-label="Color" data-testid="color-dialog-input" oninput={(e) => setHex(e.currentTarget.value)} />
  {#snippet actions()}
    <button class="pill" type="button" data-testid="color-dialog-cancel" onclick={onCancel}>Cancel</button>
    <button class="pill suggested" type="button" data-testid="color-dialog-select" onclick={() => onSelect(picked)}>Select</button>
  {/snippet}
</Dialog>
