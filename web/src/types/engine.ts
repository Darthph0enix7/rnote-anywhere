// Engine-level types: EngineSnapshot, Document, Camera, etc.
// See ../../docs/schema-reference.md for the full JSON schema.

import type {
  Color, Layout, Orientation, StrokeLayer,
} from './rnote';

export type { Background } from './rnote';

// -- Format --

export interface Format {
  width: number;
  height: number;
  dpi: number;
  orientation: Orientation;
  border_color: Color;
  show_borders: boolean;
  show_origin_indicator: boolean;
}

// -- DocumentConfig --

export interface DocumentConfig {
  format: Format;
  background: import('./rnote').Background;
  layout: Layout;
}

// -- Document --

export interface Document {
  config: DocumentConfig;
  x: number;
  y: number;
  width: number;
  height: number;
}

// -- Camera --

export interface Camera {
  offset: [number, number];
  size: [number, number];
  zoom: number;
}

// -- ChronoComponent --

export interface ChronoComponent {
  t: number;
  layer: StrokeLayer;
}

// -- SlotMap entry --
// SlotMap serializes as an array of { value: T | null, version: number }.
// The index in the array is the key index. Empty slots have value: null.

export interface SlotMapEntry<T> {
  value: T | null;
  version: number;
}

// -- Stroke types (tagged union, each tag is an optional property) --

export interface StrokeData {
  brushstroke?: Record<string, unknown>;
  shapestroke?: Record<string, unknown>;
  textstroke?: Record<string, unknown>;
  vectorimage?: Record<string, unknown>;
  bitmapimage?: Record<string, unknown>;
  [tag: string]: unknown;
}

// -- EngineSnapshot --

export interface EngineSnapshot {
  document: Document;
  camera: Camera;
  stroke_components: SlotMapEntry<StrokeData>[];
  chrono_components: SlotMapEntry<ChronoComponent>[];
  chrono_counter: number;
}

// -- RnoteFile (top-level container, format version 0.14+) --
// Newer Rnote versions use: { version, data: { engine_snapshot } }
// Older versions used:    { rnotefile_wrapper: { version, data } }

export interface RnoteFile {
  version: string;
  data: {
    engine_snapshot: EngineSnapshot;
  };
}