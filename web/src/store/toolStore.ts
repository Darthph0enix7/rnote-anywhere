import { createStore } from 'zustand/vanilla';

export type Tool = 'select' | 'eraser' | 'brush';

export function createToolStore() {
  return createStore<{ current: Tool }>(() => ({
    current: 'select',
  }));
}

export const toolStore = createToolStore();
