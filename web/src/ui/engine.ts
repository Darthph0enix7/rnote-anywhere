// Engine commands every component may call. This object is handed to the
// helpers in this folder; App.svelte fills it in, so those helpers only need
// the types here.
import type { PenStyle } from '../editor/editor';

export interface EngineApi {
  /** The editor of the active tab, or null when there is none. */
  editor(): import('../editor/editor').Editor | null;
  /** True when the active editor is busy with a pointer contact. */
  penDown(): boolean;
  apply(tool: PenStyle): void;
  undo(): void;
  redo(): void;
  zoomBy(factor: number): void;
  zoomTo(percent: number): void;
  zoomFitWidth(): void;
  addPage(): void;
  removePage(): void;
  resizeToFit(): void;
  clearDocument(): void;
  returnToOrigin(): void;
}
