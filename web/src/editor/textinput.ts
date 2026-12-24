// Receives typed text through an invisible text field.
//
// Only a real text field gets on-screen keyboards, input methods, dead keys and autocorrection.
// The field is not the text itself: every change of its content is passed on as removed and added
// characters.

export interface TextTarget {
  /** Remove characters before the cursor, then insert text there. */
  editText(remove: number, insert: string): void;
  /** Keys that are not text. Returns whether the key was used. */
  keyDown(e: KeyboardEvent): boolean;
}

interface KeyLike {
  key: string;
  shiftKey: boolean;
  ctrlKey: boolean;
  metaKey: boolean;
  altKey: boolean;
}

export const IS_MAC = /Mac|iPhone|iPad/.test(globalThis.navigator?.userAgent ?? '');

/** Always in the field, because deleting is only reported if there is something to delete. */
const FILLER = '\u200b';
/** The field is emptied when it gets longer than this, outside of a composition. */
const MAX_LENGTH = 400;

/** 1 for shift, 2 for ctrl or command, 4 for alt. */
export function modifierBits(e: Omit<KeyLike, 'key'>): number {
  return (e.shiftKey ? 1 : 0) | (e.ctrlKey || e.metaKey ? 2 : 0) | (e.altKey ? 4 : 0);
}

/** Whether the key press produces text. AltGr counts as ctrl and alt on Windows. */
export function isTextKey(e: KeyLike): boolean {
  if ([...e.key].length !== 1) return false;
  return !(e.ctrlKey || e.metaKey) || (e.ctrlKey && e.altKey);
}

/** The key and modifiers the engine expects for editing text. Macs use other keys for some. */
export function textKey(e: KeyLike, mac: boolean): { key: string; bits: number } {
  const bits = modifierBits(e);
  const shift = bits & 1;
  if (!mac) return { key: e.key, bits };
  if (e.metaKey) {
    if (e.key === 'ArrowLeft') return { key: 'Home', bits: shift };
    if (e.key === 'ArrowRight') return { key: 'End', bits: shift };
    if (e.key === 'ArrowUp') return { key: 'Home', bits: shift | 2 };
    if (e.key === 'ArrowDown') return { key: 'End', bits: shift | 2 };
  }
  // Alt works on whole words, as ctrl does elsewhere
  if (e.altKey && /^(ArrowLeft|ArrowRight|Backspace|Delete)$/.test(e.key)) {
    return { key: e.key, bits: shift | 2 };
  }
  return { key: e.key, bits };
}

function graphemes(text: string): string[] {
  if (typeof Intl.Segmenter !== 'function') return [...text];
  return Array.from(new Intl.Segmenter(undefined, { granularity: 'grapheme' }).segment(text), (s) => s.segment);
}

/** What was removed at the end of the old text and added to get the new one. */
export function difference(before: string, after: string): { remove: number; insert: string } {
  const [a, b] = [graphemes(before), graphemes(after)];
  let same = 0;
  while (same < a.length && same < b.length && a[same] === b[same]) same++;
  return { remove: a.length - same, insert: b.slice(same).join('') };
}

export class TextInput {
  readonly element = document.createElement('textarea');
  private content = FILLER;
  private composing = false;

  constructor(host: HTMLElement, target: TextTarget) {
    const el = this.element;
    el.dataset['canvasText'] = '';
    el.setAttribute('aria-label', 'Text on the page');
    el.autocomplete = 'off';
    el.spellcheck = false;
    el.tabIndex = -1;
    Object.assign(el.style, {
      position: 'absolute',
      left: '0',
      top: '0',
      width: '1px',
      height: '20px',
      padding: '0',
      border: '0',
      opacity: '0',
      resize: 'none',
      overflow: 'hidden',
      whiteSpace: 'pre',
      pointerEvents: 'none',
      // Smaller text makes iOS zoom in
      fontSize: '16px',
    });
    host.append(el);

    el.addEventListener('keydown', (e) => {
      if (e.isComposing || e.keyCode === 229 || isTextKey(e)) return;
      if (!target.keyDown(e)) return;
      e.preventDefault();
      e.stopPropagation();
    });
    el.addEventListener('compositionstart', () => (this.composing = true));
    el.addEventListener('compositionend', () => {
      this.composing = false;
      this.read(target);
    });
    el.addEventListener('input', () => this.read(target));
  }

  get focused(): boolean {
    return document.activeElement === this.element;
  }

  /** Take the focus, but not from a field the user is typing in. */
  focus(): void {
    const active = document.activeElement;
    if (this.focused || active instanceof HTMLInputElement || active instanceof HTMLTextAreaElement) return;
    this.reset();
    this.element.focus({ preventScroll: true });
  }

  blur(): void {
    if (this.focused) this.element.blur();
    this.reset();
  }

  /** Forget the typed text, because the cursor moved. */
  reset(): void {
    if (this.composing) return;
    this.content = FILLER;
    this.element.value = FILLER;
    this.element.setSelectionRange(FILLER.length, FILLER.length);
  }

  /** Suggestions of input methods and the visible part of the page follow the field. */
  moveTo(x: number, y: number, height: number): void {
    Object.assign(this.element.style, { left: `${x}px`, top: `${y}px`, height: `${Math.max(1, height)}px` });
  }

  private read(target: TextTarget): void {
    const value = this.element.value;
    const { remove, insert } = difference(this.content, value);
    this.content = value;
    if (remove > 0 || insert) target.editText(remove, insert);
    if (!value.startsWith(FILLER) || value.length > MAX_LENGTH) this.reset();
  }
}
