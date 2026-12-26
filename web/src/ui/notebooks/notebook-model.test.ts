import { describe, expect, it } from 'vitest';
import { FG_LUMINANCE_THRESHOLD, bookStyle, bookTextColor, colorToHex, firstTwoLetters, folderPath, hexToColor, hexToRgb, isLightNotebook, isOpenNote, luma, splitForMiddle } from './notebook-model';

describe('notebook book colours', () => {
  it('reads a colour and its luma as the desktop does', () => {
    expect(hexToRgb('#3584e4')).toEqual({ r: 0x35 / 255, g: 0x84 / 255, b: 0xe4 / 255 });
    expect(hexToRgb('#fff')).toEqual({ r: 1, g: 1, b: 1 });
    expect(luma('#ffffff')).toBeCloseTo(1, 5);
    expect(luma('#000000')).toBe(0);
    expect(FG_LUMINANCE_THRESHOLD).toBe(0.7);
  });
  it('turns a colour into the editor Color and back', () => {
    expect(hexToColor('#3584e4')).toEqual({ r: 0x35 / 255, g: 0x84 / 255, b: 0xe4 / 255, a: 1 });
    expect(colorToHex(hexToColor('#e01b24'))).toBe('#e01b24');
    expect(colorToHex(hexToColor('#000000'))).toBe('#000000');
    expect(colorToHex(hexToColor('#ffffff'))).toBe('#ffffff');
  });
  it('chooses light text on a dark notebook and dark text on a light one', () => {
    expect(bookTextColor('#1e1e2e')).toBe('#ffffff');
    expect(bookTextColor('#3584e4')).toBe('#ffffff');
    expect(bookTextColor('#f6d32d')).toBe('#241f31');
    expect(bookTextColor('#ffffff')).toBe('#241f31');
    expect(isLightNotebook('#f6f5f4')).toBe(true);
    expect(isLightNotebook('#241f31')).toBe(false);
  });
  it('draws the book with the gradient, spine and bottom edge of the desktop', () => {
    const style = bookStyle('#e01b24');
    expect(style).toContain('--book-bg: linear-gradient(');
    expect(style).toContain('inset 3px 0 0 0');
    expect(style).toContain('inset 0 -2px 0 0 #f0f3f8');
    expect(style).toContain('inset 0 -3px 0 0 rgb(0 0 0 / 0.2)');
    expect(style).toContain('--book-fg: #ffffff');
    // A light colour gets dark text.
    expect(bookStyle('#f6d32d')).toContain('--book-fg: #241f31');
  });
});

describe('notebook book label and names', () => {
  it('shows the first two letters of the name', () => {
    expect(firstTwoLetters('Mathe 3')).toBe('Ma');
    expect(firstTwoLetters('Übungen')).toBe('Üb');
    expect(firstTwoLetters('С')).toBe('С');
    expect(firstTwoLetters('')).toBe('•');
    expect(firstTwoLetters('😀😀😀')).toBe('😀😀');
  });
  it('splits a name so it can be shortened in the middle without losing letters', () => {
    for (const name of ['lecture - 1.rnote', 'very long note name about mathematics.rnote', 'Documents', 'My long folder name', 'a.b.c', '.hidden', '篇章.rnote']) {
      const { head, tail } = splitForMiddle(name);
      expect(head + tail, name).toBe(name);
    }
    expect(splitForMiddle('lecture.rnote')).toEqual({ head: 'lecture', tail: '.rnote' });
    expect(splitForMiddle('.hidden')).toEqual({ head: '.hidden', tail: '' });
  });
  it('keeps a useful end: the extension and the time-like part before it', () => {
    // The pdf name from the screenshot: the head gives way, the end keeps the
    // date-like tokens and the extension.
    const pdf = splitForMiddle('KGÜ4_Mo_1230_H2_475_XP_30_ST8_Di_1830.pdf');
    expect(pdf.head + pdf.tail).toBe('KGÜ4_Mo_1230_H2_475_XP_30_ST8_Di_1830.pdf');
    expect(pdf.tail.endsWith('.pdf')).toBe(true);
    expect(pdf.tail).toContain('1830.pdf');
    expect(pdf.head.startsWith('KGÜ4_Mo')).toBe(true);
    expect(pdf.tail.length).toBeLessThanOrEqual(18);
    // A long folder name keeps its last part; no extension is invented.
    const folder = splitForMiddle('A folder with a really quite long name');
    expect(folder.head + folder.tail).toBe('A folder with a really quite long name');
    expect(folder.tail).toBe('quite long name');
    // A note keeps .rnote and the last tokens of its name.
    const note = splitForMiddle('a very long lecture about mathematics.rnote');
    expect(note.head + note.tail).toBe('a very long lecture about mathematics.rnote');
    expect(note.tail.endsWith('mathematics.rnote')).toBe(true);
    expect(note.tail.length).toBeLessThanOrEqual(18);
    // A plain name with no separator keeps its last few characters.
    const plain = splitForMiddle('abcdefghijklmnop');
    expect(plain.head + plain.tail).toBe('abcdefghijklmnop');
    expect(plain.tail.length).toBeGreaterThanOrEqual(3);
    // A short name is not split at all.
    expect(splitForMiddle('Ideas')).toEqual({ head: 'Ideas', tail: '' });
  });
  it('shows the folder path relative to the notebook', () => {
    expect(folderPath([])).toBe('./');
    expect(folderPath(['notes', 'Mathe 3'])).toBe('./notes/Mathe 3');
  });
  it('marks the note open in the active tab: same notebook, folder and name', () => {
    const open = { workspace: 'w1', segments: ['notes', 'Mathe 3'], name: 'lecture.rnote' };
    expect(isOpenNote(open, 'w1', ['notes', 'Mathe 3'], 'lecture.rnote')).toBe(true);
    expect(isOpenNote(open, 'w1', ['notes'], 'lecture.rnote')).toBe(false);
    expect(isOpenNote(open, 'w2', ['notes', 'Mathe 3'], 'lecture.rnote')).toBe(false);
    expect(isOpenNote(open, 'w1', ['notes', 'Mathe 3'], 'other.rnote')).toBe(false);
    expect(isOpenNote({ workspace: 'w1', segments: [], name: 'a.rnote' }, 'w1', [], 'a.rnote')).toBe(true);
    expect(isOpenNote(null, 'w1', [], 'a.rnote')).toBe(false);
    expect(isOpenNote(open, null, ['notes', 'Mathe 3'], 'lecture.rnote')).toBe(false);
  });
});
