import { createStore } from 'zustand/vanilla';

export type Tool = 'select' | 'eraser' | 'brush' | 'shaper';

export function createToolStore() {
  return createStore<{ current: Tool }>(() => ({
    current: 'select',
  }));
}

export const toolStore = createToolStore();
