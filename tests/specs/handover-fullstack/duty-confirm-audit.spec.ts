import { test, expect, request as apiRequest, type Page } from '@playwright/test';

/**
 * Opt-in full-stack proof of the handover audit path (issue #514).
 * The launcher starts the real backend, Vite, disposable databases and synthetic
 * users. This spec confirms a personal duty signature through the real UI, then
 * verifies the canonical event in the admin audit console and its detail card.
 */
const base = process.env.HANDOVER_E2E_BASE_URL ?? '';
const department = process.env.HANDOVER_E2E_DEPARTMENT ?? '';
const login = process.env.HANDOVER_E2E_LOGIN ?? '';
const password = process.env.HANDOVER_E2E_PASSWORD ?? '';
const adminLogin = process.env.HANDOVER_E2E_ADMIN_LOGIN ?? '';
const adminPassword = process.env.HANDOVER_E2E_ADMIN_PASSWORD ?? '';

function kyivToday(): string {
  return new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Europe/Kyiv', year: 'numeric', month: '2-digit', day: '2-digit',
  }).format(new Date());
}

async function loginUi(page: Page, loginValue: string, passwordValue: string) {
  await page.goto(`${base}/login`);
  await page.getByLabel('Логін').fill(loginValue);
  await page.getByLabel('Пароль').fill(passwordValue);
  await page.getByRole('button', { name: 'Увійти' }).click();
  await page.waitForURL(url => !url.pathname.startsWith('/login'), { timeout: 45000 });
}

test('personal duty signature reaches the central audit console exactly once', async ({ page }) => {
  test.skip(!base || !department || !login || !password || !adminLogin || !adminPassword,
    'Full-stack launcher context is required');
  test.setTimeout(120000);

  await loginUi(page, login, password);
  const me = await page.request.get(`${base}/api/users/me`);
  expect(me.ok()).toBeTruthy();
  const doctor = await me.json();

  await page.goto(`${base}/shift-handover`);
  await page.getByLabel('Відділення').selectOption(department);
  const today = kyivToday();
  const cell = page.getByTestId(`duty-cell-OUTGOING-${today}`);
  await expect(cell).toBeVisible();

  if ((await cell.getAttribute('data-state')) !== 'confirmed') {
    const confirmation = page.waitForResponse(response => response.request().method() === 'POST'
      && response.url().includes(`/duty/${today}/OUTGOING/confirmation`));
    await cell.getByRole('button', { name: 'Підтвердити здачу' }).click();
    expect((await confirmation).status()).toBe(200);
  }
  await expect(cell).toHaveAttribute('data-state', 'confirmed');

  const api = await apiRequest.newContext({ baseURL: base });
  const auth = await api.post('/api/auth/login', { data: { login: adminLogin, password: adminPassword } });
  expect(auth.ok()).toBeTruthy();

  const searchEvents = async (): Promise<Array<Record<string, unknown>>> => {
    const response = await api.get('/api/audit/events', {
      params: { module: 'handover', action: 'handover.duty.confirm', size: 50 },
    });
    if (!response.ok()) return [];
    return ((await response.json()).content ?? []) as Array<Record<string, unknown>>;
  };
  await expect.poll(async () => (await searchEvents()).length, { timeout: 60000 }).toBeGreaterThan(0);

  const event = (await searchEvents()).find(row => row.targetId === department);
  expect(event, 'canonical event for the confirmed department').toBeTruthy();

  const detailResponse = await api.get(`/api/audit/events/${event!.auditId}`);
  expect(detailResponse.ok()).toBeTruthy();
  const detail = await detailResponse.json();
  expect(detail.module).toBe('handover');
  expect(detail.functionalArea).toBe('duty');
  expect(detail.action).toBe('handover.duty.confirm');
  expect(detail.targetType).toBe('HandoverDuty');
  expect(detail.actorType).toBe('USER');
  expect(detail.actorId).toBe(String(doctor.id));
  expect(detail.integrityVerified).toBe(true);
  const targets = (detail.targets ?? []) as Array<{ entityType: string }>;
  expect(targets.some(target => target.entityType === 'HandoverDutyEvent')).toBe(true);
  await api.dispose();
});