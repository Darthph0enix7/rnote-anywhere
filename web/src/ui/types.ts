// Shapes shared between the components.
import type { Editor, EditorState } from '../editor/editor';
import type { EngineConfig } from '../editor/config';

export interface TabView {
  id: number;
  /** What the tab is called. */
  title: string;
  /** The file name, or null for a note that was never saved. */
  fileName: string | null;
  /** The note in the workspace notebook, if any. */
  ref: { workspace: string; segments: string[]; name: string } | null;
  /** `empty`: nothing drawn yet; `note`: comes from a file; `unsaved`: a new note not saved yet. */
  kind: 'empty' | 'note' | 'unsaved';
  dirty: boolean;
  saveState: 'saved' | 'waiting' | 'saving' | 'failed';
  failure: string | null;
  /** Someone else changed the note in the notebook while it was open here. */
  conflict: boolean;
  active: boolean;
  /** A file opened from the computer (not the notebook) has a handle to save back to. */
  handle: FileSystemFileHandle | null;
  editor: Editor | null;
  state: EditorState | null;
  config: EngineConfig | null;
}

/** A name for a tab: the file name without the extension, or `New Document`. */
export function titleFor(fileName: string | null): string {
  if (!fileName) return 'New Document';
  return fileName.replace(/\.rnote$/i, '') || 'New Document';
}
