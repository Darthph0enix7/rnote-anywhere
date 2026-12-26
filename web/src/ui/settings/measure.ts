// Lengths in pixels, millimetres and centimetres, as the unit entry of desktop Rnote converts
// them (crates/rnote-engine/src/document/format.rs, MeasureUnit::convert_measurement).

export type MeasureUnit = 'px' | 'mm' | 'cm';

export const MM_IN_INCH = 25.4;

/** Steps and digits of the value field for each unit (crates/rnote-ui/src/unitentry.rs). */
export const UNITS: Record<MeasureUnit, { label: string; step: number; digits: number }> = {
  px: { label: 'Px', step: 1, digits: 0 },
  mm: { label: 'Mm', step: 1, digits: 1 },
  cm: { label: 'Cm', step: 0.1, digits: 2 },
};

export const UNIT_IDS: MeasureUnit[] = ['px', 'mm', 'cm'];

/** A length from one unit at one dpi to another unit at another dpi. */
export function convertMeasurement(value: number, from: MeasureUnit, fromDpi: number, to: MeasureUnit, toDpi: number): number {
  const px = from === 'px' ? value : from === 'mm' ? (value / MM_IN_INCH) * fromDpi : ((value * 10) / MM_IN_INCH) * fromDpi;
  if (to === 'px') return px;
  if (to === 'mm') return (px / toDpi) * MM_IN_INCH;
  return ((px / toDpi) * MM_IN_INCH) / 10;
}

/** The length in pixels, rounded to a thousandth so that the file stays clean. */
export function roundPx(px: number): number {
  return Math.round(px * 1000) / 1000;
}

/** The length of a size in millimetres at the given dpi, in whole pixels (pages.ts). */
export function mmToPx(mm: number, dpi: number): number {
  return Math.round((mm / MM_IN_INCH) * dpi);
}
