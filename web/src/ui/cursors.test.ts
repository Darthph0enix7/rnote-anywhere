import { expect, it } from 'vitest';
import { CURSOR_IDS, cursorValue } from './cursors';
import { CURSOR_CHOICES } from './platform';

it('has an image for every cursor that can be chosen', () => {
  for (const { id } of CURSOR_CHOICES) expect(CURSOR_IDS).toContain(id);
  expect(cursorValue('dot-small')).toMatch(/^url\("data:image\/svg\+xml,.+"\) 16 16, crosshair$/);
  expect(cursorValue('unknown')).toBe('crosshair');
});
