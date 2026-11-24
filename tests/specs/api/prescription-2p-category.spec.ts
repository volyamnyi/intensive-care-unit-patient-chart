import { test, expect } from '../../fixtures/index';
import type { APIRequestContext } from '@playwright/test';
import { getToken, firstMedicationPatient, ensureMedicationList } from '../../helpers/medication';
import { ensureActualTimeItem, planDose } from '../../helpers/actual-time';

/**
 * API — the server-owned second-nurse rule (#467) as an HTTP contract
 * (#469 regression):
 *
 *   - category 7 (Амоксиклавін 250 mg) — the witness credentials are
 *     MANDATORY: without them the execution is a 400, never a silent completion
 *   - category 5 (Німезид 100 mg)      — a single nurse executes the dose
 *   - unknown category (a free-text name MIS does not know) — fails closed,
 *     the witness credentials stay MANDATORY
 *
 * The category is captured by the server from the MIS catalog when the item is
 * added; the client never supplies it.
 */
const API = 'http://localhost:8085/api';
const DOSE = '5mg';

const CATEGORY_7_MEDICINE = 'Амоксиклавін 250 mg';
const CATEGORY_5_MEDICINE = 'Німезид 100 mg';
const UNKNOWN_CATEGORY_MEDICINE = 'IT469-UnknownCategory';

async function executeWithoutWitness(
  request: APIRequestContext,
  nurseToken: string,
  dayPartId: string,
) {
  return request.post(`${API}/prescriptions/day-parts/${dayPartId}/execute`, {
    headers: { Authorization: `Bearer ${nurseToken}` },
    data: { actualDose: DOSE },
  });
}

test.describe('API — the second-nurse rule follows the MIS medicine category (#469)', () => {
  test('category 7 without the witness credentials is rejected', async ({ request }) => {
    const doctorToken = await getToken(request, 1);
    const nurseToken = await getToken(request, 3);
    const patient = await firstMedicationPatient(request, doctorToken);
    const listId = await ensureMedicationList(request, doctorToken, patient.id);
    const { dayPartId } = await ensureActualTimeItem(request, doctorToken, listId, CATEGORY_7_MEDICINE);
    await planDose(request, doctorToken, dayPartId, DOSE);

    const res = await executeWithoutWitness(request, nurseToken, dayPartId);

    expect(res.status()).toBe(400);
    const body = await res.json();
    expect(body.code).toBe('VALIDATION_ERROR');
  });

  test('a known non-7 category is executed without the witness credentials', async ({ request }) => {
    const doctorToken = await getToken(request, 1);
    const nurseToken = await getToken(request, 3);
    const patient = await firstMedicationPatient(request, doctorToken);
    const listId = await ensureMedicationList(request, doctorToken, patient.id);
    const { dayPartId } = await ensureActualTimeItem(request, doctorToken, listId, CATEGORY_5_MEDICINE);
    await planDose(request, doctorToken, dayPartId, DOSE);

    const res = await executeWithoutWitness(request, nurseToken, dayPartId);

    expect(res.status()).toBe(200);
  });

  test('an unknown category fails closed and still needs the witness credentials', async ({ request }) => {
    const doctorToken = await getToken(request, 1);
    const nurseToken = await getToken(request, 3);
    const patient = await firstMedicationPatient(request, doctorToken);
    const listId = await ensureMedicationList(request, doctorToken, patient.id);
    const { dayPartId } = await ensureActualTimeItem(request, doctorToken, listId, UNKNOWN_CATEGORY_MEDICINE);
    await planDose(request, doctorToken, dayPartId, DOSE);

    const res = await executeWithoutWitness(request, nurseToken, dayPartId);

    expect(res.status()).toBe(400);
    const body = await res.json();
    expect(body.code).toBe('VALIDATION_ERROR');
  });
});
