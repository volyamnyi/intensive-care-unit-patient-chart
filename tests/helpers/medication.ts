import type { APIRequestContext, Locator, Page } from '@playwright/test';
import { expect } from '@playwright/test';
import { testUser } from './test-users';

// Shared helpers for medication-sheet specs that work against the MIS-stub
// roster (tests/mis-stub/fixtures.json: dept-19/37 patients) rather than fixed
// seed IDs. Credentials read dynamically from APP_TEST_USERNAME1..9 /
// APP_TEST_PASSWORD1..9 via `test-users`; no hardcoded user names.
//
// Stub-data contract (deterministic, no live MIS): specs resolve the patient
// and the drug by FIXED stub IDs/names below; the roster/catalog endpoints are
// still exercised on every call, but selection never depends on live data.
//
// Reference pattern: specs/doctor/prescription-workflow.spec.ts.

const API = 'http://localhost:8085/api';

/** Fixed stub patient for medication flows (dept 19, surgery tab). */
export const STUB_MEDICATION_PATIENT_ID = 10102;

/** Fixed stub catalog drug (enabled entry, always selectable). */
export const STUB_CATALOG_MEDICINE = 'Paracetamol 500 mg';

const SEARCH_PHRASE = 'Пошук пацієнта';
const LIST_HEADER = 'Листки призначень (';

export async function getToken(request: APIRequestContext, slot = 1): Promise<string> {
  const { login, password } = testUser(slot);
  const res = await request.post(`${API}/auth/login`, { data: { login, password } });
  await expect(res).toBeOK();
  return (await res.json()).token as string;
}

// GET /api/patients?module=medication returns only dept-19/37 patients from
// the MIS stub. The fixed stub patient is selected by ID (deterministic).
export async function firstMedicationPatient(request: APIRequestContext, token: string): Promise<any> {
  const res = await request.get(`${API}/patients?module=medication`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  await expect(res).toBeOK();
  const patients = await res.json();
  const p = Array.isArray(patients)
    ? patients.find((x: any) => x?.id === STUB_MEDICATION_PATIENT_ID)
    : undefined;
  if (!p || typeof p?.fullName !== 'string' || p.fullName.trim().length < 2) {
    throw new Error(
      `Stub medication patient ${STUB_MEDICATION_PATIENT_ID} missing from the MIS-stub roster`,
    );
  }
  return p;
}

export async function openStubMedicationList(request: APIRequestContext, token: string): Promise<string> {
  const patient = await firstMedicationPatient(request, token);
  return ensureMedicationList(request, token, patient.id);
}

export function deptTabName(departmentId: number | null | undefined): string {
  return departmentId === 37 ? 'Реабілітація' : 'Хірургія';
}

export function rowForPatient(page: Page, patientId: number): Locator {
  return page.getByRole('row').filter({
    has: page.getByRole('cell', { name: String(patientId), exact: true }),
  });
}

export async function expectRowVisible(page: Page, patientId: number): Promise<void> {
  await expect(rowForPatient(page, patientId)).toBeVisible({ timeout: 10_000 });
}

// Guarantee the patient has an OPEN (non-Finished) prescription list and return
// its id: reuse the open one if present, else create a fresh list. Never
// returns a Finished list (the previous `?? lists[0]` fallback did, breaking
// every open-only assertion downstream).
export async function ensureMedicationList(
  request: APIRequestContext,
  token: string,
  patientId: number,
): Promise<string> {
  const res = await request.get(`${API}/prescriptions?patientId=${patientId}`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  await expect(res).toBeOK();
  const lists = await res.json();
  if (Array.isArray(lists) && lists.length > 0) {
    const open = lists.find((l: any) => l.status !== 'Finished');
    if (open) return open.id;
  }
  const cr = await request.post(`${API}/prescriptions`, {
    headers: { Authorization: `Bearer ${token}` },
    data: { patientId: String(patientId) },
  });
  if (!cr.ok()) throw new Error(`failed to create prescription list for ${patientId}: status ${cr.status()}`);
  return (await cr.json()).id;
}

// Ensure the list holds exactly one item with the given medicine name (deleting
// any pre-existing rows of that name first), returning the new item id.
export async function ensureMedicationItem(
  request: APIRequestContext,
  token: string,
  listId: string,
  medicineName: string,
): Promise<string> {
  const itemsRes = await request.get(`${API}/prescriptions/${listId}/items`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  const raw = await itemsRes.json();
  const items = Array.isArray(raw) ? raw : [];
  for (const it of items.filter((i: any) => i?.medicineName === medicineName)) {
    await request.delete(`${API}/prescriptions/items/${it.id}`, {
      headers: { Authorization: `Bearer ${token}` },
    });
  }
  const addRes = await request.post(`${API}/prescriptions/${listId}/items`, {
    headers: { Authorization: `Bearer ${token}` },
    data: { medicineName, medicineMethod: 'Пероральний' },
  });
  if (!addRes.ok()) throw new Error(`failed to add medicine item: status ${addRes.status()}`);
  return (await addRes.json()).id;
}

// Fetch the fixed stub-catalog medicine name. The endpoint is still exercised
// on every call, but selection is deterministic (no live catalog variance).
// The stub entry is enabled (`itemKindIsDisabled !== true`) so the add-drug
// flow never targets a non-selectable row.
export async function firstCatalogMedicine(request: APIRequestContext, token: string): Promise<string> {
  const res = await request.get(`${API}/prescriptions/medicine-catalog`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  await expect(res).toBeOK();
  const catalog = await res.json();
  const items = Array.isArray(catalog) ? catalog : [];
  const med = items.find((m: any) => m?.name === STUB_CATALOG_MEDICINE
    && m.itemKindIsDisabled !== true);
  if (!med) throw new Error(`Stub catalog medicine ${STUB_CATALOG_MEDICINE} missing from the MIS stub`);
  return med.name as string;
}

export interface NavOpts {
  base: string;
  expectPath: RegExp;
}

export interface NavResult {
  listId: string;
  drugName: string;
  // A near-full prefix of the stub-catalog name whose search returns the
  // exact entry in the dropdown (for the "select a suggestion" test).
  partial: string;
  patient: any;
}

// API-only setup: authenticate as the doctor test account, pick the fixed
// stub dept-19 patient, guarantee an open list + the stub-catalog item. Returns
// { listId, drugName, partial, patient } WITHOUT any page navigation — the
// caller navigates directly to `/prescriptions/{doctor|nurse}/{listId}`.
// Use when the roster/drawer path itself is not under test.
export async function setupDetail(request: APIRequestContext): Promise<NavResult> {
  const token = await getToken(request, 1);
  const patient = await firstMedicationPatient(request, token);
  const listId = await ensureMedicationList(request, token, patient.id);
  const full = await firstCatalogMedicine(request, token);
  const partial = full.length > 2 ? full.slice(0, full.length - 1) : full;
  await ensureMedicationItem(request, token, listId, full);
  return { listId, drugName: full, partial, patient };
}

// Full journey setup + UI navigation (roster search → drawer → detail).
// Returns { listId, drugName, partial, patient } for the spec to use.
export async function navigateToDetail(
  request: APIRequestContext,
  page: Page,
  opts: NavOpts,
): Promise<NavResult> {
  const nav = await setupDetail(request);
  const { patient } = nav;

  await page.goto(opts.base, { waitUntil: 'domcontentloaded' });
  await page.getByRole('button', { name: deptTabName(patient.departmentId) }).click();
  const search = page.getByPlaceholder(SEARCH_PHRASE);
  await search.fill(String(patient.id));
  await expectRowVisible(page, patient.id);
  await rowForPatient(page, patient.id).getByRole('button', { name: 'Відкрити' }).click();
  await expect(page.getByText(LIST_HEADER).first()).toBeVisible({ timeout: 10_000 });
  // The drawer cards render after the open request — wait for any card.
  await expect(page.locator('div.rounded-xl.border').first()).toBeVisible({ timeout: 10_000 }).catch(() => {});
  // The drawer card is «В ході» for an open (non-Finished) list, «Завершено»
  // once closed; fall back to the first card if none shows as in-progress.
  const openCard = page.locator('div.rounded-xl.border', { hasText: 'В ході' }).first();
  const target = (await openCard.count()) ? openCard : page.locator('div.rounded-xl.border').first();
  await target.getByRole('button', { name: /Листок/ }).first().click();
  await page.waitForURL(opts.expectPath, { timeout: 15_000 });
  await expect(page).toHaveTitle('Призначення — Деталі', { timeout: 10_000 });
  return nav;
}
