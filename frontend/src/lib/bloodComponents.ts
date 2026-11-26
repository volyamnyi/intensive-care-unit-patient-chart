import type { PrescriptionItem } from '../types/medication';

/**
 * Exact MIS package name (`medicinePackageName`, `spiMedicineItemKindDetails`, #474)
 * whose rows get the whole-row blinking background (#475).
 *
 * Membership is an EXACT `===` match on `medicinePackageName` only. It is NOT
 * derived from `medicineName`, `medicineCategoryId`, `itemKindCode`, ATC or any
 * local name table. `null`/`undefined`/`''`/other package ⇒ not a blood component.
 */
export const BLOOD_COMPONENTS_MEDICINE_PACKAGE = 'Компоненти та препарати крові';

/** Single dedicated class applied to the matching `<tr>` (#475). */
export const BLOOD_COMPONENT_ROW_CLASS = 'prescription-row--blood-component';

/**
 * True iff `item.medicinePackageName` is exactly {@link BLOOD_COMPONENTS_MEDICINE_PACKAGE}.
 * Pure; no name check; null-safe. Recomputed on every render — re-render re-evaluates.
 */
export function isBloodComponentMedicine(
  item: Pick<PrescriptionItem, 'medicinePackageName'> | null | undefined,
): boolean {
  return item?.medicinePackageName === BLOOD_COMPONENTS_MEDICINE_PACKAGE;
}
