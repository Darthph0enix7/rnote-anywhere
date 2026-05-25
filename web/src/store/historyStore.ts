// Undo/redo history store.
// Uses smart cloning: image data (base64, SVG) is shared across history entries
// since it's never mutated. Only mutable parts (paths, transforms) are deep-cloned.

import { createStore } from 'zustand/vanilla';
import type { SlotMapEntry, StrokeData, ChronoComponent } from '@/types/engine';

interface HistoryEntry {
  stroke_components: SlotMapEntry<StrokeData>[];
  chrono_components: SlotMapEntry<ChronoComponent>[];
  chrono_counter: number;
}

export interface HistoryState {
  history: HistoryEntry[];
  liveIndex: number;
  maxEntries: number;
}

export interface HistoryActions {
  record: (
    stroke_components: SlotMapEntry<StrokeData>[],
    chrono_components: SlotMapEntry<ChronoComponent>[],
    chrono_counter: number,
  ) => void;
  undo: () => HistoryEntry | null;
  redo: () => HistoryEntry | null;
  canUndo: () => boolean;
  canRedo: () => boolean;
}

export type HistoryStore = ReturnType<typeof createHistoryStore>;

function cloneSlot(slot: SlotMapEntry<StrokeData>): SlotMapEntry<StrokeData> {
  if (!slot.value) return { ...slot };
  const val = slot.value as Record<string, unknown>;

  if (val.bitmapimage) {
    return cloneImageSlot(slot, 'bitmapimage');
  }
  if (val.vectorimage) {
    return cloneImageSlot(slot, 'vectorimage');
  }
  return structuredClone(slot);
}

function cloneImageSlot(
  slot: SlotMapEntry<StrokeData>,
  tag: 'bitmapimage' | 'vectorimage',
): SlotMapEntry<StrokeData> {
  const inner = slot.value![tag] as Record<string, unknown>;
  const cloned: Record<string, unknown> = {};

  for (const key of Object.keys(inner)) {
    if (tag === 'bitmapimage' && key === 'image') {
      cloned.image = inner.image; // share immutable reference (base64_data never mutated)
    } else if (tag === 'vectorimage' && (key === 'svg_data' || key === 'intrinsic_size')) {
      cloned[key] = inner[key]; // share immutable data
    } else {
      cloned[key] = structuredClone(inner[key]); // deep-clone mutable parts (rectangle, etc.)
    }
  }

  return {
    version: slot.version,
    value: { [tag]: cloned } as unknown as StrokeData,
  };
}

function cloneComps(comps: SlotMapEntry<StrokeData>[]): SlotMapEntry<StrokeData>[] {
  return comps.map(cloneSlot);
}

function cloneChronos(chronos: SlotMapEntry<ChronoComponent>[]): SlotMapEntry<ChronoComponent>[] {
  return chronos.map(c => structuredClone(c));
}

function createHistoryStore() {
  return createStore<HistoryState & HistoryActions>((set, get) => ({
    history: [],
    liveIndex: -1,
    maxEntries: 100,

    record: (
      stroke_components: SlotMapEntry<StrokeData>[],
      chrono_components: SlotMapEntry<ChronoComponent>[],
      chrono_counter: number,
    ) => {
      const state = get();
      const entry: HistoryEntry = {
        stroke_components: cloneComps(stroke_components),
        chrono_components: cloneChronos(chrono_components),
        chrono_counter,
      };

      let newHistory = state.history.slice(0, state.liveIndex + 1);
      newHistory.push(entry);
      let newIndex = newHistory.length - 1;

      if (newHistory.length > state.maxEntries) {
        newHistory.shift();
        newIndex = newHistory.length - 1;
      }

      set({ history: newHistory, liveIndex: newIndex });
    },

    undo: () => {
      const state = get();
      if (state.liveIndex <= 0) return null;
      const newIndex = state.liveIndex - 1;
      set({ liveIndex: newIndex });
      return {
        stroke_components: cloneComps(state.history[newIndex].stroke_components),
        chrono_components: cloneChronos(state.history[newIndex].chrono_components),
        chrono_counter: state.history[newIndex].chrono_counter,
      };
    },

    redo: () => {
      const state = get();
      if (state.liveIndex >= state.history.length - 1) return null;
      const newIndex = state.liveIndex + 1;
      set({ liveIndex: newIndex });
      return {
        stroke_components: cloneComps(state.history[newIndex].stroke_components),
        chrono_components: cloneChronos(state.history[newIndex].chrono_components),
        chrono_counter: state.history[newIndex].chrono_counter,
      };
    },

    canUndo: () => get().liveIndex > 0,
    canRedo: () => get().liveIndex < get().history.length - 1,
  }));
}

export const historyStore = createHistoryStore();
