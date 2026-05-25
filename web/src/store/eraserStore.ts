import { createStore } from 'zustand/vanilla';

export type EraserStyle = 'trash_colliding_strokes' | 'split_colliding_strokes';

export interface EraserConfig {
  width: number;
  style: EraserStyle;
}

export const WIDTH_MIN = 1;
export const WIDTH_MAX = 500;
export const WIDTH_DEFAULT = 12;

export function createEraserStore() {
  return createStore<EraserConfig>(() => ({
    width: WIDTH_DEFAULT,
    style: 'trash_colliding_strokes',
  }));
}

export const eraserStore = createEraserStore();
