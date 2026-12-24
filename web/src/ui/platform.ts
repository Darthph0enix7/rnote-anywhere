// Small browser facts for the interface: does it run on a Mac, does it have
// native file pickers. Kept apart so the components stay simple.

export const IS_MAC: boolean =
  typeof navigator !== 'undefined' &&
  (/Mac|iPhone|iPad|iPod/.test(navigator.platform || '') || /Mac OS X/.test(navigator.userAgent || ''));

/** The label of the main modifier key on this computer. */
export const MOD: string = IS_MAC ? '⌘' : 'Ctrl';

/** Text shown on a button for a shortcut, for example `⌘S` or `Ctrl+S`. */
export function keyHint(...parts: string[]): string {
  return parts.filter(Boolean).join(IS_MAC ? '' : '+');
}

export interface PickerWindow extends Window {
  showOpenFilePicker?: unknown;
  showSaveFilePicker?: unknown;
  showDirectoryPicker?: unknown;
}

export function hasFilePicker(): boolean {
  return typeof window !== 'undefined' && typeof (window as PickerWindow).showSaveFilePicker === 'function';
}

export function hasDirectoryPicker(): boolean {
  return typeof window !== 'undefined' && typeof (window as PickerWindow).showDirectoryPicker === 'function';
}

/** True when a key event leaves the text in a field or a text area to the page. */
export function isTextEntry(target: EventTarget | null): boolean {
  const el = target as HTMLElement | null;
  if (!el || !el.tagName) return false;
  if (el.isContentEditable) return true;
  const tag = el.tagName;
  if (tag === 'TEXTAREA') return true;
  if (tag === 'SELECT') return true;
  if (tag === 'INPUT') {
    const type = (el as HTMLInputElement).type;
    return !['checkbox', 'radio', 'button', 'submit', 'range', 'color', 'file'].includes(type);
  }
  return false;
}

/** Plain words for a size in bytes. */
export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes < 0) return '0 B';
  if (bytes < 1024) return `${Math.round(bytes)} B`;
  const units = ['kB', 'MB', 'GB', 'TB'];
  let value = bytes / 1024;
  let unit = 0;
  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024;
    unit += 1;
  }
  return `${value < 10 ? value.toFixed(1) : Math.round(value)} ${units[unit]}`;
}

/** The text of a known error, never empty. */
export function errorText(error: unknown, fallback = 'Please try again.'): string {
  if (error instanceof Error && error.message) return error.message;
  if (typeof error === 'string' && error) return error;
  return fallback;
}

export function prefersReducedMotion(): boolean {
  return typeof window !== 'undefined' && typeof window.matchMedia === 'function' &&
    window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

export interface CursorChoice {
  id: string;
  label: string;
}

/** The 18 cursor choices of the settings page: crosshair, dot, teardrop and beam in three sizes. */
export const CURSOR_CHOICES: CursorChoice[] = [
  { id: 'crosshair-small', label: 'Crosshair (Small)' },
  { id: 'crosshair-medium', label: 'Crosshair (Medium)' },
  { id: 'crosshair-large', label: 'Crosshair (Large)' },
  { id: 'dot-small', label: 'Dot (Small)' },
  { id: 'dot-medium', label: 'Dot (Medium)' },
  { id: 'dot-large', label: 'Dot (Large)' },
  { id: 'teardrop-nw-small', label: 'Teardrop NW (Small)' },
  { id: 'teardrop-nw-medium', label: 'Teardrop NW (Medium)' },
  { id: 'teardrop-nw-large', label: 'Teardrop NW (Large)' },
  { id: 'teardrop-ne-small', label: 'Teardrop NE (Small)' },
  { id: 'teardrop-ne-medium', label: 'Teardrop NE (Medium)' },
  { id: 'teardrop-ne-large', label: 'Teardrop NE (Large)' },
  { id: 'teardrop-n-small', label: 'Teardrop N (Small)' },
  { id: 'teardrop-n-medium', label: 'Teardrop N (Medium)' },
  { id: 'teardrop-n-large', label: 'Teardrop N (Large)' },
  { id: 'beam-small', label: 'Beam (Small)' },
  { id: 'beam-medium', label: 'Beam (Medium)' },
  { id: 'beam-large', label: 'Beam (Large)' },
];
