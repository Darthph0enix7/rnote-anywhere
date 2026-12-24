import { describe, expect, it } from 'vitest';
import { clampNumber, parseNumber, roundTo, formatNumber, SHAPE_GROUPS, ALL_SHAPES, LINE_STYLES, ROUGH_FILLS, TEXT_ALIGNMENTS, SELECTOR_STYLES, TOOL_STYLES } from './pens';

describe('number helpers', () => {
  it('parses typed numbers and rejects words', () => {
    expect(parseNumber('12.5')).toBe(12.5);
    expect(parseNumber('12,5')).toBe(12.5);
    expect(parseNumber(' 3 ')).toBe(3);
    expect(parseNumber('abc')).toBeNull();
    expect(parseNumber('')).toBeNull();
    expect(parseNumber('-')).toBeNull();
  });
  it('clamps to the allowed range', () => {
    expect(clampNumber(0, 0.1, 500)).toBe(0.1);
    expect(clampNumber(1000, 0.1, 500)).toBe(500);
    expect(clampNumber(NaN, 1, 5)).toBe(1);
  });
  it('rounds and formats to one decimal', () => {
    expect(roundTo(2.345, 1)).toBe(2.3);
    expect(formatNumber(6, 1)).toBe('6');
    expect(formatNumber(2.4, 1)).toBe('2.4');
  });
});
describe('the shape builders', () => {
  it('have all 13 shapes in the desktop groups', () => {
    expect(ALL_SHAPES).toHaveLength(13);
    expect(SHAPE_GROUPS.map((g) => g.title)).toEqual(['Miscellaneous', 'Coordinate Systems', 'Ellipses', 'Curves & Paths']);
    expect(ALL_SHAPES.map((s) => s.label)).toContain('Ellipse with foci');
  });
  it('lists every line style and fill style', () => {
    expect(LINE_STYLES).toHaveLength(5);
    expect(ROUGH_FILLS).toHaveLength(7);
    expect(TEXT_ALIGNMENTS.map((a) => a.id)).toEqual(['start', 'center', 'end', 'fill']);
    expect(SELECTOR_STYLES).toHaveLength(4);
    expect(TOOL_STYLES).toHaveLength(4);
  });
});
