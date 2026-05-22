// Parse a decompressed .rnote JSON string into typed structures.
// Validates the version and extracts the EngineSnapshot.
//
// Format history:
//   Old (≤0.13): { rnotefile_wrapper: { version, data } }
//   New (≥0.14): { version, data: { engine_snapshot } }

import type { RnoteFile, EngineSnapshot } from '@/types/engine';

function isRnoteFile(obj: unknown): obj is RnoteFile {
  if (typeof obj !== 'object' || obj === null) return false;
  const r = obj as Record<string, unknown>;
  return typeof r.version === 'string' && typeof r.data === 'object' && r.data !== null
    && typeof (r.data as Record<string, unknown>).engine_snapshot === 'object';
}

function isLegacyWrapper(obj: unknown): obj is { rnotefile_wrapper: { version: string; data: EngineSnapshot } } {
  if (typeof obj !== 'object' || obj === null) return false;
  const r = obj as Record<string, unknown>;
  return typeof r.rnotefile_wrapper === 'object' && r.rnotefile_wrapper !== null;
}

export function parse(jsonString: string): EngineSnapshot {
  const parsed: unknown = JSON.parse(jsonString);

  // Try new format first (Rnote ≥0.14)
  if (isRnoteFile(parsed)) {
    const version = parsed.version;
    if (!version.startsWith('0.14') && !version.startsWith('0.15') && !version.startsWith('0.16')) {
      console.warn(`Rnote file version ${version} — may not be fully supported`);
    }
    return parsed.data.engine_snapshot;
  }

  // Fall back to legacy format (Rnote ≤0.13)
  if (isLegacyWrapper(parsed)) {
    return parsed.rnotefile_wrapper.data;
  }

  throw new Error('Unrecognized .rnote file format — expected version+data or rnotefile_wrapper');
}
