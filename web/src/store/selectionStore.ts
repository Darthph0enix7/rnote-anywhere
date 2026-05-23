// Selection store: tracks which strokes are selected, their combined bounds.
// Matches Rust's SelectionComponent + selection_keys_as_rendered + bounds_for_strokes.

import { createStore } from 'zustand/vanilla';
import { getMergedStrokes } from '@/store/documentStore';
import type { Aabb, Vec2 } from '@/utils/geometry';

export type SelectionMode = 'none' | 'single' | 'rectangle' | 'polygon' | 'intersectingpath';

export interface SelectionState {
  selectedKeys: Set<number>;
  bounds: Aabb | null;
  selectionMode: SelectionMode;
  previewPoints: Vec2[] | null;
  previewMode: string | null;
}

export interface SelectionActions {
  select: (key: number) => void;
  deselect: (key: number) => void;
  toggle: (key: number) => void;
  selectMultiple: (keys: number[]) => void;
  clear: () => void;
  setMode: (mode: SelectionMode) => void;
  recomputeBounds: () => void;
  setPreview: (points: Vec2[] | null, mode: string | null) => void;
  setBounds: (bounds: Aabb) => void;
}

export type SelectionStore = ReturnType<typeof createSelectionStore>;

function computeBounds(keys: Set<number>): Aabb | null {
  if (keys.size === 0) return null;

  const strokes = getMergedStrokes();
  let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
  let found = false;

  for (let i = 0; i < strokes.length; i++) {
    if (keys.has(strokes[i].index)) {
      found = true;
      const b = strokes[i].bounds;
      if (b.mins.x < minX) minX = b.mins.x;
      if (b.mins.y < minY) minY = b.mins.y;
      if (b.maxs.x > maxX) maxX = b.maxs.x;
      if (b.maxs.y > maxY) maxY = b.maxs.y;
    }
  }

  return found ? { mins: { x: minX, y: minY }, maxs: { x: maxX, y: maxY } } : null;
}

function createSelectionStore() {
  return createStore<SelectionState & SelectionActions>((set, get) => ({
    selectedKeys: new Set(),
    bounds: null,
    selectionMode: 'single',
    previewPoints: null,
    previewMode: null,

    select: (key: number) => {
      const newSet = new Set<number>([key]);
      set({ selectedKeys: newSet, bounds: computeBounds(newSet) });
    },

    deselect: (key: number) => {
      const current = get().selectedKeys;
      const newSet = new Set(current);
      newSet.delete(key);
      set({ selectedKeys: newSet, bounds: computeBounds(newSet) });
    },

    toggle: (key: number) => {
      const current = get().selectedKeys;
      const newSet = new Set(current);
      if (newSet.has(key)) {
        newSet.delete(key);
      } else {
        newSet.add(key);
      }
      set({ selectedKeys: newSet, bounds: computeBounds(newSet) });
    },

    selectMultiple: (keys: number[]) => {
      const newSet = new Set(keys);
      set({ selectedKeys: newSet, bounds: computeBounds(newSet) });
    },

    setMode: (mode: SelectionMode) => {
      set({ selectionMode: mode });
    },

    recomputeBounds: () => {
      const keys = get().selectedKeys;
      set({ bounds: computeBounds(keys) });
    },

    setPreview: (points: Vec2[] | null, mode: string | null) => {
      set({ previewPoints: points, previewMode: mode });
    },

    setBounds: (bounds: Aabb) => {
      set({ bounds });
    },

    clear: () => {
      set({ selectedKeys: new Set(), bounds: null });
    },
  }));
}

export const selectionStore = createSelectionStore();
