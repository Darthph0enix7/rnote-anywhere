// Page background: colour, pattern and page borders, in document coordinates.
// Geometry follows crates/rnote-engine/src/document/background.rs.

import type { Box, Ctx } from './replay';

export interface Color {
  r: number;
  g: number;
  b: number;
  a: number;
}

export type Pattern = 'none' | 'lines' | 'grid' | 'dots' | 'isometric_grid' | 'isometric_dots';
export type Layout = 'fixed_size' | 'continuous_vertical' | 'semi_infinite' | 'infinite';

export interface DocumentConfig {
  format: {
    width: number;
    height: number;
    dpi: number;
    orientation: 'portrait' | 'landscape';
    border_color: Color;
    show_borders: boolean;
    show_origin_indicator: boolean;
  };
  background: {
    color: Color;
    pattern: Pattern;
    pattern_size: [number, number];
    pattern_color: Color;
    /** Thickness of lines and dots, from 0.25 to 4. Missing means 1. Desktop Rnote ignores it. */
    pattern_width?: number;
  };
  layout: Layout;
}

const DEFAULT_LINE_WIDTH = 0.5;
const DEFAULT_DOT_SIZE = 1.5;
const DEFAULT_HEXAGON_HEIGHT = 2;
/** Patterns finer than this many device pixels would only be a grey haze, and slow to draw. */
const MIN_SPACING_PX = 3;

export function toCss(c: Color): string {
  const byte = (v: number) => Math.round(Math.min(Math.max(v, 0), 1) * 255);
  return `rgba(${byte(c.r)}, ${byte(c.g)}, ${byte(c.b)}, ${c.a})`;
}

/** Multiples of `step` whose mark, reaching `extent` further, can touch the range. */
export function multiples(from: number, to: number, step: number, extent: number): number[] {
  const out: number[] = [];
  for (let k = Math.floor((from - extent) / step); k * step <= to; k++) out.push(k * step);
  return out;
}

export function drawBackground(ctx: Ctx, config: DocumentConfig, area: Box, scale: number): void {
  const { background } = config;
  ctx.fillStyle = toCss(background.color);
  ctx.fillRect(area.x0, area.y0, area.x1 - area.x0, area.y1 - area.y0);
  drawPattern(ctx, background, area, scale);
}

/** The lines between the pages. They keep their size on screen, so like the origin they are drawn over the tiles. */
export function drawBorders(ctx: Ctx, config: DocumentConfig, area: Box, scale: number): void {
  const { format } = config;
  if (!format.show_borders) return;
  ctx.beginPath();
  for (const x of multiples(area.x0, area.x1, format.width, 1)) {
    ctx.moveTo(x, area.y0);
    ctx.lineTo(x, area.y1);
  }
  for (const y of multiples(area.y0, area.y1, format.height, 1)) {
    ctx.moveTo(area.x0, y);
    ctx.lineTo(area.x1, y);
  }
  ctx.strokeStyle = toCss(format.border_color);
  ctx.lineWidth = 2 / scale;
  ctx.setLineDash([]);
  ctx.stroke();
}

function drawPattern(ctx: Ctx, bg: DocumentConfig['background'], area: Box, scale: number): void {
  const [sx, sy] = bg.pattern_size;
  const factor = bg.pattern_width ?? 1;
  const lineWidth = DEFAULT_LINE_WIDTH * factor;
  const dotSize = DEFAULT_DOT_SIZE * factor;
  const hexagonHeight = DEFAULT_HEXAGON_HEIGHT * factor;
  const isometric = bg.pattern === 'isometric_grid' || bg.pattern === 'isometric_dots';
  const width = isometric ? sy * Math.sqrt(3) : sx;
  const finest = bg.pattern === 'lines' || isometric ? sy : Math.min(sx, sy);
  if (bg.pattern === 'none' || finest * scale < MIN_SPACING_PX) return;

  ctx.fillStyle = toCss(bg.pattern_color);
  const h = area.y1 - area.y0;
  const w = area.x1 - area.x0;

  if (bg.pattern === 'lines' || bg.pattern === 'grid') {
    for (const y of multiples(area.y0, area.y1, sy, lineWidth)) {
      ctx.fillRect(area.x0, y, w, lineWidth);
    }
    if (bg.pattern === 'grid') {
      for (const x of multiples(area.x0, area.x1, sx, lineWidth)) {
        ctx.fillRect(x, area.y0, lineWidth, h);
      }
    }
  } else if (bg.pattern === 'dots') {
    ctx.beginPath();
    for (const y of multiples(area.y0, area.y1, sy, dotSize)) {
      for (const x of multiples(area.x0, area.x1, sx, dotSize)) {
        ctx.roundRect(x, y, dotSize, dotSize, dotSize / 3);
      }
    }
    ctx.fill();
  } else if (bg.pattern === 'isometric_dots') {
    ctx.beginPath();
    const hexagon = (x: number, y: number) => {
      const half = (Math.sqrt(3) / 4) * hexagonHeight;
      ctx.moveTo(x + half, y + hexagonHeight);
      ctx.lineTo(x + 2 * half, y + 0.75 * hexagonHeight);
      ctx.lineTo(x + 2 * half, y + 0.25 * hexagonHeight);
      ctx.lineTo(x + half, y);
      ctx.lineTo(x, y + 0.25 * hexagonHeight);
      ctx.lineTo(x, y + 0.75 * hexagonHeight);
      ctx.closePath();
    };
    for (const y of multiples(area.y0, area.y1, sy, sy)) {
      for (const x of multiples(area.x0, area.x1, width, width)) {
        hexagon(x, y);
        hexagon(x + width / 2, y + sy / 2);
      }
    }
    ctx.fill();
  } else {
    const offset = lineWidth / 2;
    ctx.beginPath();
    for (const x of multiples(area.x0, area.x1, width / 2, lineWidth)) {
      ctx.moveTo(x + offset, area.y0);
      ctx.lineTo(x + offset, area.y1);
    }
    for (const y of multiples(area.y0, area.y1, sy, sy)) {
      for (const x of multiples(area.x0, area.x1, width, width)) {
        ctx.moveTo(x + offset, y);
        ctx.lineTo(x + offset + width, y + sy);
        ctx.moveTo(x + offset, y + sy);
        ctx.lineTo(x + offset + width, y);
      }
    }
    ctx.strokeStyle = toCss(bg.pattern_color);
    ctx.lineWidth = lineWidth;
    ctx.lineCap = 'butt';
    ctx.setLineDash([]);
    ctx.stroke();
  }
}

const ORIGIN_SIZE = 17;
const ORIGIN_LINE_WIDTH = 1.5;
const ORIGIN_COLOR = '#26a269';

/** The cross at the origin of the document. It has the same size on screen at every zoom level. */
export function drawOrigin(ctx: Ctx, config: DocumentConfig, scale: number): void {
  if (!config.format.show_origin_indicator) return;
  const r = (ORIGIN_SIZE - ORIGIN_LINE_WIDTH) / 2 / scale;
  ctx.beginPath();
  ctx.moveTo(-r, -r);
  ctx.lineTo(r, r);
  ctx.moveTo(-r, r);
  ctx.lineTo(r, -r);
  ctx.strokeStyle = ORIGIN_COLOR;
  ctx.lineWidth = ORIGIN_LINE_WIDTH / scale;
  ctx.lineCap = 'round';
  ctx.setLineDash([]);
  ctx.stroke();
}
