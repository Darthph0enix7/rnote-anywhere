import { describe, expect, it } from 'vitest';
import { difference, isTextKey, textKey } from './textinput';

const press = (key: string, held: object = {}) => ({
  key, shiftKey: false, ctrlKey: false, metaKey: false, altKey: false, ...held,
});

describe('typed text', () => {
  it('passes on added and removed characters', () => {
    expect(difference('.', '.a')).toEqual({ remove: 0, insert: 'a' });
    expect(difference('.ab', '.a')).toEqual({ remove: 1, insert: '' });
    expect(difference('.', '')).toEqual({ remove: 1, insert: '' });
  });

  it('replaces a word that is corrected or still being composed', () => {
    expect(difference('.teh', '.the ')).toEqual({ remove: 2, insert: 'he ' });
    expect(difference('.ni', '.你')).toEqual({ remove: 2, insert: '你' });
  });

  it('counts what looks like one character as one', () => {
    expect(difference('.👩‍👩‍👧', '.')).toEqual({ remove: 1, insert: '' });
    expect(difference('.e', '.e\u0301')).toEqual({ remove: 1, insert: 'e\u0301' });
  });
});

describe('keys', () => {
  it('tells text from shortcuts, also with AltGr', () => {
    expect(isTextKey(press('a'))).toBe(true);
    expect(isTextKey(press('🙂'))).toBe(true);
    expect(isTextKey(press('@', { ctrlKey: true, altKey: true }))).toBe(true);
    expect(isTextKey(press('@', { altKey: true }))).toBe(true);
    expect(isTextKey(press('c', { metaKey: true }))).toBe(false);
    expect(isTextKey(press('Enter'))).toBe(false);
  });

  it('uses the keys Mac users expect', () => {
    expect(textKey(press('ArrowLeft', { metaKey: true, shiftKey: true }), true)).toEqual({ key: 'Home', bits: 1 });
    expect(textKey(press('ArrowDown', { metaKey: true }), true)).toEqual({ key: 'End', bits: 2 });
    expect(textKey(press('Backspace', { altKey: true }), true)).toEqual({ key: 'Backspace', bits: 2 });
    expect(textKey(press('ArrowLeft', { ctrlKey: true }), false)).toEqual({ key: 'ArrowLeft', bits: 2 });
  });
});
