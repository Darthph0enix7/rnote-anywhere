import { describe, expect, it } from 'vitest';
import { PALETTE_DEFAULTS, colorName, sameColor, toRgba, solidHex, parseHex, alphaPercent, alpha255, toHex } from './palette';

describe('the colour palette', () => {
  it('has the nine colours of desktop Rnote', () => {
    expect(PALETTE_DEFAULTS).toHaveLength(9);
    expect(PALETTE_DEFAULTS.map((c) => c.name)).toEqual(['Black', 'White', 'Transparent', 'Blue', 'Dark blue', 'Green', 'Yellow', 'Orange', 'Red']);
    expect(PALETTE_DEFAULTS[2]!.color.a).toBe(0);
  });
  it('names colours in plain words', () => {
    expect(colorName({ r: 0, g: 0, b: 0, a: 1 })).toBe('Black');
    expect(colorName({ r: 1, g: 1, b: 1, a: 1 })).toBe('White');
    expect(colorName({ r: 0, g: 0, b: 0, a: 0 })).toBe('Transparent');
    expect(colorName({ r: 0.2078, g: 0.5216, b: 0.8941, a: 1 })).toBe('Blue');
    expect(colorName({ r: 1, g: 0, b: 0, a: 0.5 })).toContain('50% opaque');
  });
  it('compares colours within one step of alpha', () => {
    expect(sameColor({ r: 0, g: 0, b: 0, a: 1 }, { r: 0, g: 0, b: 0, a: 1 })).toBe(true);
    expect(sameColor({ r: 0, g: 0, b: 0, a: 1 }, { r: 0, g: 0, b: 0.1, a: 1 })).toBe(false);
    expect(sameColor(null, null)).toBe(true);
  });
  it('round-trips hex colours', () => {
    expect(parseHex(solidHex({ r: 0.5, g: 0.25, b: 0.75, a: 1 }))).not.toBeNull();
    expect(toHex({ r: 1, g: 1, b: 1, a: 1 })).toBe('#ffffff');
    expect(toRgba({ r: 1, g: 0, b: 0, a: 1 })).toEqual({ r: 255, g: 0, b: 0, a: 255 });
  });
  it('converts alpha both ways', () => {
    expect(alpha255(100)).toBe(255);
    expect(alpha255(0)).toBe(0);
    expect(alphaPercent({ r: 0, g: 0, b: 0, a: 0.5 })).toBe(50);
  });
});
