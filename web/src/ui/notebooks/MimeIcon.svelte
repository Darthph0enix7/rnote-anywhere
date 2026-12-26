<script lang="ts" module>
  // The icons of the file list. Desktop takes them from the icon theme of the system: a filled
  // page for notes and documents, and a coloured picture for images. These are drawn for this app.
  const PAGE = '<path d="M4 1h5v3.5A1.5 1.5 0 0 0 10.5 6H14v7a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V3a2 2 0 0 1 2-2z"/><path d="M10 1l4 4h-3.5a.5.5 0 0 1-.5-.5z"/>';
  const IMAGE = '<rect x="1" y="2.5" width="14" height="11" rx="1.5" fill="#f6f5f4"/><path d="M2 3.5h12v9H2z" fill="#62a0ea"/><circle cx="11" cy="6" r="1.3" fill="#f8e45c"/><path d="M2 12.5V10l3.5-3.5L9 10l1.5-1.5L14 12v.5z" fill="#26a269"/>';
  export type MimeKind = 'folder' | 'note' | 'pdf' | 'image' | 'text' | 'other';
</script>

<script lang="ts">
  import { DESKTOP_ICONS } from '../desktopicons';

  interface Props {
    kind: MimeKind;
    size?: number;
  }
  let { kind, size = 18 }: Props = $props();

  // Folders use the desktop's workspace folder icon (filled, 16x16).
  const folder = DESKTOP_ICONS['workspacelistentryicon-folder'];
</script>

{#if kind === 'folder' && folder}
  <svg class="mime" data-mime="folder" viewBox={folder.box} width={size} height={size} fill="currentColor" aria-hidden="true" focusable="false">
    {@html folder.svg}
  </svg>
{:else if kind === 'image'}
  <svg class="mime" data-mime="image" viewBox="0 0 16 16" width={size} height={size} aria-hidden="true" focusable="false">
    {@html IMAGE}
  </svg>
{:else}
  <svg class="mime" data-mime={kind} viewBox="0 0 16 16" width={size} height={size} fill="currentColor" aria-hidden="true" focusable="false">
    {@html PAGE}
  </svg>
{/if}

<style>
  .mime { display: block; }
</style>
