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

// -- SlotMap key (opaque) --
// SlotMap serializes keys as version+index pairs. The exact format
// depends on the slotmap crate version. We type it generically for now.

export interface StrokeKey {
  [key: string]: unknown;
}

// -- EngineSnapshot (top-level) --

export interface EngineSnapshot {
  document: Document;
  camera: Camera;
  stroke_components: unknown;
  chrono_components: unknown;
  chrono_counter: number;
}

// -- RnoteFileWrapper (outermost container) --

export interface RnoteFileWrapper {
  rnotefile_wrapper: {
    version: string;
    data: EngineSnapshot;
  };
}