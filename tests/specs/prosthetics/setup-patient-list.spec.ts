import { test, expect } from '@playwright/test';
import { testUser } from '../../helpers/test-users';

const API = 'http://localhost:8085/api';
const PROSTH = `${API}/prosthesis-manufacturing`;

/**
 * MIS-stub note: GET /patients costs one stub-roster fetch, so the registry
 * snapshot is taken ONCE in beforeAll (one login, one fetch) and both tests
 * reuse it. The page loads perform their own fetches — those calls ARE the
 * tests. With the deterministic stub roster the snapshot is stable across runs.
 */
interface RegistryPatient {
  id: string;
  pib: string;
}

let headers: Record<string, string>;
let patients: RegistryPatient[];

test.beforeAll(async ({ request }) => {
  const u = testUser(7);
  const loginRes = await request.post(`${API}/auth/login`, {
    data: { login: u.login, password: u.password },
  });
  expect(loginRes.ok()).toBeTruthy();
  headers = { Authorization: `Bearer ${(await loginRes.json()).token as string}` };

  const res = await request.get(`${PROSTH}/patients`, { headers });
  expect(res.ok()).toBeTruthy();
  patients = (await res.json()) as RegistryPatient[];
  expect(patients.length).toBeGreaterThan(0);
});

test.describe('Prosthetics setup — step 1 lists the MIS patient registry', () => {
  // The live MIS roster is larger and slower than the stub roster; the row
  // count plus per-name checks must not race a 30-second default timeout.
  test.setTimeout(120_000);

  test('select-patient table matches GET /patients (no candidates gate)', async ({ page }) => {
    // Asserted against the shared beforeAll snapshot — no new MIS call;
    // the page performs its own registry fetch.
    await page.goto('/prosthetics/new/select-patient');
    await expect(page.getByRole('heading', { name: /Вибір пацієнта/ })).toBeVisible({ timeout: 10000 });

    // One table row per registry patient — the candidates worklist
    // (local-orders + 120/121-docs gate) must not starve step 1.
    const rows = page.locator('table tbody tr');
    await expect(rows).toHaveCount(patients.length, { timeout: 30000 });

    // Compare the rendered ПІБ set once: the live roster runs to thousands of
    // patients, so per-name locator round-trips would make the check O(n²).
    const rendered = new Set((await page.locator('table tbody tr td:first-child')
      .allInnerTexts()).map((text) => text.trim()));
    const missing = patients.filter((p) => !rendered.has(p.pib.trim()));
    expect(missing).toHaveLength(0);
  });

  test('search narrows the registry via the debounced query', async ({ page, request }) => {
    // Search target comes from the shared beforeAll snapshot — no new MIS
    // call for the expectations; the page performs its own filtered fetch.
    const target = patients[0].pib.trim();
    const needle = target.slice(0, Math.min(6, target.length));
    expect(needle.length).toBeGreaterThanOrEqual(2);

    const filteredRes = await request.get(
      `${PROSTH}/patients?query=${encodeURIComponent(needle)}`, { headers });
    expect(filteredRes.ok()).toBeTruthy();
    const expected = ((await filteredRes.json()) as RegistryPatient[]).length;
    expect(expected).toBeGreaterThanOrEqual(1);

    await page.goto('/prosthetics/new/select-patient');
    await expect(page.getByRole('heading', { name: /Вибір пацієнта/ })).toBeVisible({ timeout: 10000 });
    const rows = page.locator('table tbody tr');
    await expect(rows).toHaveCount(patients.length, { timeout: 30000 });

    await page.getByPlaceholder(/пошук пацієнта/i).fill(needle);
    // The query is debounced: the filtered table must match the API answer
    // for the same needle instead of racing the previous result set.
    await expect(rows).toHaveCount(expected, { timeout: 30000 });
    await expect(page.getByRole('cell').filter({ hasText: target }).first()).toBeVisible();
  });
});
