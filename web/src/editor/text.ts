// Text layout with the fonts of the browser, until the engine has its own.
// Handles attributes of text ranges, wrapping and alignment.

import { toCss, type Color } from './background';
import type { Ctx } from './replay';

interface TextAttributes {
  font_family: string;
  font_size: number;
  font_weight: number;
  font_style: 'regular' | 'italic';
  text_color: Color;
  underline: boolean;
  strikethrough: boolean;
}

export interface TextStroke {
  text: string;
  transform: { affine: number[] };
  text_style: {
    font_family: string;
    font_size: number;
    font_weight: number;
    font_style: 'regular' | 'italic';
    color: Color;
    max_width: number | null;
    alignment: 'start' | 'center' | 'end' | 'fill';
    /** Ranges count UTF-8 bytes. */
    ranged_text_attributes: { range: { start: number; end: number }; attribute: Partial<TextAttributes> }[];
  };
}

export interface Piece {
  text: string;
  style: TextAttributes;
  width: number;
}

interface Line {
  pieces: Piece[];
  /** Ends with a line break or the end of the text, so it is not stretched. */
  last: boolean;
}

export interface TextLayout {
  lines: (Line & { ascent: number; height: number; width: number })[];
  width: number;
  height: number;
}

type Measure = (text: string, style: TextAttributes) => number;

const GENERIC = /^(serif|sans-serif|monospace|cursive)$/;

export function cssFont(style: TextAttributes): string {
  const family = GENERIC.test(style.font_family)
    ? style.font_family
    : `${JSON.stringify(style.font_family)}, serif`;
  const slant = style.font_style === 'italic' ? 'italic ' : '';
  return `${slant}${style.font_weight} ${style.font_size}px ${family}`;
}

/** Split the text where attributes start or end. Later attributes win. */
export function splitStyles({ text, text_style: s }: TextStroke): { text: string; style: TextAttributes }[] {
  const base: TextAttributes = {
    font_family: s.font_family,
    font_size: s.font_size,
    font_weight: s.font_weight,
    font_style: s.font_style,
    text_color: s.color,
    underline: false,
    strikethrough: false,
  };
  const out: { text: string; style: TextAttributes }[] = [];
  const cuts = new Set(s.ranged_text_attributes.flatMap(({ range }) => [range.start, range.end]));
  const encoder = new TextEncoder();
  let bytes = 0;
  let piece = '';
  const push = (end: number) => {
    if (!piece) return;
    const start = end - encoder.encode(piece).length;
    const active = s.ranged_text_attributes.filter(({ range }) => range.start <= start && range.end >= end);
    out.push({ text: piece, style: Object.assign({}, base, ...active.map((a) => a.attribute)) as TextAttributes });
    piece = '';
  };
  for (const char of text) {
    if (cuts.has(bytes)) push(bytes);
    piece += char;
    bytes += encoder.encode(char).length;
  }
  push(bytes);
  return out;
}

/** Break into lines between words, and inside of words that are wider than a line. */
export function breakLines(
  spans: { text: string; style: TextAttributes }[],
  maxWidth: number,
  measure: Measure,
): Line[] {
  const lines: Line[] = [];
  let line: Piece[] = [];
  let word: Piece[] = [];
  const width = (pieces: Piece[]) => pieces.reduce((sum, p) => sum + p.width, 0);
  // Spaces at the end of a line may hang over
  const visible = (pieces: Piece[]) => {
    const end = pieces.at(-1);
    return end ? width(pieces.slice(0, -1)) + measure(end.text.trimEnd(), end.style) : 0;
  };
  const endLine = (last: boolean) => {
    lines.push({ pieces: line, last });
    line = [];
  };
  const endWord = () => {
    if (word.length === 0) return;
    if (line.length > 0 && width(line) + visible(word) > maxWidth) endLine(false);
    if (visible(word) <= maxWidth) {
      line.push(...word);
    } else {
      for (const { text, style } of word) {
        for (const char of text) {
          const piece = { text: char, style, width: measure(char, style) };
          if (line.length > 0 && char.trim() && width(line) + piece.width > maxWidth) endLine(false);
          const end = line.at(-1);
          if (end?.style === style) {
            end.text += char;
            end.width = measure(end.text, style);
          } else {
            line.push(piece);
          }
        }
      }
    }
    word = [];
  };
  for (const { text, style } of spans) {
    for (const part of text.split(/(\n)|(?<=[^\S\n])(?=\S)/)) {
      if (!part) continue;
      if (part === '\n') {
        endWord();
        endLine(true);
        continue;
      }
      word.push({ text: part, style, width: measure(part, style) });
      if (/\s$/.test(part)) endWord();
    }
  }
  endWord();
  endLine(true);
  return lines;
}

export function layoutText(ctx: Ctx, stroke: TextStroke): TextLayout {
  const measure: Measure = (text, style) => {
    ctx.font = cssFont(style);
    return ctx.measureText(text).width;
  };
  const spans = splitStyles(stroke);
  const fallback = splitStyles({ ...stroke, text: 'x', text_style: { ...stroke.text_style, ranged_text_attributes: [] } })[0]!.style;
  const lines = breakLines(spans, stroke.text_style.max_width ?? Infinity, measure).map((line) => {
    let ascent = 0;
    let descent = 0;
    for (const style of line.pieces.length > 0 ? line.pieces.map((p) => p.style) : [fallback]) {
      ctx.font = cssFont(style);
      const metrics = ctx.measureText('x');
      ascent = Math.max(ascent, metrics.fontBoundingBoxAscent);
      descent = Math.max(descent, metrics.fontBoundingBoxDescent);
    }
    const end = line.pieces.at(-1);
    const hanging = end ? end.width - measure(end.text.trimEnd(), end.style) : 0;
    const width = line.pieces.reduce((sum, p) => sum + p.width, 0) - hanging;
    return { ...line, ascent, height: ascent + descent, width };
  });
  return {
    lines,
    width: Math.max(0, ...lines.map((l) => l.width)),
    height: lines.reduce((sum, l) => sum + l.height, 0),
  };
}

export function drawText(ctx: Ctx, stroke: TextStroke): void {
  const m = stroke.transform.affine;
  ctx.save();
  ctx.transform(m[0]!, m[1]!, m[3]!, m[4]!, m[6]!, m[7]!);
  ctx.textBaseline = 'alphabetic';
  const { alignment, max_width } = stroke.text_style;
  const layout = layoutText(ctx, stroke);
  const total = max_width ?? layout.width;
  let y = 0;
  for (const line of layout.lines) {
    const free = Math.max(0, total - line.width);
    let x = alignment === 'center' ? free / 2 : alignment === 'end' ? free : 0;
    const gaps = line.pieces.slice(0, -1).filter((p) => /\s$/.test(p.text)).length;
    const stretch = alignment === 'fill' && !line.last && gaps > 0 ? free / gaps : 0;
    for (const { text, style, width } of line.pieces) {
      ctx.font = cssFont(style);
      ctx.fillStyle = toCss(style.text_color);
      ctx.fillText(text, x, y + line.ascent);
      const thickness = Math.max(style.font_size / 18, 0.5);
      if (style.underline) ctx.fillRect(x, y + line.ascent + style.font_size * 0.1, width, thickness);
      if (style.strikethrough) ctx.fillRect(x, y + line.ascent - style.font_size * 0.28, width, thickness);
      x += width + (/\s$/.test(text) ? stretch : 0);
    }
    y += line.height;
  }
  ctx.restore();
}
