// What the text buttons of the typewriter page ask the editor to do.
export type TextFormat =
  | { kind: 'bold'; on: boolean }
  | { kind: 'italic'; on: boolean }
  | { kind: 'underline'; on: boolean }
  | { kind: 'strikethrough'; on: boolean }
  | { kind: 'reset' }
  | { kind: 'align'; alignment: 'start' | 'center' | 'end' | 'fill' }
  | { kind: 'font_size'; size: number }
  | { kind: 'font_family'; family: string };

// What the action buttons of the selector page ask the editor to do
// (desktop: the win.selection-* actions of crates/rnote-ui/src/appwindow/actions.rs).
export type SelectionAction = 'select_all' | 'deselect_all' | 'invert_color' | 'duplicate' | 'delete';
