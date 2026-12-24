// What this browser window remembers between visits: interface preferences,
// the colour palette, the pen settings, the open tabs and the draft of a
// document that is not saved in the workspace yet.
//
// Everything is kept under separate keys from the storage layer's own
// bookkeeping, and the open tabs carry the id of the window that owns them,
// so two windows can be open at once.

export const KEYS = {
  prefs: 'rnote.prefs',
  palette: 'rnote.palette',
  pens: 'rnote.pens',
  slots: 'rnote.slots',
  tabs: 'rnote.tabs',
  draft: 'rnote.draft.',
  draftIndex: 'rnote.drafts',
  window: 'rnote.window.',
} as const;

export const WINDOW_ID: string = makeWindowId();

function makeWindowId(): string {
  try {
    const found = sessionStorage.getItem('rnote.window');
    if (found) return found;
    const made = Math.random().toString(36).slice(2, 10) + Date.now().toString(36).slice(-4);
    sessionStorage.setItem('rnote.window', made);
    return made;
  } catch {
    return 'w' + Math.random().toString(36).slice(2, 10);
  }
}

export function readJson<T>(key: string): T | null {
  try {
    const raw = localStorage.getItem(key);
    if (raw === null || raw === '') return null;
    return JSON.parse(raw) as T;
  } catch {
    return null;
  }
}

export function writeJson(key: string, value: unknown): boolean {
  try {
    localStorage.setItem(key, JSON.stringify(value));
    return true;
  } catch {
    return false;
  }
}

export function removeKey(key: string): void {
  try {
    localStorage.removeItem(key);
  } catch {
    // Private browsing may refuse storage; nothing to do.
  }
}

export function readText(key: string): string | null {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
}

export function writeText(key: string, value: string): boolean {
  try {
    localStorage.setItem(key, value);
    return true;
  } catch {
    return false;
  }
}

/** Checks that a stored value still has the shape of `shape`; returns null otherwise. */
export function sameShape(shape: object, value: unknown): boolean {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return false;
  const a = shape as Record<string, unknown>;
  const b = value as Record<string, unknown>;
  for (const key of Object.keys(a)) {
    const sample = a[key];
    const got = b[key];
    if (sample === null || typeof sample === 'object') continue;
    if (typeof got !== typeof sample) return false;
    if (typeof sample === 'number' && !Number.isFinite(got as number)) return false;
  }
  return true;
}
