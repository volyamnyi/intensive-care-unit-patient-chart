import type { EquipmentSheet } from './checkSheet';

/**
 * Paper-form layout rules copied verbatim from the archive. Only these four
 * rooms have pre-printed empty rows, weekly checks only, and the number of
 * blank rows is `max(0, minimum - actual)`. Empty rows are layout, never check
 * results.
 */
export interface SpareLine {
  rows: number;
  numbered: boolean;
}

export const spareLines: Record<string, SpareLine> = {
  '612 кабінет': { rows: 4, numbered: true },
  '712 кабінет': { rows: 6, numbered: true },
  '717 кабінет': { rows: 6, numbered: false },
  '617 кабінет': { rows: 7, numbered: false },
};

export const LONG_SHEET_THRESHOLD = 20;

export function spareLineFor(
  sheet: Pick<EquipmentSheet, 'kind' | 'location'>,
): SpareLine | null {
  if (sheet.kind !== 'weekly') {
    return null;
  }
  return spareLines[sheet.location] ?? null;
}

export function blankLineCount(
  sheet: Pick<EquipmentSheet, 'kind' | 'location' | 'items'>,
): number {
  const spare = spareLineFor(sheet);
  return spare ? Math.max(0, spare.rows - sheet.items.length) : 0;
}

export function isLongSheet(sheet: Pick<EquipmentSheet, 'items'>): boolean {
  return sheet.items.length >= LONG_SHEET_THRESHOLD;
}