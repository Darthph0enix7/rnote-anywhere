import { describe, expect, it } from 'vitest';
import { PEN_ICON_PATHS, SHAPE_ICON } from './penicons';

describe('desktop icon paths', () => {
  it('has the six pens and every shape builder', () => {
    for (const name of ['pen-brush', 'pen-shaper', 'pen-typewriter', 'pen-eraser', 'pen-selector', 'pen-tools']) {
      expect(PEN_ICON_PATHS[name], name).toBeDefined();
    }
    for (const icon of Object.values(SHAPE_ICON)) {
      expect(PEN_ICON_PATHS[icon], icon).toBeDefined();
    }
    expect(Object.keys(SHAPE_ICON)).toHaveLength(13);
  });
  it('every path is path data that starts with a moveto, never an element id', () => {
    let checked = 0;
    for (const [name, paths] of Object.entries(PEN_ICON_PATHS)) {
      expect(paths.length, name).toBeGreaterThan(0);
      for (const d of paths) {
        expect(d, name).toMatch(/^[Mm]/);
        // The first command is M with two numbers.
        expect(d, name).toMatch(/^[Mm]\s*-?\d/);
        checked += 1;
      }
    }
    expect(checked).toBeGreaterThan(30);
  });
});
