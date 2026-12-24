// Reading and writing the engine configuration. The UI keeps the whole object
// from editor.config and writes a changed copy back, so fields the UI does not
// know survive.
import type { Editor } from '../editor/editor';
import type { EngineConfig } from '../editor/config';
import { savePens } from './remembered';
import { ui } from './state.svelte';

/** A deep copy of an engine configuration that can be changed freely. */
export function copyConfig(config: EngineConfig): EngineConfig {
  return JSON.parse(JSON.stringify(config)) as EngineConfig;
}

/** Applies a change to a copy of the active configuration. */
export function changeConfig(editor: Editor | null, change: (draft: EngineConfig) => void): EngineConfig | null {
  if (!editor) return null;
  const current = editor.config;
  const draft = copyConfig(current);
  change(draft);
  editor.config = draft;
  ui.config.v = draft;
  savePens(draft);
  return draft;
}

/** Saves the configuration the engine just reported. */
export function rememberConfig(config: EngineConfig): void {
  ui.config.v = config;
  savePens(config);
}
