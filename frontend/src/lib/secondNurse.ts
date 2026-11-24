/**
 * Client-side mirror of the server-owned second-nurse rule (#467).
 *
 * The server captures the MIS medicine category at add-time and requires the
 * second-nurse confirmation ONLY for category 7; every other valid category
 * executes with a single nurse. An unknown category (null, missing, zero or a
 * negative sentinel) fails closed - the server keeps requiring 2P, so the UI
 * must ask for it as well.
 *
 * This helper only decides whether the UI shows the second-person step. The
 * server re-checks the stored category on every execution and stays the
 * authority: hiding the step in the UI never weakens enforcement.
 */

/** MIS `medicineCategoryID` that mandates the second-nurse confirmation. */
export const SECOND_NURSE_CATEGORY_ID = 7;

/**
 * True when the UI must ask for the second nurse: category 7, or an unknown
 * category (fail closed). Mirrors `PrescriptionExecutionService` on the server.
 */
export function requiresSecondNurse(medicineCategoryId: number | null | undefined): boolean {
  return (
    medicineCategoryId == null
    || medicineCategoryId <= 0
    || medicineCategoryId === SECOND_NURSE_CATEGORY_ID
  );
}
