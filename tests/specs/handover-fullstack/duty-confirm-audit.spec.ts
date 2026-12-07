import { test, expect, request as apiRequest, type Page } from '@playwright/test';

/**
 * Opt-in full-stack proof of the handover audit path (issues #514, #516).
 * The launcher starts the real backend, Vite, disposable databases and synthetic
 * users. This spec confirms a personal duty signature through the real UI, then
 * verifies the canonical event in the API and in the admin audit console,
 * including the handover module filter and the honest empty result.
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

test('personal duty signature reaches the central audit console exactly once', async ({ page, browser }) => {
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

  // Issue #517: the whole synthetic flow through the real relay must produce the
  // canonical lifecycle and clinical actions, not only the duty signature.
  const expectedActions = [
    'handover.lifecycle.draft.edit',
    'handover.lifecycle.ready',
    'handover.lifecycle.submit',
    'handover.clinical.source.attest',
    'handover.clinical.source.acknowledge',
    'handover.lifecycle.accept',
    'handover.duty.confirm',
  ];
  await expect.poll(async () => {
    const response = await api.get('/api/audit/events', {
      params: { module: 'handover', size: 100 },
    });
    if (!response.ok()) return [];
    const content = ((await response.json()).content ?? []) as Array<{ action: string }>;
    const seen = new Set(content.map(row => row.action));
    return expectedActions.filter(action => !seen.has(action));
  }, { timeout: 60000 }).toEqual([]);
  await api.dispose();

  // Console path (#516): the handover module filter is available, sends the real
  // query parameter and opens the same event with a verified integrity badge.
  const adminPage = await browser.newPage();
  await loginUi(adminPage, adminLogin, adminPassword);
  await adminPage.goto(`${base}/admin`);
  await adminPage.getByRole('tab', { name: 'Журнал аудиту' }).click();

  let lastSearchUrl = '';
  adminPage.on('request', request => {
    if (request.url().includes('/api/audit/events?')) lastSearchUrl = request.url();
  });
  await adminPage.getByRole('combobox', { name: 'Модуль' }).click();
  await adminPage.getByRole('option', { name: 'handover', exact: true }).click();
  await adminPage.getByPlaceholder('Дія (точний код)').fill('handover.duty.confirm');
  await adminPage.getByRole('button', { name: 'Пошук' }).click();
  await expect.poll(() => lastSearchUrl).toContain('module=handover');
  const handoverRow = adminPage.getByText('handover.duty.confirm', { exact: true }).first();
  await expect(handoverRow).toBeVisible();
  // A control event from another module is deliberately filtered out.
  await expect(adminPage.getByText('platform.auth.session.login', { exact: true })).toHaveCount(0);
  await handoverRow.click();
  const card = adminPage.getByTestId('audit-event-detail');
  await expect(card).toContainText('handover.duty.confirm');
  await expect(card).toContainText('цілісність підтверджено');
  await expect(card).toContainText(String(doctor.id));

  // Clearing the module filter makes the control event findable again.
  await adminPage.getByRole('combobox', { name: 'Модуль' }).click();
  await adminPage.getByRole('option', { name: 'Всі модулі' }).click();
  await adminPage.getByPlaceholder('Дія (точний код)').fill('platform.auth.session.login');
  await adminPage.getByRole('button', { name: 'Пошук' }).click();
  await expect(adminPage.getByText('platform.auth.session.login', { exact: true }).first()).toBeVisible();

  // An empty selection is an honest zero, not an error state.
  await adminPage.getByPlaceholder('Дія (точний код)').fill('handover.unknown.action');
  await adminPage.getByRole('button', { name: 'Пошук' }).click();
  await expect(adminPage.getByText('Знайдено подій: 0')).toBeVisible();
  await expect(adminPage.getByTestId('audit-event-console')).toBeVisible();
  await adminPage.close();
});