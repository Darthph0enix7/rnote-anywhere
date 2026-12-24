// Small inline icons, 24x24, drawn to match the text colour. No icon package.

export type IconName =
  | 'menu'
  | 'brush'
  | 'eraser'
  | 'undo'
  | 'redo'
  | 'minus'
  | 'plus'
  | 'zoom'
  | 'file'
  | 'open'
  | 'save'
  | 'new'
  | 'page'
  | 'close'
  | 'check'
  | 'hand'
  | 'probe'
  | 'pen'
  | 'trash'
  | 'split';

const PATHS: Record<IconName, string> = {
  menu: '<path d="M4 6.5h16M4 12h16M4 17.5h16"/>',
  brush:
    '<path d="M14.5 4.5l5 5-8 8-5-5z"/><path d="M6.5 12.5l5 5-2.6 2.6a3.5 3.5 0 0 1-5 -5z"/>',
  eraser:
    '<path d="M9 19.5l-4.5-4.5a1.5 1.5 0 0 1 0-2.1l8-8a1.5 1.5 0 0 1 2.1 0l4.9 4.9a1.5 1.5 0 0 1 0 2.1l-5.6 5.6z"/><path d="M9 19.5h10.5"/><path d="M9.2 9.2l5 5"/>',
  undo: '<path d="M8.5 5.5L4 10l4.5 4.5"/><path d="M4.5 10h9.2a5.8 5.8 0 0 1 0 11.6H10"/>',
  redo: '<path d="M15.5 5.5L20 10l-4.5 4.5"/><path d="M19.5 10h-9.2a5.8 5.8 0 0 0 0 11.6H14"/>',
  minus: '<path d="M5 12h14"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  zoom: '<circle cx="10.5" cy="10.5" r="6"/><path d="M15.2 15.2l4.8 4.8"/>',
  file: '<path d="M6.5 3.5h7l4.5 4.5v12.5h-11.5z"/><path d="M13.5 3.5V8H18"/><path d="M9 12h6M9 15.5h6"/>',
  open: '<path d="M3.5 7.5a1 1 0 0 1 1-1h5l2 2h8a1 1 0 0 1 1 1v8.5a1 1 0 0 1-1 1h-15a1 1 0 0 1-1-1z"/>',
  save: '<path d="M5 4.5h11l3 3v12H5z"/><path d="M8 4.5v5h7v-5"/><path d="M8 19.5v-6h8v6"/>',
  new: '<path d="M6.5 3.5h7l4.5 4.5v12.5h-11.5z"/><path d="M13.5 3.5V8H18"/><path d="M12 11v6M9 14h6"/>',
  page: '<path d="M6 3.5h12v17H6z"/><path d="M9 8h6M9 12h6M9 16h4"/>',
  close: '<path d="M6 6l12 12M18 6L6 18"/>',
  check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
  hand: '<path d="M8 12V6.2a1.4 1.4 0 0 1 2.8 0V11"/><path d="M10.8 11V5a1.4 1.4 0 0 1 2.8 0v6"/><path d="M13.6 11V6.5a1.4 1.4 0 0 1 2.8 0V15a5.5 5.5 0 0 1-5.5 5.5h-.6a5 5 0 0 1-3.6-1.5L4.6 15a1.5 1.5 0 0 1 2.1-2.1L8 14"/>',
  probe: '<circle cx="12" cy="12" r="8.5"/><path d="M12 3.5v4M12 16.5v4M3.5 12h4M16.5 12h4"/><circle cx="12" cy="12" r="1.6"/>',
  pen: '<path d="M4 20l1.2-4.6L16.4 4.2a1.4 1.4 0 0 1 2 0l1.4 1.4a1.4 1.4 0 0 1 0 2L8.6 18.8z"/><path d="M14.6 6l3.4 3.4"/>',
  trash: '<path d="M4.5 7h15"/><path d="M9.5 7V5h5v2"/><path d="M6.5 7l.9 12.5h9.2L17.5 7"/><path d="M10 11v5M14 11v5"/>',
  split:
    '<path d="M3.5 12h17" stroke-dasharray="2.4 2.4"/><path d="M12 4.5v4M12 15.5v4"/><path d="M9.5 7l2.5-2.5L14.5 7M9.5 17l2.5 2.5L14.5 17"/>',
};

export function iconPath(name: IconName): string {
  return PATHS[name];
}
