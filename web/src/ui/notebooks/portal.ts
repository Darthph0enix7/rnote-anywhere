// A Svelte action that moves an element to the end of <body>.
//
// Dialogs, menus and small pop-ups of the Workspace page are written inside
// the sidebar. While the sidebar is a stacking context (z-index 20 in this
// base build, below the floating tool bar at 25), a fixed-position dialog
// inside it would paint under the tool bar. Moving the popup to the body puts
// it in the root stacking context, where its own z-index (--z-dialog,
// --z-menu) applies as intended.
export function portal(node: HTMLElement): { destroy: () => void } {
  const host = document.createElement('div');
  host.className = 'portal-host';
  host.style.display = 'contents';
  document.body.appendChild(host);
  host.appendChild(node);
  return {
    destroy() {
      host.remove();
    },
  };
}
