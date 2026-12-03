import { test, expect, type Page } from '@playwright/test';

// All identities and evidence below are synthetic. No backend, MIS or LDAP is contacted.
const department = '10000000-0000-4000-8000-000000000001';
const handover = '20000000-0000-4000-8000-000000000001';
const snapshot = '30000000-0000-4000-8000-000000000001';

async function isolated(page: Page, mode: 'incoming' | 'outgoing' | 'offline' | 'memo' | 'duty' = 'incoming',
    path = '/shift-handover') {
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
      id: mode === 'outgoing' ? 1 : 2, login: 'synthetic', fullName: 'Synthetic test doctor',
      role: mode === 'memo' ? 'HEAD_OF_DEPARTMENT' : 'DOCTOR',
      email: '', specialityCode: '', specialityName: '', phone: '',
    });
    if (path === '/api/users/me/permissions') return json(['MODULE_ICU_ACCESS', 'PATIENT_VIEW']);
    if (path === '/api/patients') return json([{
      id: 900001, fullName: 'Синтетичний Пацієнт', departmentId: 19,
    }]);
    if (path === '/api/handovers/departments') return json([{ id: department,
      name: 'Хірургія', parentName: null, member: true, misDepartmentId: 19,
      managesAssignments: mode === 'incoming', activeEpisodes: 1, lastHandoverDate: null }]);
    if (path === `/api/handovers/departments/${department}/doctors`) return json([{
      userId: mode === 'outgoing' ? 1 : 2, login: 'synthetic', fullName: 'Synthetic test doctor',
      managesAssignments: mode === 'outgoing',
    }]);
    if (path === `/api/handovers/departments/${department}/prescription-lists`) return json([{
      listId: '60000000-0000-4000-8000-000000000001', patientId: 900001, patientName: 'Синтетичний Пацієнт',
      departmentId: 19, hospitalizationId: null, documentName: 'Листок', status: 'Saved', version: 1, itemCount: 1,
    }]);
    if (path === '/api/handovers/current') {
      if (mode === 'offline') return json({ code: 'HANDOVER_SOURCES_UNAVAILABLE', message: 'Synthetic outage' }, 503);
      return json({
        handover: { handover: { id: handover, revision: 2, version: 7, status: 'AWAITING_ACCEPTANCE' },
          departmentId: department, incomingDate: '2026-11-27', outgoingDoctorId: 1, incomingDoctorId: 2,
          originalIncomingDoctorId: 2, assignmentEpoch: 0, noShow: false, summary: 'Synthetic shift summary', noIssues: false },
        role: mode === 'memo' ? 'HEAD_OF_DEPARTMENT' : 'DOCTOR', shift: { date: '2026-11-27' }, noImplicitCreation: true,
        progress: { allowedActions: mode === 'incoming' ? ['REVIEW', 'RETURN'] : ['WITHDRAW', 'NO_SHOW'],
          blockingReasons: [{ code: 'HANDOVER_REVIEW_REQUIRED', message: 'Synthetic review required' }],
          pendingSourceChanges: 0,
          reviewProgress: { totalCards: 1, reviewedCards: 0, unreviewedCards: 1, sourceAcknowledged: false },
          dataFreshness: { status: 'UNVERIFIED', manual: true, sourceType: 'MANUAL_FALLBACK',
            contentVersion: 0, sourceRevision: null, sourceAttestationId: null, attestedAt: null, frozenAt: null,
            note: 'Synthetic unavailable source coverage' } },
      });
    }
    if (path === `/api/handovers/${handover}/ppr`) return json({
      handoverId: handover, revision: 2, departmentId: department, frozen: true,
      frozenAt: '2026-11-27T07:00:00Z',
      patients: [{ patientId: 900001, patientName: 'Синтетичний Пацієнт', active: true,
        comment: 'Синтетичний ППР', version: 1, changedAt: '2026-11-27T07:05:00Z',
        changedBy: 1, changedByRole: 'DOCTOR' }],
    });
    if (path === `/api/handovers/departments/${department}/ppr/900001/history`) return json([{
      id: 'ppr-event-1', departmentId: department, patientId: 900001, version: 1, eventType: 'SET',
      oldActive: false, newActive: true, oldComment: null, newComment: 'Старий',
      actorId: 1, actorRole: 'DOCTOR', occurredAt: '2026-11-27T07:05:00Z',
    }, {
      id: 'ppr-event-2', departmentId: department, patientId: 900001, version: 2, eventType: 'EDIT',
      oldActive: true, newActive: true, oldComment: 'Старий', newComment: 'Новий',
      actorId: 1, actorRole: 'DOCTOR', occurredAt: '2026-11-27T07:06:00Z',
    }]);
    if (path === '/api/handovers' && method === 'GET') return json({ items: [], total: 0, page: 0, size: 20 });
    if (path === `/api/handovers/departments/${department}/calendar`) return json({
      departmentId: department, zone: 'Europe/Kyiv', serverNow: '2026-11-27T07:00:00Z',
      currentDate: '2026-11-27', nextBoundary: '2026-11-28T07:00:00Z',
      from: '2026-11-26', to: '2026-12-04',
      days: [{
        date: '2026-11-27', startAt: '2026-11-27T07:00:00Z', endAt: '2026-11-28T07:00:00Z',
        handoverId: handover, revision: 2, version: 7, assignmentEpoch: 0, status: 'AWAITING_ACCEPTANCE',
        outgoing: { assignedDoctorId: 1, assignedDoctorName: 'Synthetic outgoing', confirmedActorId: 1,
          confirmedActorName: 'Synthetic outgoing', confirmedAt: '2026-11-27T07:05:00Z', active: true,
          version: 1, canConfirm: false, blockedReason: 'NOT_ASSIGNED' },
        incoming: mode === 'duty'
          ? { assignedDoctorId: 2, assignedDoctorName: 'Synthetic test doctor', confirmedActorId: null,
            confirmedActorName: null, confirmedAt: null, active: false, version: 0, canConfirm: true,
            blockedReason: null }
          : { assignedDoctorId: 2, assignedDoctorName: 'Synthetic test doctor', confirmedActorId: null,
            confirmedActorName: null, confirmedAt: null, active: false, version: 0, canConfirm: false,
            blockedReason: 'WINDOW_CLOSED' },
        allowedActions: [], blockingReasons: [],
      }],
    });
    if (path.endsWith('/confirmation') && path.includes('/duty/') && method === 'POST') {
      mutations.push({ path, body: route.request().postDataJSON() });
      return json({ departmentId: department, date: '2026-11-27', side: 'INCOMING', actorId: 2,
        actorRole: 'DOCTOR', confirmedAt: '2026-11-27T07:10:00Z', version: 1, active: true,
        correctedBy: null, correctedAt: null, correctionReason: null });
    }
    if (path.endsWith('/amendments') || path.endsWith('/reports')) return json({ items: [], total: 0, page: 0, size: 20 });
    if (path.endsWith('/acceptance-brief')) return json(mode === 'memo' ? {
      specialAttentionPatients: ['Пацієнт № 900001'],
      unresolvedProblems: ['Пацієнт № 900001: синтетичне невирішене питання'],
      incompleteOrders: ['Пацієнт № 900001: контроль ефекту'],
      nextShiftTasks: ['Перевірити синтетичний результат'],
      monitoringPatients: ['Пацієнт № 900001'],
      plannedEvacuations: ['Пацієнт № 900001 · 2026-11-29'],
    } : { specialAttentionPatients: [], unresolvedProblems: [], incompleteOrders: [],
      nextShiftTasks: [], monitoringPatients: [], plannedEvacuations: [] });
    if (path.endsWith('/no-show/escalations')) return json(mode === 'memo' ? [{
      id: '50000000-0000-4000-8000-000000000001', revision: 2, expectedDoctorId: 2, authorId: 1,
      recipientUserId: 9, status: 'PENDING', reason: 'Синтетичне неприбуття',
      createdAt: '2026-11-28T08:00:00Z', acknowledgedAt: null, acknowledgedBy: null,
    }] : []);
    if (path.endsWith('/revisions/2/patients')) return json([{
      id: snapshot, prescriptionListId: '60000000-0000-4000-8000-000000000001',
      prescriptionDocumentName: 'Листок', prescriptionStatus: 'Saved',
      prescriptionSnapshot: JSON.stringify([{ medicineName: 'Морфін', method: 'В/В', regime: '10 мг 4 р/д', status: 'Active' }]),
      patientId: 900001, patientName: 'Синтетичний Пацієнт',
      hospitalizationId: null, ward: null, bed: null, inclusionReason: mode === 'memo' ? 'PPR' : 'MANUAL',
      content: mode === 'memo' ? {
        state: 'Синтетичний стан', unresolved: 'Синтетичне невирішене питання', next: 'Синтетична наступна дія',
        attentionApplicability: 'APPLICABLE', unscheduledApplicability: 'APPLICABLE',
        consultationsApplicability: 'APPLICABLE', proceduresApplicability: 'APPLICABLE',
        unscheduledOrders: JSON.stringify([{ order: 'Синтетичний препарат', reason: 'Синтетична причина',
          prescribedAt: '2026-11-28T10:00', followUp: 'Контроль ефекту', owner: 'Лікар' }]),
        consultationRecords: JSON.stringify([{ urgency: 'URGENT', requestedAt: '2026-11-28T10:00',
          result: 'Синтетичний результат', resultStatus: 'RECEIVED', nextAction: 'Перевірити результат',
          responsible: 'Лікар' }]),
        procedureRecords: JSON.stringify([{ type: 'DRESSING', performedAt: '2026-11-28T11:00',
          result: 'Синтетична перев’язка', nextReviewAt: '2026-11-29T09:00', responsible: 'Медична сестра' }]),
      } : { state: 'Synthetic patient state' }, reviewed: false,
    }]);
    if (path.includes('/reviews/') && method === 'PUT') {
      mutations.push({ path, body: route.request().postDataJSON() });
      return json({ id: handover, revision: 2, version: 8, status: 'AWAITING_ACCEPTANCE' });
    }
    unexpected.push(method + ' ' + path);
    return json({ code: 'UNEXPECTED_SYNTHETIC_REQUEST' }, 500);
  });
  await page.goto(path);
  await expect(page.getByRole('heading', { name: 'Передача зміни', exact: true })).toBeVisible();
  return { unexpected, mutations };
}

test('deep link from the prescription list opens the mapped department without extra clicks', async ({ page }) => {
  const { unexpected, mutations } = await isolated(page, 'incoming', `/shift-handover?department=${department}`);
  await expect(page.getByLabel('Відділення')).toHaveValue(department);
  await expect(page.getByText('Synthetic shift summary', { exact: false }).first()).toBeVisible();
  await expect(page.getByRole('option', { name: 'Пацієнт № 900001 — Синтетичний Пацієнт' })).toBeAttached();
  expect(mutations).toHaveLength(0);
  expect(unexpected).toEqual([]);
});

test('personal review is explicit, exact-versioned and independent of opening/filtering', async ({ page }) => {
  const { unexpected, mutations } = await isolated(page);
  expect(mutations).toHaveLength(0);
  await page.getByLabel('Відділення').selectOption(department);
  await page.getByRole('button', { name: 'Завантажити', exact: true }).click();
  await expect(page.getByText('Synthetic shift summary', { exact: false }).first()).toBeVisible();
  await expect(page.getByRole('button', { name: 'Зміну прийняв', exact: true })).toHaveCount(0);
  await page.getByRole('button', { name: 'Завантажити картки', exact: true }).click();
  await page.locator('summary').filter({ hasText: 'Пацієнт № 900001' }).click();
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
  const summary = page.locator('summary').filter({ hasText: 'Пацієнт № 900001' });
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
  await expect(page.getByRole('button', { name: 'Зафіксувати неприбуття' })).toBeVisible();
  const width = await page.evaluate(() => ({ document: document.documentElement.scrollWidth, viewport: innerWidth }));
  expect(width.document).toBeLessThanOrEqual(width.viewport + 1);
  expect(unexpected).toEqual([]);
});

test('acceptance asks the blocking question and «Ні» sends no duty mutation', async ({ page }) => {
  const { unexpected, mutations } = await isolated(page, 'duty');
  await expect(page.getByTestId('duty-cell-INCOMING-2026-11-27')).toBeVisible();
  await expect(page.getByRole('columnheader', { name: 'Зміну здав' })).toBeVisible();
  await expect(page.getByRole('columnheader', { name: 'Зміну прийняв' })).toBeVisible();
  await page.getByRole('button', { name: 'Підтвердити приймання', exact: true }).click();
  await expect(page.getByText('Чи сьогодні точно Ви чергуєте?', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Ні', exact: true }).click();
  await expect(page.getByText('Чи сьогодні точно Ви чергуєте?', { exact: true })).toHaveCount(0);
  expect(mutations).toHaveLength(0);

  await page.getByRole('button', { name: 'Підтвердити приймання', exact: true }).click();
  await page.getByRole('button', { name: 'Так', exact: true }).click();
  await expect.poll(() => mutations.length).toBe(1);
  expect(mutations[0].path).toBe(`/api/handovers/departments/${department}/duty/2026-11-27/INCOMING/confirmation`);
  expect(mutations[0].body).toMatchObject({ expectedVersion: 0 });
  expect(mutations[0].body.requestKey).toEqual(expect.any(String));
  expect(unexpected).toEqual([]);
});

test('handover PPR projection is read-only and keeps frozen old/new history', async ({ page }) => {
  const { unexpected } = await isolated(page, 'incoming', `/shift-handover?department=${department}`);
  await expect(page.getByText('ППР пацієнтів у передачі')).toBeVisible();
  await expect(page.getByText('Стан на момент передавання')).toBeVisible();
  await expect(page.getByText('Синтетичний ППР')).toBeVisible();
  await page.getByRole('button', { name: 'Історія', exact: true }).click();
  await expect(page.getByText('2. Редагування коментаря')).toBeVisible();
  await expect(page.getByText('«Старий» → «Новий»')).toBeVisible();
  expect(unexpected).toEqual([]);
});

test('full memo surfaces structured sections, no-show escalation and acceptance brief', async ({ page }) => {
  const { unexpected } = await isolated(page, 'memo');
  await page.getByLabel('Відділення').selectOption(department);
  await page.getByRole('button', { name: 'Завантажити', exact: true }).click();
  await expect(page.getByText('Synthetic shift summary', { exact: false }).first()).toBeVisible();

  await expect(page.getByText('Що має знати приймаючий', { exact: true })).toBeVisible();
  await expect(page.getByText('Пацієнти особливої уваги', { exact: true })).toBeVisible();
  await expect(page.getByText('Інформування завідувача про неприбуття', { exact: true })).toBeVisible();
  await expect(page.getByText(/Очікує підтвердження завідувача/)).toBeVisible();

  await page.getByRole('button', { name: 'Завантажити картки', exact: true }).click();
  await page.getByText(/Пацієнт № 900001 — Синтетичний Пацієнт · Не переглянуто/).click();
  await expect(page.getByText(/Пацієнт № 900001 — Синтетичний Пацієнт/).first()).toBeVisible();
  await expect(page.getByText('2.2 Позапланові призначення', { exact: true })).toBeVisible();
  await expect(page.getByText('2.3 Консультації та обстеження', { exact: true })).toBeVisible();
  await expect(page.getByText('2.4 Процедури та перев’язки', { exact: true })).toBeVisible();
  await expect(page.getByText('Синтетичний препарат', { exact: false })).toBeVisible();
  expect(unexpected).toEqual([]);
});
