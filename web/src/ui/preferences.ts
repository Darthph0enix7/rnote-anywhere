// Interface preferences kept in the browser, not in the note.

const LEFT_HANDED_KEY = 'rnote.leftHanded';

export function readLeftHanded(): boolean {
  try {
    return localStorage.getItem(LEFT_HANDED_KEY) === '1';
  } catch {
    return false;
  }
}

export function storeLeftHanded(value: boolean): void {
  try {
    localStorage.setItem(LEFT_HANDED_KEY, value ? '1' : '0');
  } catch {
    // Private browsing may refuse storage; the switch still works this session.
  }
}
