// Probe checklist logic. Pure: takes the facts observed by the probe page and
// returns which checked items are done. No DOM access.

export interface ChecklistFacts {
  /** Samples drawn on the probe drawing area (at least one stroke). */
  drawnSamples: number;
  /** A pen hover was seen (a pen sample with no button down). */
  hoverSeen: boolean;
  /** A side/barrel button was pressed while hovering. */
  barrelWhileHovering: boolean;
  /** A side/barrel button was pressed while drawing. */
  barrelWhileDrawing: boolean;
  /** The eraser end was used (buttons bit 32). */
  eraserEndSeen: boolean;
  /** A palm (touch pointer) rested on the drawing area while a pen was writing. */
  palmWhileWriting: boolean;
  /** The tile benchmark finished at least once. */
  benchmarkRan: boolean;
  /** The report or the recording was downloaded at least once. */
  reportDownloaded: boolean;
}

/** The checklist instructions, in the order the user should do them. */
export const CHECKLIST_ITEM_TEXT: ReadonlyArray<{ id: string; text: string }> = [
  { id: 'draw', text: 'Draw some strokes on the drawing area with the pen.' },
  { id: 'hover', text: 'Hover the pen over the drawing area without touching it.' },
  { id: 'barrel', text: 'Press the pen side button while hovering, and again while drawing.' },
  { id: 'eraser', text: 'Use the eraser end of the pen, if it has one.' },
  { id: 'palm', text: 'Rest your palm on the drawing area while writing.' },
  { id: 'bench', text: 'Run the tile benchmark.' },
  { id: 'report', text: 'Download the report or the recording.' },
];

/**
 * Which checklist items are done, derived from the facts observed so far.
 * Items that cannot be detected (a pen without an eraser end, a layout that
 * never needs palm rejection) simply stay unticked.
 */
export function checklistState(facts: ChecklistFacts): Record<string, boolean> {
  return {
    draw: facts.drawnSamples > 0,
    hover: facts.hoverSeen,
    barrel: facts.barrelWhileHovering && facts.barrelWhileDrawing,
    eraser: facts.eraserEndSeen,
    palm: facts.palmWhileWriting,
    bench: facts.benchmarkRan,
    report: facts.reportDownloaded,
  };
}

/** How many checklist items are done. */
export function checklistDoneCount(
  state: Record<string, boolean>,
  ids: readonly string[] = CHECKLIST_ITEM_TEXT.map((i) => i.id),
): number {
  return ids.reduce((n, id) => n + (state[id] ? 1 : 0), 0);
}
