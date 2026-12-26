// Small pure helpers for the notebook browser: colours of a notebook book,
// the two letters shown on it, and the split of a name for shortening.

/** The luminance threshold of the desktop: rnote-compose/src/color.rs FG_LUMINANCE_THRESHOLD. */
export const FG_LUMINANCE_THRESHOLD = 0.7;

export interface Rgb { r: number; g: number; b: number; }

export function hexToRgb(hex: string): Rgb {
  const m = /^#?([0-9a-f]{6}|[0-9a-f]{3})$/i.exec(hex.trim());
  if (!m) return { r: 0x35 / 255, g: 0x84 / 255, b: 0xe4 / 255 };
  let s = m[1]!;
  if (s.length === 3) s = s[0]! + s[0]! + s[1]! + s[1]! + s[2]! + s[2]!;
  const n = parseInt(s, 16);
  return { r: ((n >> 16) & 255) / 255, g: ((n >> 8) & 255) / 255, b: (n & 255) / 255 };
}

/** A `#rrggbb` colour as the editor's Color (0 to 1 per channel, no alpha). */
export function hexToColor(hex: string): { r: number; g: number; b: number; a: number } {
  return { ...hexToRgb(hex), a: 1 };
}

/** A Color back to `#rrggbb`, the way notebooks store their colour. */
export function colorToHex(color: { r: number; g: number; b: number }): string {
  const h = (v: number) => Math.max(0, Math.min(255, Math.round(v * 255))).toString(16).padStart(2, '0');
  return '#' + h(color.r) + h(color.g) + h(color.b);
}

/** Luma as the desktop computes it: 0.2126 r + 0.7152 g + 0.0722 b. */
export function luma(hex: string): number {
  const { r, g, b } = hexToRgb(hex);
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

/** True when the notebook colour is light enough for dark text (desktop: luma >= 0.7). */
export function isLightNotebook(hex: string): boolean {
  return luma(hex) >= FG_LUMINANCE_THRESHOLD;
}

/** The text colour on a book: light on dark colours, dark on light ones (libadwaita light_1 / dark_5). */
export const LIGHT_FG = '#ffffff';
export const DARK_FG = '#241f31';
export function bookTextColor(hex: string): string {
  return isLightNotebook(hex) ? DARK_FG : LIGHT_FG;
}

function rgbCss({ r, g, b }: Rgb, alpha = 1): string {
  const R = Math.round(r * 255), G = Math.round(g * 255), B = Math.round(b * 255);
  return alpha >= 1 ? `rgb(${R} ${G} ${B})` : `rgb(${R} ${G} ${B} / ${alpha})`;
}
function mix(c: Rgb, other: Rgb, f: number): Rgb {
  return { r: c.r + (other.r - c.r) * f, g: c.g + (other.g - c.g) * f, b: c.b + (other.b - c.b) * f };
}
function shade(c: Rgb, f: number): Rgb {
  // GTK shade(): multiply the HSL lightness by f, keeping hue and saturation.
  const max = Math.max(c.r, c.g, c.b), min = Math.min(c.r, c.g, c.b);
  const l = (max + min) / 2;
  const d = max - min;
  if (d === 0) return { r: l * f, g: l * f, b: l * f };
  const s = d / (1 - Math.abs(2 * l - 1));
  let h = 0;
  if (max === c.r) h = ((c.g - c.b) / d) % 6;
  else if (max === c.g) h = (c.b - c.r) / d + 2;
  else h = (c.r - c.g) / d + 4;
  h = ((h * 60) + 360) % 360;
  const nl = Math.max(0, Math.min(1, l * f));
  const C = (1 - Math.abs(2 * nl - 1)) * s;
  const X = C * (1 - Math.abs(((h / 60) % 2) - 1));
  const m = nl - C / 2;
  const seg = Math.floor(h / 60) % 6;
  const [r1, g1, b1] = seg === 0 ? [C, X, 0] : seg === 1 ? [X, C, 0] : seg === 2 ? [0, C, X]
    : seg === 3 ? [0, X, C] : seg === 4 ? [X, 0, C] : [C, 0, X];
  return { r: r1 + m, g: g1 + m, b: b1 + m };
}

/**
 * The book face of the desktop (crates/rnote-ui/data/ui/style.css .workspacerow):
 * a gradient from a lighter top to the plain colour, a darker spine at the left,
 * a light bottom edge and a dark line under it, and the whole row at 75% opacity.
 */
export function bookStyle(hex: string): string {
  const c = hexToRgb(hex);
  const white = { r: 1, g: 1, b: 1 };
  const top = mix(c, white, 0.15);
  const mid = mix(c, white, 0.1);
  const low = mix(c, white, 0.05);
  const spine = shade(c, 0.8);
  const bg = [
    `linear-gradient(${rgbCss(top)} 0%, ${rgbCss(mid)} 50%, ${rgbCss(low, 0.6)} 75%, ${rgbCss(c, 0)} 100%)`,
    `linear-gradient(${rgbCss(mix(c, white, 0.2))}, ${rgbCss(c)})`,
  ].join(', ');
  const shadow = [
    'inset 0 0.5px 0 0 rgb(255 255 255 / 0.2)',
    `inset 3px 0 0 0 ${rgbCss(spine)}`,
    'inset 0 -2px 0 0 #f0f3f8',
    `inset 0 -1px 0 0 ${rgbCss(c)}`,
    `inset 1px 0 0 0 ${rgbCss(spine)}`,
    'inset 0 -3px 0 0 rgb(0 0 0 / 0.2)',
  ].join(', ');
  return `--book-bg: ${bg}; --book-shadow: ${shadow}; --book-fg: ${bookTextColor(hex)};`;
}

/** The first two letters (graphemes) of a name, as the desktop shows on a book. */
export function firstTwoLetters(name: string): string {
  const text = name.trim();
  if (!text) return '•';
  const Seg = (Intl as unknown as { Segmenter?: new (l?: string, o?: { granularity: string }) => { segment: (s: string) => Iterable<{ segment: string }> } }).Segmenter;
  if (Seg) {
    const out: string[] = [];
    for (const { segment } of new Seg(undefined, { granularity: 'grapheme' }).segment(text)) {
      out.push(segment);
      if (out.length === 2) break;
    }
    return out.join('') || '•';
  }
  return Array.from(text).slice(0, 2).join('') || '•';
}

/**
 * Splits a name so it can be shortened in the middle. The head keeps the start
 * of the name and gives way first; the tail keeps a useful end and stays whole:
 * for a name with an extension, the extension and the time-like part just
 * before it ("… 30_ST8_Di_1830.pdf"), otherwise the last part after an
 * underscore, dash or space. The two together are the name minus the middle
 * that the ellipsis stands for: head + tail is always a prefix and a suffix of
 * the name, and nothing is added.
 */
export function splitForMiddle(name: string): { head: string; tail: string } {
  const chars = Array.from(name);
  if (chars.length <= 8) return { head: name, tail: '' };
  const dot = name.lastIndexOf('.');
  const hasExt = dot > 0 && dot < name.length - 1 && dot > name.lastIndexOf('/');
  const stem = hasExt ? name.slice(0, dot) : name;
  const ext = hasExt ? name.slice(dot) : '';
  const tailMax = Math.max(4, Math.min(24, Math.floor(chars.length / 2)));
  const tailStemMax = tailMax - ext.length;
  let tailStem = '';
  if (hasExt) {
    // A file: the extension and the tokens before it up to the limit, on a
    // token start; a short name keeps its whole stem as the head.
    const tokens = stem.split(/(?<=[_\-\s.])/);
    for (let i = tokens.length - 1; i >= 0; i -= 1) {
      const candidate = tokens[i]! + tailStem;
      if (candidate.length > tailStemMax || candidate.trim().length === 0) break;
      tailStem = candidate;
    }
    // The head must keep at least half of the stem where possible.
    if (Array.from(stem).length - Array.from(tailStem).length < 3) {
      const keep = Math.min(6, Array.from(stem).length);
      tailStem = Array.from(stem).slice(-keep).join('');
    }
  } else {
    // A folder or a plain name: the last tokens that make a useful end.
    const tokens = stem.split(/(?<=[_\-\s.])/);
    const want = tailStemMax;
    for (let i = tokens.length - 1; i >= 0 && tailStem.length < want && i > 0; i -= 1) {
      const candidate = tokens[i]!.trim();
      if (tailStem.length + candidate.length + 1 > want) break;
      tailStem = tailStem ? tokens[i]! + tailStem : candidate;
    }
    if (tailStem.length === 0) {
      tailStem = Array.from(stem).slice(-Math.max(3, Math.min(6, Math.floor(Array.from(stem).length / 3)))).join('');
    }
  }
  const tail = tailStem + ext;
  const head = name.slice(0, name.length - tail.length);
  return { head, tail };
}

export interface OpenNoteRef { workspace: string; segments: string[]; name: string }

/** True when `name` in this folder is the note open in the active tab. */
export function isOpenNote(open: OpenNoteRef | null | undefined, workspace: string | null, segments: string[], name: string): boolean {
  if (!open || workspace === null) return false;
  if (open.workspace !== workspace || open.name !== name) return false;
  return open.segments.length === segments.length && open.segments.every((s, i) => s === segments[i]);
}

/**
 * The directory shown in small text under the notebook name. The desktop
 * shows `./` at the root and a path per folder; here the path is relative to
 * the notebook and shortened at the start by CSS ('… /a /b').
 */
export function folderPath(segments: string[]): string {
  return segments.length === 0 ? './' : './' + segments.join('/');
}


