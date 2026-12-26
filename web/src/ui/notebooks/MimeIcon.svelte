<script lang="ts" module>
  // The icons the desktop's file list shows for its rows (crates/rnote-ui/src/workspacebrowser/mod.rs:
  // the file info's `standard::icon`, a GIO themed icon), taken from the Adwaita symbolic
  // theme the desktop is built on. The desktop never draws its own file rows' icons:
  // a note (.rnote) or a PDF is a text page (text-x-generic), an image is the picture icon
  // (image-x-generic), a folder is the folder (folder, the same shape as the workspace icon
  // of the desktop, crates/rnote-ui/data/ui/workspaceicons/workspacelistentryicon-folder-symbolic.svg).
  // Symbolic icons take the text colour (currentColor) and are filled shapes.
  const PAGE = '<path d="m 5 1 c -1.644531 0 -3 1.355469 -3 3 v 9 c 0 1.644531 1.355469 3 3 3 h 6 c 1.644531 0 3 -1.355469 3 -3 v -7.5 c 0 -0.265625 -0.105469 -0.519531 -0.292969 -0.707031 l -3.5 -3.5 c -0.1875 -0.1875 -0.441406 -0.292969 -0.707031 -0.292969 z m 0 2 h 4 v 1.5 c 0 1 0.5 1.5 1.5 1.5 h 1.5 v 7 c 0 0.570312 -0.429688 1 -1 1 h -6 c -0.570312 0 -1 -0.429688 -1 -1 v -9 c 0 -0.570312 0.429688 -1 1 -1 z m 0 0"/>';
  // The coloured picture icon (Adwaita scalable image-x-generic, as GIO picks for image/*:
  // a light photo with a folded corner and a yellow sun). It keeps its own colours.
  const IMAGE = '<path d="m 16 27.929688 h 96 c 4.433594 0 8 3.570312 8 8 v 50.070312 l -30 30 h -74 c -4.433594 0 -8 -3.566406 -8 -8 v -72.070312 c 0 -4.429688 3.566406 -8 8 -8 z m 0 0" fill="#f6f5f4"/><path d="m 120 86.125 h -22 c -4.433594 0 -8 3.570312 -8 8 v 21.875 z m 0 0" fill="#deddda"/><path d="m 16 36 v 72 h 74 v -13.875 c 0 -4.433594 3.566406 -8 8 -8 h 14 v -50.125 z m 0 0" fill="#f6d32d"/>';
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
  <svg class="mime" data-mime="image" viewBox="0 0 128 128" width={size} height={size} aria-hidden="true" focusable="false">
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
