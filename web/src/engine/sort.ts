import type { StrokeLayer } from '@/types/rnote';

export type StrokeKey = string;

export interface ChronoEntry {
  t: number;
  layer: StrokeLayer;
}

export function layerPriority(layer: StrokeLayer): number {
  if (layer === 'document') return 0;
  if (layer === 'image') return 1;
  if (layer === 'highlighter') return 2;
  if (typeof layer === 'object' && 'user_layer' in layer) return 3 + layer.user_layer;
  return 3;
}

export function compareStrokes(a: ChronoEntry, b: ChronoEntry): number {
  const pa = layerPriority(a.layer);
  const pb = layerPriority(b.layer);
  if (pa !== pb) return pa - pb;
  return a.t - b.t;
}