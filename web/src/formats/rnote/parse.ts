// Parse a decompressed .rnote JSON string into typed structures.
// Validates the version and extracts the EngineSnapshot.

import type { RnoteFileWrapper, EngineSnapshot } from '@/types/engine';

export function parse(jsonString: string): EngineSnapshot {
  const parsed: RnoteFileWrapper = JSON.parse(jsonString);
  // TODO: validate version, apply migrations if needed
  return parsed.rnotefile_wrapper.data;
}