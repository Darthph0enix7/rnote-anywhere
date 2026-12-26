// The workspace storage layer. The interface (web/src/ui) imports from here only:
//
//   import { WorkspaceStore, Autosave, isWorkspaceError } from '../workspace';
//
//   // Open the store: reads the saved list of workspaces from IndexedDB.
//   const store = await WorkspaceStore.open();
//
//   // What the interface shows: the sidebar list, coloured and with an icon.
//   const workspaces = await store.listWorkspaces();
//   const school = workspaces[0]!;
//
//   // Folders first, then notes, then other files, natural order by name.
//   const entries = await store.listFolder(school.id);
//
//   // Create a note or open one.
//   const entry = await store.createNote(school.id, [], { content });
//   const note = await store.readNote({ workspace: school.id, segments: [], name: entry.name });
//
//   // Edit with autosave: `changed()` after every change; the bytes are written
//   // after a pause, at the latest after the interval, never twice at once.
//   let stamp = note.stamp;
//   const save = new Autosave({
//     bytes: () => engine.save(),
//     write: async (bytes) => {
//       const written = await store.writeNote(note.ref, bytes, { expect: stamp });
//       stamp = { size: written.size, modified: written.modified };
//     },
//     onState: (state) => showSaveState(state), // saved | waiting | saving | failed
//   });
//   engine.onChange(() => save.changed());
//   await save.flush(); // before closing the note
//
//   // Moving a note to a folder in another workspace.
//   await store.moveEntry(
//     { workspace: school.id, segments: [], name: 'note.rnote' },
//     { workspace: other.id, segments: ['archive'] },
//   );
//
//   // Typed errors the interface can explain in plain words.
//   try {
//     await store.createFolder(school.id, [], 'CON');
//   } catch (error) {
//     if (isWorkspaceError(error, 'reserved-name')) show(error.message);
//   }
//
// Other windows: `store.onChange(listener)` hears changes made here and in
// other windows on the same origin (BroadcastChannel). A note's file can be
// checked with `stampNote`: a write with `expect` is refused with `modified`
// when someone else changed it since it was read.

export { WorkspaceStore, BrowserBackend, hasFolderAccess, MAX_FILE_BYTES, type ChangeListener, type StoreOptions, type WorkspaceChange } from './store';
export { Autosave, FakeTimers, type AutosaveOptions } from './autosave';
export { WorkspaceError, isWorkspaceError, isCancelled, translate, wsError, type WorkspaceErrorCode } from './errors';
export {
  IndexedDbMeta,
  MemoryMeta,
  suggestWorkspaceName,
  type MetaStorage,
  type StoredWorkspace,
} from './meta';
export { PRIVATE_ROOT } from './private-backend';
export { NOTEBOOK_ICON_KEYS, NOTEBOOK_ICON_NAMES, NOTEBOOK_ICON_GROUPS, desktopIconName, toNotebookIcon, notebookIconName, type NotebookIconKey } from './notebook-icons';
export { MemoryBackend, type Backend, type BackendRecord } from './memory-backend';
export { FakeFs, type Fault, type Step } from './fake-fs';
export {
  NOTE_EXTENSION,
  checkName,
  duplicateName,
  naturalCompare,
  sameName,
  sortEntries,
  splitExtension,
  trashName,
  uniqueNoteName,
  isImportable,
  renamedTo,
  withNoteExtension,
  type DirHandle,
  type EntryInfo,
  type FileHandle,
  type Handle,
  type NoteRef,
  type NoteStamp,
  type StoreHooks,
} from './tree';
export {
  DEFAULT_WORKSPACE_COLOR,
  DEFAULT_WORKSPACE_ICON,
  WORKSPACE_ICONS,
  type DeletionPreview,
  type EntryFilter,
  type FolderEntry,
  type OpenNote,
  type SaveOptions,
  type SaveState,
  type SearchHit,
  type StorageInfo,
  type TrashItem,
  type Workspace,
  type WorkspaceFields,
  type WorkspaceIcon,
  type WorkspaceKind,
} from './types';
