// Sizes of the cards in the tab overview. On desktop, two cards in a window of 1270 px are 400 px
// wide and 17 px apart, and have the shape of the page area. With more notes they get smaller.

export const HEADER = 47;
export const PAD_TOP = 10;
/** Room for the New Tab button below the last row. */
export const BOTTOM = 84;
export const GAP = 17;
export const TITLE = 28;
const CARD_MAX = 400;
const CARD_MIN = 200;

export interface OverviewLayout {
  cardW: number;
  cardH: number;
  cols: number;
}

/** `aspect` is the width of the page area divided by its height. */
export function overviewLayout(width: number, height: number, aspect: number, count: number): OverviewLayout {
  const narrow = width < 600;
  const room = width - 2 * (narrow ? 20 : 40);
  const wanted = count <= 1 ? 1 : count <= 4 ? 2 : count <= 9 ? 3 : 4;
  const cols = narrow ? 2 : Math.max(1, Math.min(wanted, Math.floor((room + GAP) / (CARD_MIN + GAP))));
  const rows = Math.max(1, Math.ceil(count / cols));
  const ratio = Math.min(2, Math.max(0.8, aspect || 1));
  const widest = Math.min(CARD_MAX, Math.floor((room - GAP * (cols - 1)) / cols));
  // All rows fit the window if the cards do not get too small for that. Otherwise the cards scroll.
  const rowHeight = (height - HEADER - PAD_TOP - BOTTOM - GAP * (rows - 1)) / rows - TITLE;
  const cardW = Math.min(widest, Math.max(narrow ? widest : CARD_MIN, Math.floor(rowHeight * ratio)));
  return { cardW, cardH: Math.round(cardW / ratio), cols: Math.max(1, Math.min(cols, count)) };
}
