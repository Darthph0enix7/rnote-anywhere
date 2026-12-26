// Interface preferences, kept in the browser for this origin.
import { KEYS, readJson, writeJson } from './storage';

export type ThemePreference = 'system' | 'light' | 'dark';
export type SidebarPage = 'workspace' | 'settings';

export interface Prefs {
  /** The sidebar is open on the right side. */
  sidebar: boolean;
  sidebarPage: SidebarPage;
  /** The toolbar and the other floating bars sit on the right side for a left-handed user. */
  leftHanded: boolean;
  focusMode: boolean;
  theme: ThemePreference;
  touchDrawing: boolean;
  penSounds: boolean;
  showScrollbars: boolean;
  blockPinchZoom: boolean;
  /** The second side button of a pen moves the page instead of using its shortcut. */
  secondButtonMovesPage: boolean;
  respectBorders: boolean;
  snapPositions: boolean;
  // Page settings
  autosave: boolean;
  autosaveIntervalSecs: number;
  optimizeEpd: boolean;
  inertialScrolling: boolean;
  regularCursor: string;
  showDrawingCursor: boolean;
  drawingCursor: string;
  // Page preset
  formatPreset: { width: number; height: number; dpi: number } | null;
  documentPreset: Record<string, unknown> | null;
  // Last used workspace
  workspaceId: string | null;
  // View
  fullscreen: boolean;
}

export const DEFAULT_PREFS: Prefs = {
  sidebar: typeof window !== 'undefined' && window.innerWidth >= 1250,
  sidebarPage: 'workspace',
  leftHanded: false,
  focusMode: false,
  theme: 'system',
  touchDrawing: false,
  penSounds: false,
  showScrollbars: false,
  blockPinchZoom: false,
  secondButtonMovesPage: true,
  respectBorders: false,
  snapPositions: false,
  autosave: true,
  autosaveIntervalSecs: 120,
  optimizeEpd: false,
  inertialScrolling: true,
  regularCursor: 'dot-medium',
  showDrawingCursor: true,
  drawingCursor: 'dot-small',
  formatPreset: null,
  documentPreset: null,
  workspaceId: null,
  fullscreen: false,
};

export function loadPrefs(): Prefs {
  const stored = readJson<Partial<Prefs>>(KEYS.prefs);
  const out: Prefs = { ...DEFAULT_PREFS };
  if (stored && typeof stored === 'object') {
    const s = stored as Record<string, unknown>;
    for (const key of Object.keys(DEFAULT_PREFS) as (keyof Prefs)[]) {
      const sample = DEFAULT_PREFS[key];
      const got = s[key];
      if (got === undefined) continue;
      if (sample === null) {
        if (key === 'formatPreset' && got && typeof got === 'object') {
          const g = got as Record<string, unknown>;
          if (typeof g.width === 'number' && typeof g.height === 'number' && typeof g.dpi === 'number') {
            out.formatPreset = { width: g.width, height: g.height, dpi: g.dpi };
          }
        } else if (key === 'documentPreset' && got && typeof got === 'object') {
          out.documentPreset = got as Record<string, unknown>;
        } else if (key === 'workspaceId' && typeof got === 'string') {
          out.workspaceId = got;
        }
      } else if (typeof got === typeof sample) {
        (out as unknown as Record<string, unknown>)[key] = got;
      }
    }
  }
  if (typeof window !== 'undefined' && window.innerWidth < 1250) out.sidebar = false;
  if (!['system', 'light', 'dark'].includes(out.theme)) out.theme = 'system';
  if (!['workspace', 'settings'].includes(out.sidebarPage)) out.sidebarPage = 'workspace';
  out.autosaveIntervalSecs = Math.min(9999, Math.max(5, Math.round(out.autosaveIntervalSecs || 120)));
  return out;
}

export function savePrefs(prefs: Prefs): void {
  writeJson(KEYS.prefs, prefs);
}
