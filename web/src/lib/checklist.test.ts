import { describe, expect, it } from 'vitest';
import { CHECKLIST_ITEM_TEXT, checklistDoneCount, checklistState, type ChecklistFacts } from './checklist';

const none: ChecklistFacts = {
  drawnSamples: 0,
  hoverSeen: false,
  barrelWhileHovering: false,
  barrelWhileDrawing: false,
  eraserEndSeen: false,
  palmWhileWriting: false,
  benchmarkRan: false,
  reportDownloaded: false,
};

describe('checklist', () => {
  it('has the numbered steps in the order the user should do them', () => {
    expect(CHECKLIST_ITEM_TEXT.map((i) => i.id)).toEqual([
      'draw',
      'hover',
      'barrel',
      'eraser',
      'palm',
      'bench',
      'report',
    ]);
    // One plain sentence each.
    for (const item of CHECKLIST_ITEM_TEXT) {
      expect(item.text.length).toBeGreaterThan(10);
      expect(item.text.endsWith('.')).toBe(true);
    }
  });

  it('ticks nothing before anything happened', () => {
    const state = checklistState(none);
    expect(Object.values(state).every((v) => v === false)).toBe(true);
    expect(checklistDoneCount(state)).toBe(0);
  });

  it('ticks draw and hover from detected facts', () => {
    const state = checklistState({ ...none, drawnSamples: 3, hoverSeen: true });
    expect(state.draw).toBe(true);
    expect(state.hover).toBe(true);
    expect(state.barrel).toBe(false);
  });

  it('ticks barrel only when used both hovering and drawing', () => {
    expect(checklistState({ ...none, barrelWhileHovering: true }).barrel).toBe(false);
    expect(checklistState({ ...none, barrelWhileDrawing: true }).barrel).toBe(false);
    expect(checklistState({ ...none, barrelWhileHovering: true, barrelWhileDrawing: true }).barrel).toBe(true);
  });

  it('ticks eraser, palm, benchmark and report from their facts', () => {
    const state = checklistState({
      ...none,
      eraserEndSeen: true,
      palmWhileWriting: true,
      benchmarkRan: true,
      reportDownloaded: true,
    });
    expect(state.eraser).toBe(true);
    expect(state.palm).toBe(true);
    expect(state.bench).toBe(true);
    expect(state.report).toBe(true);
    expect(checklistDoneCount(state)).toBe(4);
  });
});
