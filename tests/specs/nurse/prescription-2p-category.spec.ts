import { test, expect } from '../../fixtures/index';
import { getToken, firstMedicationPatient, ensureMedicationList } from '../../helpers/medication';
import { ensureActualTimeItem, planDose } from '../../helpers/actual-time';
import { nurse2 } from '../../helpers/test-users';

/**
 * Nurse — the second-nurse (2P) confirmation follows the MIS medicine category
 * (#467 server rule, #468 UI mirror, #469 end-to-end regression).
 *
 *   - category 7 (Амоксиклавін 250 mg) — the 2FA dialog is shown
 *   - category 5 (Німезид 100 mg)      — a single nurse executes the dose
 *
 * The category is captured by the SERVER from the MIS catalog when the item is
 * added (the client never supplies it), so the fixture medicines of the MIS
 * stub are the single source of truth for this spec.
 */
const DOSE = '5mg';

const CATEGORY_7_MEDICINE = 'Амоксиклавін 250 mg';
const CATEGORY_5_MEDICINE = 'Німезид 100 mg';

const TWO_FACTOR_TITLE = '2-факторна авторизація';
const SINGLE_NURSE_HINT = 'Підтвердження другої медсестри для цього препарату не потрібне.';

test.describe('Nurse — the second nurse is asked only for the MIS category 7 (#469)', () => {
  test('category 7 asks for the second nurse before the dose is executed', async ({ page, request }) => {
    // --- API setup: doctor adds the category-7 medicine and plans a dose ---
    const doctorToken = await getToken(request, 1);
    const patient = await firstMedicationPatient(request, doctorToken);
    const listId = await ensureMedicationList(request, doctorToken, patient.id);
    const { dayPartId } = await ensureActualTimeItem(request, doctorToken, listId, CATEGORY_7_MEDICINE);
    await planDose(request, doctorToken, dayPartId, DOSE);

    await page.goto(`/prescriptions/nurse/${listId}`);
    const row = page.locator('tbody tr', { has: page.getByText(CATEGORY_7_MEDICINE) });
    await expect(row).toBeVisible({ timeout: 15_000 });
    const cell = row.getByText(DOSE, { exact: true });
    await expect(cell).toBeVisible({ timeout: 15_000 });
    await cell.click();

    // The 2P step is the CTA of a category-7 medicine («Продовжити»).
    const popover = page.locator('[data-slot="popover-content"]');
    const proceed = popover.getByRole('button', { name: 'Продовжити' });
    await expect(proceed).toBeVisible();
    await proceed.click();

    const dialog = page.getByRole('dialog');
    await expect(dialog.getByText(TWO_FACTOR_TITLE)).toBeVisible();
    const second = nurse2();
    await dialog.getByPlaceholder('Логін другої особи').fill(second.login);
    await dialog.getByPlaceholder('Пароль').fill(second.password);
    await dialog.getByRole('button', { name: 'Підтвердити' }).click();

    // The dose is executed only after the second nurse confirmed it.
    await expect(row.getByText('✓', { exact: true })).toBeVisible({ timeout: 15_000 });
  });

  test('a known non-7 category is executed by a single nurse (no 2FA dialog)', async ({ page, request }) => {
    // --- API setup: doctor adds the category-5 medicine and plans a dose ---
    const doctorToken = await getToken(request, 1);
    const patient = await firstMedicationPatient(request, doctorToken);
    const listId = await ensureMedicationList(request, doctorToken, patient.id);
    const { dayPartId } = await ensureActualTimeItem(request, doctorToken, listId, CATEGORY_5_MEDICINE);
    await planDose(request, doctorToken, dayPartId, DOSE);

    await page.goto(`/prescriptions/nurse/${listId}`);
    const row = page.locator('tbody tr', { has: page.getByText(CATEGORY_5_MEDICINE) });
    await expect(row).toBeVisible({ timeout: 15_000 });
    const cell = row.getByText(DOSE, { exact: true });
    await expect(cell).toBeVisible({ timeout: 15_000 });
    await cell.click();

    // A single nurse executes the dose: the CTA commits directly.
    const popover = page.locator('[data-slot="popover-content"]');
    await expect(popover.getByText(SINGLE_NURSE_HINT)).toBeVisible();
    const execute = popover.getByRole('button', { name: 'Виконати' });
    await expect(execute).toBeVisible();
    await execute.click();

    // The 2FA dialog never appeared and the dose is executed.
    await expect(page.getByText(TWO_FACTOR_TITLE)).toHaveCount(0);
    await expect(row.getByText('✓', { exact: true })).toBeVisible({ timeout: 15_000 });
  });
});
