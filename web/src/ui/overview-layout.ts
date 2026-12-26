// The card sizes and columns of the tab overview, after the desktop's
// AdwTabOverview, whose grid (AdwTabGrid) shows large page thumbnails in the
// middle of the window, in at most four columns, and scrolls when there are
// more pages than fit.
//
// The rule measured on the desktop window 1270 pt wide: with two notes the
// cards are 400 pt wide and 317 pt high, 17 pt apart. That is the same
// geometry libadwaita gives AdwTabPage: a thumbnail of the window size
// limited to a fourth of the overview's width and a third of its height.
// Here the pictures get smaller when more notes are open, so that all rows
// fit the window whenever they can: one row with one or two notes, two
// columns for three or four, three for five to nine, four for more, and two
// columns on a phone. Only when even the smallest sensible picture does not
// fit does the grid scroll.

/** The card of the desktop screenshot: 400 x 317 pt, 17 pt apart. */
export const CARD_W = 400;
export const CARD_H = 317;
export const CARD_ASPECT = CARD_H / CARD_W;
/** The header row of the overview, as tall as the window header (--header-height). */
export const HEADER_H = 47;
/** Below the last row, room for the floating New Tab button. */
export const BOTTOM = 84;
/** Space above the first row and at both sides. */
export const PAD_TOP = 24;
export const PAD_SIDE = 40;
/** On a phone: two columns, smaller cards. */
export const NARROW_W = 600;
export const NARROW_SIDE = 20;
export const NARROW_PAD_TOP = 16;
/** Between the picture and its title, and the height of the title line. */
export const TITLE_GAP = 8;
export const TITLE_H = 24;
/** Space between rows and between columns (the desktop screenshot: 17 pt apart). */
export const ROW_GAP = 14;
export const COL_GAP = 17;
/** The grid box is padded by this much on each side (the active card scales in from the page). */
export const FLIP_PAD = 14;
/** The smallest picture worth showing; below it the grid scrolls. */
export const MIN_W = 150;
/** The window header row (web/src/app.css --header-height): the overview header has its height. */
export const WINDOW_HEADER = 47;

/** The height of the title line under a picture: a line of text that grows with the card. */
export function titleHeight(cardW: number, narrow = false): number {
  return clamp(Math.round(cardW * (narrow ? 0.13 : 0.11)), 18, TITLE_H);
}

/** A picture of a note for its card, and the size of the page area it was taken from (CSS px). */
export interface OverviewThumb {
  canvas: HTMLCanvasElement;
  w: number;
  h: number;
  /** Used to hand a new picture to the card when a kept one is redrawn. */
  version?: number;
}

export interface OverviewLayout {
  /** Width and height of a picture (the thumbnail of a card), in CSS px. */
  cardW: number;
  cardH: number;
  cols: number;
  rows: number;
}

const clamp = (v: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, v));

/** Columns for a number of notes: one note takes the whole row, two to four two columns, then three, up to four; a phone always has two. */
export function overviewColumns(width: number, count: number): number {
  if (width < NARROW_W) return 2;
  if (count <= 1) return 1;
  if (count <= 4) return 2;
  if (count <= 9) return 3;
  return 4;
}

/**
 * The picture size and columns for a window size and a number of notes.
 */
export function overviewLayout(width: number, height: number, count: number): OverviewLayout {
  const narrow = width < NARROW_W;
  const padTop = narrow ? NARROW_PAD_TOP : PAD_TOP;
  const side = narrow ? NARROW_SIDE : PAD_SIDE;
  const cols = overviewColumns(width, count);
  const rows = Math.max(1, Math.ceil(count / cols));
  const availH = Math.max(1, height - HEADER_H - padTop - BOTTOM);
  // Never wider than the desktop card, and the columns fit the window
  const maxW = Math.min(CARD_W, Math.floor((width - 2 * side - COL_GAP * (cols - 1)) / cols));
  const titleH = titleHeight(maxW, narrow);
  // All rows together, top padding and bottom padding as in the styles of the overview
  const rowsH = availH - 2 * FLIP_PAD;
  const rowOuter = Math.floor((rowsH - ROW_GAP * (rows - 1)) / rows);
  const fittedH = rowOuter - TITLE_GAP - titleH;
  let cardW = maxW;
  let cardH = Math.round(cardW * CARD_ASPECT);
  if (fittedH >= Math.round(MIN_W * CARD_ASPECT)) {
    if (fittedH < cardH) {
      cardH = fittedH;
      cardW = Math.min(maxW, Math.round(cardH / CARD_ASPECT));
    }
  } else {
    // Too many notes to fit at the smallest sensible picture: keep it and let the grid scroll
    cardW = Math.min(maxW, MIN_W);
    cardH = Math.round(cardW * CARD_ASPECT);
  }
  return { cardW: Math.max(1, cardW), cardH: Math.max(1, cardH), cols, rows };
}

/** All pictures together take at most this many pixels (about 32 MB of canvas memory). */
export const MAX_PIXELS = 8_000_000;

/** The pixel size of one picture: the card at the device resolution, kept within the memory limit for all notes together. */
export function thumbnailSize(cardW: number, cardH: number, dpr: number, count: number): { w: number; h: number } {
  const scale = Math.max(1, dpr);
  let w = Math.ceil(cardW * scale);
  let h = Math.ceil(cardH * scale);
  const perCard = MAX_PIXELS / Math.max(1, count);
  if (w * h > perCard) {
    const k = Math.sqrt(perCard / (w * h));
    w = Math.floor(w * k);
    h = Math.floor(h * k);
  }
  return { w: Math.max(1, w), h: Math.max(1, h) };
}
