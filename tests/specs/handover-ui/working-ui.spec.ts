import { test, expect, type Page } from '@playwright/test';

// All identities and evidence below are synthetic. No backend, MIS or LDAP is contacted.
const department = '10000000-0000-4000-8000-000000000001';
const handover = '20000000-0000-4000-8000-000000000001';
const snapshot = '30000000-0000-4000-8000-000000000001';

async function isolated(page: Page, mode: 'incoming' | 'outgoing' | 'offline' = 'incoming') {
  const unexpected: string[] = [];
  const mutations: { path: string; body: Record<string, unknown> }[] = [];
  await page.addInitScript(() => localStorage.setItem('auth:session', '1'));
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (!url.pathname.startsWith('/api/')) {
      if (url.origin === 'http://127.0.0.1:5189') return route.continue();
      unexpected.push(url.origin + url.pathname);
      return route.abort();
    }
    const path = url.pathname;
    const method = route.request().method();
    const headers = { 'access-control-allow-origin': 'http://127.0.0.1:5189',
      'access-control-allow-credentials': 'true', 'access-control-allow-headers': '*',
      'access-control-allow-methods': 'GET,POST,PUT,PATCH,DELETE,OPTIONS' };
    const json = (data: unknown, status = 200) => route.fulfill({ status, headers, contentType: 'application/json', body: JSON.stringify(data) });
    if (method === 'OPTIONS') return route.fulfill({ status: 204, headers });
    if (path === '/api/users/me') return json({
      id: mode === 'outgoing' ? 1 : 2, login: 'synthetic', fullName: 'Synthetic test doctor', role: 'DOCTOR',
      email: '', specialityCode: '', specialityName: '', phone: '',
    });
    if (path === '/api/users/me/permissions') return json(['MODULE_ICU_ACCESS', 'PATIENT_VIEW']);
    if (path === '/api/handovers/departments') return json([{ id: department,
      name: 'ICU (Інтенсивна терапія)', parentName: 'Хірургія', member: true,
      managesAssignments: mode === 'incoming', activeEpisodes: 1, lastHandoverDate: null }]);
    if (path === `/api/handovers/departments/${department}/doctors`) return json([{
      userId: mode === 'outgoing' ? 1 : 2, login: 'synthetic', fullName: 'Synthetic test doctor',
      managesAssignments: mode === 'outgoing',
    }]);
    if (path === `/api/handovers/departments/${department}/episodes`) return json([{
      episodeId: '40000000-0000-4000-8000-000000000001', patientId: 900001, ward: null, bed: null,
      status: 'ACTIVE', version: 1,
    }]);
    if (path === '/api/handovers/current') {
      if (mode === 'offline') return json({ code: 'HANDOVER_SOURCES_UNAVAILABLE', message: 'Synthetic outage' }, 503);
      return json({
        handover: { handover: { id: handover, revision: 2, version: 7, status: 'AWAITING_ACCEPTANCE' },
          departmentId: department, incomingDate: '2026-11-27', outgoingDoctorId: 1, incomingDoctorId: 2,
          originalIncomingDoctorId: 2, assignmentEpoch: 0, noShow: false, summary: 'Synthetic shift summary', noIssues: false },
        role: 'DOCTOR', shift: { date: '2026-11-27' }, noImplicitCreation: true,
        progress: { allowedActions: mode === 'incoming' ? ['REVIEW', 'RETURN'] : ['WITHDRAW', 'NO_SHOW'],
          blockingReasons: [{ code: 'HANDOVER_REVIEW_REQUIRED', message: 'Synthetic review required' }],
          pendingSourceChanges: 0,
          reviewProgress: { totalCards: 1, reviewedCards: 0, unreviewedCards: 1, sourceAcknowledged: false },
          dataFreshness: { status: 'UNVERIFIED', manual: true, sourceType: 'MANUAL_FALLBACK',
            contentVersion: 0, sourceRevision: null, sourceAttestationId: null, attestedAt: null, frozenAt: null,
            note: 'Synthetic unavailable source coverage' } },
      });
    }
    if (path === '/api/handovers' && method === 'GET') return json({ items: [], total: 0, page: 0, size: 20 });
    if (path.endsWith('/amendments') || path.endsWith('/reports')) return json({ items: [], total: 0, page: 0, size: 20 });
    if (path.endsWith('/revisions/2/patients')) return json([{
      id: snapshot, episodeId: '40000000-0000-4000-8000-000000000001', patientId: 900001,
      hospitalizationId: null, ward: null, bed: null, inclusionReason: 'MANUAL',
      content: { state: 'Synthetic patient state' }, reviewed: false,
    }]);
    if (path.includes('/reviews/') && method === 'PUT') {
      mutations.push({ path, body: route.request().postDataJSON() });
      return json({ id: handover, revision: 2, version: 8, status: 'AWAITING_ACCEPTANCE' });
    }
    unexpected.push(method + ' ' + path);
    return json({ code: 'UNEXPECTED_SYNTHETIC_REQUEST' }, 500);
  });
  await page.goto('/shift-handover');
  await expect(page.getByRole('heading', { name: 'Передача зміни', exact: true })).toBeVisible();
  return { unexpected, mutations };
}

test('personal review is explicit, exact-versioned and independent of opening/filtering', async ({ page }) => {
  const { unexpected, mutations } = await isolated(page);
  expect(mutations).toHaveLength(0);
  await page.getByLabel('Відділення').selectOption(department);
  await page.getByRole('button', { name: 'Завантажити', exact: true }).click();
  await expect(page.getByText('Synthetic shift summary', { exact: false }).first()).toBeVisible();
  await expect(page.getByRole('button', { name: 'Зміну прийняв', exact: true })).toHaveCount(0);
  await page.getByRole('button', { name: 'Завантажити картки', exact: true }).click();
  await page.getByText('Пацієнт ID 900001', { exact: false }).click();
  await expect(page.getByText('Synthetic patient state', { exact: true })).toBeVisible();
  expect(mutations).toHaveLength(0);
  await page.getByRole('button', { name: 'Особисто переглянув картку' }).click();
  await expect.poll(() => mutations.length).toBe(1);
  expect(mutations[0].path).toBe(`/api/handovers/${handover}/reviews/${snapshot}`);
  expect(mutations[0].body).toMatchObject({ expectedVersion: 7, revision: 2 });
  expect(mutations[0].body.requestKey).toEqual(expect.any(String));
  expect(unexpected).toEqual([]);
});

test('unavailable backend is not rendered as clinical all-clear', async ({ page }) => {
  const { unexpected, mutations } = await isolated(page, 'offline');
  await page.getByLabel('Відділення').selectOption(department);
  await page.getByRole('button', { name: 'Завантажити', exact: true }).click();
  await expect(page.getByText('Synthetic outage', { exact: true })).toBeVisible();
  await expect(page.getByText('Стан передачі недоступний', { exact: true })).toBeVisible();
  await expect(page.getByText('Немає поточної передачі', { exact: true })).toHaveCount(0);
  expect(mutations).toHaveLength(0);
  expect(unexpected).toEqual([]);
});

test('keyboard-only load opens a card and can start an explicit personal review', async ({ page }) => {
  const { unexpected, mutations } = await isolated(page);
  await page.getByLabel('Відділення').focus();
  await expect(page.getByLabel('Відділення')).toHaveValue(department);
  await page.getByRole('button', { name: 'Завантажити', exact: true }).focus();
  await page.keyboard.press('Enter');
  await expect(page.getByText('Synthetic shift summary', { exact: false }).first()).toBeVisible();
  const cards = page.getByRole('button', { name: 'Завантажити картки', exact: true });
  await cards.focus();
  await page.keyboard.press('Enter');
  const summary = page.getByText('Пацієнт ID 900001', { exact: false });
  await summary.focus();
  await page.keyboard.press('Enter');
  const review = page.getByRole('button', { name: 'Особисто переглянув картку' });
  await review.focus();
  await expect(review).toBeFocused();
  await expect(review).toHaveAccessibleName('Особисто переглянув картку');
  expect(mutations).toHaveLength(0);
  expect(unexpected).toEqual([]);
});

test('load errors are announced in an alert and the user can retry', async ({ page }) => {
  const { unexpected } = await isolated(page, 'offline');
  await page.getByLabel('Відділення').selectOption(department);
  await page.getByRole('button', { name: 'Завантажити', exact: true }).click();
  const alert = page.getByRole('alert').filter({ hasText: 'Synthetic outage' });
  await expect(alert).toBeVisible();
  await expect(page.getByRole('button', { name: 'Завантажити', exact: true })).toBeEnabled();
  await expect(page.getByText('Стан передачі недоступний', { exact: true })).toBeVisible();
  expect(unexpected, JSON.stringify(unexpected)).toEqual([]);
});

test('zoom-equivalent 640px viewport keeps controls reachable without overflow', async ({ page }) => {
  await page.setViewportSize({ width: 640, height: 720 });
  const { unexpected } = await isolated(page);
  await page.getByLabel('Відділення').selectOption(department);
  await page.getByRole('button', { name: 'Завантажити', exact: true }).click();
  await expect(page.getByRole('button', { name: 'Завантажити картки', exact: true })).toBeVisible();
  const width = await page.evaluate(() => ({ document: document.documentElement.scrollWidth, viewport: innerWidth }));
  expect(width.document).toBeLessThanOrEqual(width.viewport + 1);
  expect(unexpected).toEqual([]);
});

test('mobile view preserves read controls and has no document-level overflow', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 800 });
  const { unexpected } = await isolated(page, 'outgoing');
  await page.getByLabel('Відділення').selectOption(department);
  await page.getByRole('button', { name: 'Завантажити', exact: true }).click();
  await expect(page.getByRole('button', { name: 'Зафіксувати NO_SHOW' })).toBeVisible();
  const width = await page.evaluate(() => ({ document: document.documentElement.scrollWidth, viewport: innerWidth }));
  expect(width.document).toBeLessThanOrEqual(width.viewport + 1);
  expect(unexpected).toEqual([]);
});
