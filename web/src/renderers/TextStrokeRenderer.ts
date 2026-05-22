// TextStroke renderer: draws rich text with Canvas2D.

import type { TextAlignment, FontStyle } from '@/types/rnote';

export interface TextStrokeData {
  text: string;
  transform: {
    affine: [number, number, number, number, number, number, number, number, number];
  };
  text_style: {
    font_family: string;
    font_size: number;
    font_weight: number;
    font_style: FontStyle;
    color: { r: number; g: number; b: number; a: number };
    max_width?: number;
    alignment: TextAlignment;
    ranged_text_attributes?: Array<{
      start: number;
      end: number;
      attribute: TextAttribute;
    }>;
  };
}

interface TextAttribute {
  FontFamily?: string;
  FontSize?: number;
  FontWeight?: number;
  Style?: string;
  TextColor?: { r: number; g: number; b: number; a: number };
  Underline?: boolean;
  Strikethrough?: boolean;
}

function colorToRgba(c: { r: number; g: number; b: number; a: number }): string {
  return `rgba(${Math.round(c.r * 255)},${Math.round(c.g * 255)},${Math.round(c.b * 255)},${c.a})`;
}

export function renderTextStroke(
  ctx: CanvasRenderingContext2D,
  data: TextStrokeData,
) {
  if (!data.text || !data.text_style) return;

  const ts = data.text_style;
  const transform = data.transform;

  ctx.save();

  // Apply transform (position + optional rotation/scale)
  const a = transform.affine;
  ctx.transform(a[0], a[3], a[1], a[4], a[6], a[7]);

  // Build font string
  const fontStyle = ts.font_style === 'italic' ? 'italic' : 'normal';
  const fontSize = ts.font_size;
  const fontFamily = ts.font_family || 'serif';
  ctx.font = `${fontStyle} ${ts.font_weight} ${fontSize}px ${fontFamily}`;

  // Text color
  ctx.fillStyle = colorToRgba(ts.color);

  // Alignment
  const alignmentMap: Record<TextAlignment, CanvasTextAlign> = {
    start: 'left',
    center: 'center',
    end: 'right',
    fill: 'left',
  };
  ctx.textAlign = alignmentMap[ts.alignment] || 'left';
  ctx.textBaseline = 'top';

  // Draw base text (with wrapping if max_width is set)
  const maxWidth = ts.max_width ?? undefined;
  if (maxWidth && maxWidth > 0) {
    // Simple word wrap
    const lines = wrapText(ctx, data.text, maxWidth);
    const lineHeight = fontSize * 1.2;

    for (let i = 0; i < lines.length; i++) {
      let x = 0;
      if (ts.alignment === 'center') x = maxWidth / 2;
      else if (ts.alignment === 'end') x = maxWidth;

      ctx.fillText(lines[i], x, i * lineHeight);

      // Draw underlines/strikethroughs if any
      drawTextDecorations(ctx, data.text, i, lines[i], ts, fontSize, lineHeight, x);
    }
  } else {
    ctx.fillText(data.text, 0, 0);
    drawTextDecorations(ctx, data.text, 0, data.text, ts, fontSize, fontSize * 1.2, 0);
  }

  ctx.restore();
}

function wrapText(
  ctx: CanvasRenderingContext2D,
  text: string,
  maxWidth: number,
): string[] {
  const words = text.split(/\s/);
  const lines: string[] = [];
  let currentLine = '';

  for (const word of words) {
    const testLine = currentLine ? `${currentLine} ${word}` : word;
    const metrics = ctx.measureText(testLine);

    if (metrics.width > maxWidth && currentLine) {
      lines.push(currentLine);
      currentLine = word;
    } else {
      currentLine = testLine;
    }
  }

  if (currentLine) lines.push(currentLine);
  return lines.length > 0 ? lines : [text];
}

function drawTextDecorations(
  ctx: CanvasRenderingContext2D,
  fullText: string,
  lineIndex: number,
  lineText: string,
  ts: TextStrokeData['text_style'],
  fontSize: number,
  lineHeight: number,
  alignX: number,
) {
  if (!ts.ranged_text_attributes || ts.ranged_text_attributes.length === 0) return;

  const y = lineIndex * lineHeight;

  for (const ranged of ts.ranged_text_attributes) {
    const attr = ranged.attribute;
    if (!attr.Underline && !attr.Strikethrough) continue;

    // Compute position within the full text, then map to this line
    // This is approximate — precise character positioning requires glyph metrics
    const prefix = fullText.slice(0, ranged.start);
    const decorated = fullText.slice(ranged.start, ranged.end);

    // Skip if not on this line
    if (!lineText.includes(decorated)) continue;

    const prefixMetrics = ctx.measureText(prefix);
    const decoratedMetrics = ctx.measureText(decorated);

    const x = alignX + prefixMetrics.width; // approximate

    ctx.save();
    ctx.strokeStyle = ctx.fillStyle;
    ctx.lineWidth = Math.max(1, fontSize * 0.05);

    if (attr.Underline) {
      const underlineY = y + fontSize * 0.9;
      ctx.beginPath();
      ctx.moveTo(x, underlineY);
      ctx.lineTo(x + decoratedMetrics.width, underlineY);
      ctx.stroke();
    }

    if (attr.Strikethrough) {
      const stY = y + fontSize * 0.5;
      ctx.beginPath();
      ctx.moveTo(x, stY);
      ctx.lineTo(x + decoratedMetrics.width, stY);
      ctx.stroke();
    }

    ctx.restore();
  }
}
