import { expect, it } from 'vitest';
import { renamedTo } from './tree';

it('keeps the extension when only a new name is typed', () => {
  const note = { kind: 'note', name: 'Lab.rnote' } as const;
  expect(renamedTo(note, 'Physics')).toBe('Physics.rnote');
  expect(renamedTo(note, 'Week 1.2')).toBe('Week 1.2.rnote');
  expect(renamedTo(note, 'Physics.rnote')).toBe('Physics.rnote');
  const pdf = { kind: 'other', name: 'Script.pdf' } as const;
  expect(renamedTo(pdf, 'Script v1.2')).toBe('Script v1.2.pdf');
  expect(renamedTo({ kind: 'other', name: 'a.jpeg' }, 'b.jpg')).toBe('b.jpg');
  expect(renamedTo({ kind: 'folder', name: 'Old.1' }, 'New')).toBe('New');
});
