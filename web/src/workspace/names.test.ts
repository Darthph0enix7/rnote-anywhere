import { describe, expect, it } from 'vitest';
import {
  checkName,
  duplicateName,
  naturalCompare,
  sameName,
  sortEntries,
  splitExtension,
  trashName,
  uniqueNoteName,
  withNoteExtension,
} from './tree';

describe('checkName', () => {
  it('accepts ordinary names', () => {
    for (const name of ['note', 'note.rnote', 'My notes', 'Über—Notizen', 'a - 1.rnote', '.hidden', 'a.b.c']) {
      expect(checkName(name)).toBe(name);
    }
  });

  it('refuses empty names and surrounding spaces', () => {
    expect(() => checkName('')).toThrow(/name is required/i);
    expect(() => checkName('   ')).toThrow(/space/i);
    expect(() => checkName(' name')).toThrow(/space/i);
    expect(() => checkName('name ')).toThrow(/space/i);
  });

  it('refuses control characters and separators', () => {
    for (const bad of ['a\u0000b', 'a\nb', 'a\tb', 'a\u007fb', 'a/b', 'a\\b', 'a:b', 'a*b', 'a?b', 'a"b', 'a<b', 'a>b', 'a|b']) {
      expect(() => checkName(bad), JSON.stringify(bad)).toThrow(/can not contain/i);
    }
  });

  it('refuses the dot names and a trailing dot', () => {
    expect(() => checkName('.')).toThrow(/not be used/i);
    expect(() => checkName('..')).toThrow(/not be used/i);
    expect(() => checkName('note.')).toThrow(/end with a dot/i);
  });

  it('refuses names Windows reserves, with any extension', () => {
    for (const bad of ['CON', 'con', 'Con.rnote', 'nul.txt', ' AUX ', 'com1', 'COM9.rnote', 'lpt1']) {
      if (bad.trim() !== bad) {
        expect(() => checkName(bad)).toThrow(/space/i);
        continue;
      }
      expect(() => checkName(bad), bad).toThrow(/Windows reserves/i);
    }
  });

  it('refuses names that are too long', () => {
    expect(() => checkName('a'.repeat(161))).toThrow(/at most 160/i);
    expect(() => checkName('é'.repeat(130))).toThrow(/too long/i);
  });

  it('tags its errors with a code', () => {
    const attempt = (name: string) => {
      try {
        checkName(name);
      } catch (error) {
        return (error as { code?: string }).code;
      }
      return 'ok';
    };
    expect(attempt('')).toBe('invalid-name');
    expect(attempt('con')).toBe('reserved-name');
    expect(attempt('note.')).toBe('invalid-name');
  });

  it('treats names as clashes ignoring case', () => {
    expect(sameName('Note.rnote', 'note.rnote')).toBe(true);
    expect(sameName('note', 'note2')).toBe(false);
  });
});

describe('natural order', () => {
  it('sorts digit runs by value', () => {
    expect(['note 10', 'note 2', 'note 1'].sort(naturalCompare)).toEqual(['note 1', 'note 2', 'note 10']);
    expect(['a10b', 'a2b', 'a2', 'a'].sort(naturalCompare)).toEqual(['a', 'a2', 'a2b', 'a10b']);
  });

  it('ignores case before breaking ties by code point', () => {
    expect(naturalCompare('Apple', 'banana')).toBeLessThan(0);
    expect(naturalCompare('apple', 'Apple')).toBeGreaterThan(0);
  });

  it('puts numbers before text in the same position', () => {
    expect(naturalCompare('2b', 'ab')).toBeLessThan(0);
  });

  it('is a total order', () => {
    const names = ['b', 'A', 'a', '10', '9', 'a10', 'a9', '', 'Z', 'z'];
    const sorted = [...names].sort(naturalCompare);
    for (let i = 1; i < sorted.length; i++) expect(naturalCompare(sorted[i - 1]!, sorted[i]!)).toBeLessThanOrEqual(0);
    expect(sorted.filter((n) => n === 'a' || n === 'A' || n === 'A')).toHaveLength(2);
  });

  it('sorts folders first, then notes, then other files', () => {
    const entries = [
      { kind: 'other' as const, name: 'a.pdf', size: 1, modified: 0 },
      { kind: 'note' as const, name: 'b.rnote', size: 1, modified: 0 },
      { kind: 'folder' as const, name: 'z', size: 0, modified: 0 },
      { kind: 'note' as const, name: 'a10.rnote', size: 1, modified: 0 },
      { kind: 'note' as const, name: 'a2.rnote', size: 1, modified: 0 },
      { kind: 'folder' as const, name: 'a', size: 0, modified: 0 },
    ];
    expect(sortEntries(entries).map((entry) => entry.name)).toEqual(['a', 'z', 'a2.rnote', 'a10.rnote', 'b.rnote', 'a.pdf']);
  });
});

describe('note extensions', () => {
  it('splits and adds extensions', () => {
    expect(splitExtension('note.rnote')).toEqual({ stem: 'note', extension: '.rnote' });
    expect(splitExtension('notes.txt')).toEqual({ stem: 'notes', extension: '.txt' });
    expect(splitExtension('.hidden')).toEqual({ stem: '.hidden', extension: '' });
    expect(withNoteExtension('note')).toBe('note.rnote');
    expect(withNoteExtension('note.rnote')).toBe('note.rnote');
    expect(withNoteExtension('note.RNOTE')).toBe('note.RNOTE');
  });

  it('makes unique note names', () => {
    const taken = new Set(['note.rnote', 'note - 1.rnote']);
    expect(uniqueNoteName((candidate) => taken.has(candidate.toLowerCase()))).toBe('note - 2.rnote');
    expect(uniqueNoteName(() => false, 'ideas')).toBe('ideas.rnote');
    expect(uniqueNoteName((candidate) => candidate === 'ideas.rnote', 'ideas')).toBe('ideas - 1.rnote');
  });

  it('replaces the duplicate suffix on a duplicate', () => {
    const none = () => false;
    expect(duplicateName('note.rnote', none)).toBe('note - 1.rnote');
    expect(duplicateName('note - 1.rnote', none)).toBe('note - 2.rnote');
    expect(duplicateName('note - 1.rnote', (c) => c === 'note - 2.rnote')).toBe('note - 3.rnote');
    expect(duplicateName('folder', none)).toBe('folder - 1');
  });

  it('keeps the trash name when it is free', () => {
    expect(trashName('note.rnote', () => false)).toBe('note.rnote');
    expect(trashName('note.rnote', (c) => c === 'note.rnote')).toBe('note - 1.rnote');
  });
});
