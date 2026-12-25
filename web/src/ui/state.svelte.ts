// Shared application state: what is open, what is showing, and the layers.
// The running pieces (open tabs, the workspace store) are created in the
// component tree; this object only holds what every component needs to read.
//
// Every field is a small holder with `get`/`set`, so this file stays plain
// TypeScript and any component can read and change the values.
import type { PenStyle } from '../editor/editor';
import type { EngineConfig } from '../editor/config';
import type { Color } from '../editor/background';
import { ModalStack, type ModalEntry } from './modal.svelte';
import { cloneColor } from './palette';
import { loadPrefs, savePrefs, type Prefs } from './preferences';
import { loadPalette, savePalette, loadSlots, saveSlots, type PaletteState, type PenSlots } from './remembered';

export interface Toast {
  id: number;
  message: string;
  kind: 'info' | 'error';
  action?: { label: string; run: () => void };
  sticky: boolean;
  timeout: ReturnType<typeof setTimeout> | null;
}

export type SidePanel = 'none' | 'tool' | 'brush' | 'shaper' | 'typewriter' | 'eraser' | 'selector' | 'tools' | 'settings' | 'workspace';

function cell<T>(initial: T) {
  let value = $state<T>(initial);
  return {
    get v(): T { return value; },
    set v(next: T) { value = next; },
  };
}

const modalTick = cell(0);
const modals = new ModalStack(() => { modalTick.v += 1; });
const modalEntries = cell<ModalEntry[]>([]);

function refreshModals(): void {
  modalEntries.v = [...modals.list];
}

export const ui = {
  prefs: cell<Prefs>(loadPrefs()),
  toasts: cell<Toast[]>([]),
  panel: cell<SidePanel>('tool'),
  settingsTool: cell<PenStyle>('brush'),
  settingsPinned: cell(false),
  palette: cell<PaletteState>(loadPalette()),
  slots: cell<PenSlots>(loadSlots()),
  config: cell<EngineConfig | null>(null),
  document: cell<import('../editor/background').DocumentConfig | null>(null),
  /** Change the page format or the document look of the active note. */
  onDocumentChange: null as ((change: (doc: import('../editor/background').DocumentConfig) => void) => void) | null,
  narrow: cell(false),
  now: cell(Date.now()),
  /** The desktop's Developer Mode: shows the developer menu entries. Per window, not kept, as on desktop. */
  developer: cell(false),
  /** Visual debugging: draw bounds, hitboxes and positions on the page. */
  visualDebug: cell(false),

  modals,
  get modalList(): readonly ModalEntry[] {
    void modalTick.v;
    return modalEntries.v;
  },
  openModal(entry: Parameters<ModalStack['open']>[0]): string {
    const id = modals.open(entry);
    refreshModals();
    return id;
  },
  closeModal(id: string): void {
    modals.close(id);
    refreshModals();
  },
  escape(): boolean {
    const handled = modals.escape();
    if (handled) refreshModals();
    return handled;
  },
};

let toastSeq = 0;
const recent = new Map<string, number>();
let themeMedia: MediaQueryList | null = null;
let clock: ReturnType<typeof setInterval> | null = null;

export function initUi(): void {
  if (typeof window === 'undefined' || themeMedia) return;
  // A handle for tests and diagnostics: the shared state, including the
  // engine configuration of the active note (read back from the engine).
  (window as unknown as { __rnoteUi?: typeof ui }).__rnoteUi = ui;
  themeMedia = window.matchMedia('(prefers-color-scheme: dark)');
  themeMedia.addEventListener('change', () => applyTheme());
  applyTheme();
  clock = window.setInterval(() => { ui.now.v = Date.now(); }, 30_000);
}

export function stopUi(): void {
  if (clock) clearInterval(clock);
  clock = null;
}

export function applyTheme(): void {
  if (typeof document === 'undefined') return;
  const root = document.documentElement;
  const pref = ui.prefs.v.theme;
  let dark = pref === 'dark';
  if (pref === 'system' && themeMedia) dark = themeMedia.matches;
  root.dataset['theme'] = dark ? 'dark' : 'light';
  root.classList.toggle('dark', dark);
  root.style.colorScheme = dark ? 'dark' : 'light';
}

export function setPref<K extends keyof Prefs>(key: K, value: Prefs[K]): void {
  ui.prefs.v = { ...ui.prefs.v, [key]: value };
  savePrefs(ui.prefs.v);
  if (key === 'theme') applyTheme();
}

export function setTheme(theme: Prefs['theme']): void {
  setPref('theme', theme);
}

export function setPalette(next: PaletteState): void {
  ui.palette.v = next;
  savePalette(next);
}

export function setSlotWidth(tool: 'brush' | 'shaper' | 'eraser', index: number, width: number): void {
  const list = [...ui.slots.v[tool]];
  list[index] = Math.round(width * 10) / 10;
  ui.slots.v = { ...ui.slots.v, [tool]: list };
  saveSlots(ui.slots.v);
}

export function toast(message: string, kind: 'info' | 'error' = 'info', action?: Toast['action'], sticky = false): void {
  const stamp = Date.now();
  const key = message + kind;
  const last = recent.get(key);
  if (last && stamp - last < 4000 && !sticky && kind !== 'error') return;
  recent.set(key, stamp);
  const old = ui.toasts.v.find((t) => t.message === message);
  if (old?.timeout) clearTimeout(old.timeout);
  const rest = ui.toasts.v.filter((t) => t.message !== message);
  toastSeq += 1;
  const entry: Toast = { id: toastSeq, message, kind, action, sticky: sticky || kind === 'error', timeout: null };
  if (!entry.sticky) entry.timeout = setTimeout(() => dismissToast(entry.id), 6000);
  else if (kind === 'error') entry.timeout = setTimeout(() => dismissToast(entry.id), 20000);
  ui.toasts.v = [...rest, entry].slice(-4);
}

export function dismissToast(id: number): void {
  const found = ui.toasts.v.find((t) => t.id === id);
  if (found?.timeout) clearTimeout(found.timeout);
  ui.toasts.v = ui.toasts.v.filter((t) => t.id !== id);
}

export function toggleSidebar(page: 'workspace' | 'settings'): void {
  const p = ui.prefs.v;
  if (p.sidebar && p.sidebarPage === page) setPref('sidebar', false);
  else {
    ui.prefs.v = { ...p, sidebar: true, sidebarPage: page };
    savePrefs(ui.prefs.v);
  }
}

export function toggleFocusMode(): void {
  const p = ui.prefs.v;
  const on = !p.focusMode;
  ui.prefs.v = { ...p, focusMode: on, sidebar: on ? false : p.sidebar };
  savePrefs(ui.prefs.v);
}

export function activeColor(): Color {
  const p = ui.palette.v;
  return p.active === 'stroke' ? p.stroke : p.fill;
}

export function setActiveColor(color: Color): void {
  const p = ui.palette.v;
  if (p.active === 'stroke') setPalette({ ...p, stroke: cloneColor(color) });
  else setPalette({ ...p, fill: cloneColor(color) });
}

export function setActivePad(which: 'stroke' | 'fill'): void {
  setPalette({ ...ui.palette.v, active: which });
}

export function setPaletteColor(index: number, color: Color): void {
  const colors = ui.palette.v.colors.map((c, i) => (i === index ? { ...c, color: cloneColor(color) } : c));
  setPalette({ ...ui.palette.v, colors });
}

export function openPanel(panel: SidePanel): void {
  ui.panel.v = panel;
}

export function closePanel(): void {
  ui.panel.v = 'none';
}
