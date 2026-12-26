<script lang="ts">
  import { DESKTOP_ICONS } from './desktopicons';
  import { iconPath, type IconName } from './icons';
  import { PEN_ICON_PATHS } from './penicons';

  interface Props {
    name: IconName | string;
    size?: number;
    stroke?: number;
  }

  let { name, size = 20, stroke = 1.7 }: Props = $props();

  /** Upstream desktop icons are solid shapes in a 16x16 box. */
  const penPaths = $derived(PEN_ICON_PATHS[name] ?? null);
  /** Complete drawings, for icons with transforms or faded parts. */
  const desktop = $derived(DESKTOP_ICONS[name] ?? null);
</script>

{#if desktop}
  <svg class="icon" data-icon-set="desktop" viewBox={desktop.box} width={size} height={size} fill="currentColor" aria-hidden="true" focusable="false">
    <!-- Generated from files in this repository, never from user input -->
    {@html desktop.svg}
  </svg>
{:else if penPaths}
  <svg
    class="icon icon-pen"
    data-icon-set="pen"
    viewBox="0 0 16 16"
    width={size}
    height={size}
    fill="currentColor"
    stroke="none"
    aria-hidden="true"
    focusable="false"
  >
    {#each penPaths as d}
      <path {d} />
    {/each}
  </svg>
{:else}
  <svg
    class="icon"
    data-icon-set="web"
    viewBox="0 0 24 24"
    width={size}
    height={size}
    fill="none"
    stroke="currentColor"
    stroke-width={stroke}
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
    focusable="false"
  >
    {@html iconPath(name as IconName)}
  </svg>
{/if}
