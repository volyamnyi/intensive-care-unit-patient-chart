import { test, expect, type APIRequestContext } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { testUser } from '../../helpers/test-users';
import type { PrescriptionDayPart, PrescriptionItem } from '../../../frontend/src/types/medication';

async function login(api: APIRequestContext, slot: number) {
  const response = await api.post('/api/auth/login', { data: testUser(slot) });
  expect(response.status(), `login slot ${slot}`).toBe(200);
}

test('Лікар → медсестра → свідок → повторне відкриття листка', async ({ page, context, request }) => {
  const errors: string[] = [];
  page.on('pageerror', e => errors.push(e.name));
  page.on('response', r => { if (r.status() >= 500) errors.push(`${r.status()} ${new URL(r.url()).pathname}`); });
  await login(context.request, 1);
  await page.addInitScript(() => localStorage.setItem('auth:session', '1'));
  const created = await context.request.post('/api/prescriptions', { data: { patientId: '10102' } });
  expect(created.status()).toBe(201);
  const { id } = await created.json();
  await page.goto(`/prescriptions/doctor/${id}`);
  const medicine = 'Амоксиклавін 250 mg';
  await page.getByPlaceholder('Препарат').first().fill('Амоксиклавін');
  await page.getByRole('button', { name: new RegExp(medicine) }).first().click();
  await page.getByRole('combobox', { name: 'Спосіб' }).selectOption({ label: 'Пероральний' });
  const added = page.waitForResponse(r => r.url().endsWith('/items') && r.request().method() === 'POST');
  await page.getByRole('button', { name: 'Додати', exact: true }).click();
  expect((await added).status()).toBe(201);
  const row = page.locator('tbody tr', { has: page.getByText(medicine, { exact: true }) });
  await expect(row).toBeVisible();
  const url = `/api/prescriptions/${id}/items`;
  const [item] = await (await context.request.get(url)).json();
  expect(item.medicineCategoryId).toBe(7);
  await row.locator('td[data-item-id] + td').click();
  const editor = row.locator('form input');
  await editor.fill('5mg');
  const planned = page.waitForResponse(r => r.url().endsWith('/plan') && r.request().method() === 'PUT');
  await editor.press('Enter');
  const response = await planned;
  expect(response.status()).toBe(200);
  const dose = `/api/prescriptions/day-parts/${(await response.json()).id}`;
  await login(request, 3);
  expect((await request.post(`${dose}/execute`, { data: { actualDose: '5mg' } })).status()).toBe(400);
  await login(context.request, 3);
  await page.goto(`/prescriptions/nurse/${id}`);
  await expect(row).toContainText('Пероральний');
  await row.getByText('5mg', { exact: true }).click();
  await expect(page.getByText('Пероральний', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Продовжити' }).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog).toContainText('Пероральний');
  const witness = testUser(4);
  await dialog.getByPlaceholder('Логін другої особи').fill(witness.login);
  await dialog.getByPlaceholder('Пароль').fill(witness.password);
  await dialog.getByRole('button', { name: 'Підтвердити' }).click();
  await expect(row.getByText('✓', { exact: true })).toBeVisible();
  await page.reload();
  await expect(row.getByText('✓', { exact: true })).toBeVisible();
  await login(context.request, 1);
  await page.goto('/prescriptions/antibiotics');
  await page.getByLabel('Виберіть пацієнта').fill('10102');
  await page.getByRole('button', { name: /ID 10102/ }).click();
  const report = page.getByRole('table');
  await expect(report).toContainText(medicine);
  await expect(report).toContainText('Пероральний');
  await expect(report).toContainText('5mg × 1');
  await expect(page.locator('[data-slot="chart"] svg.recharts-surface')).toHaveCount(4);
  const snapshot = await (await context.request.get(`/api/prescriptions/${id}/antibiotics`)).json();
  const day = snapshot.cells[0].day;
  await page.getByRole('button', { name: 'Вибраний період' }).click();
  const dates = page.locator('input[type=date]');
  await dates.first().fill('2000-01-01');
  await dates.last().fill('2000-01-02');
  await expect(page.getByText('За цей період немає підтверджених призначень антибіотиків.')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Експорт Excel' })).toBeDisabled();
  await dates.last().fill(day);
  await dates.first().fill(day);
  await expect(report).toContainText('5mg × 1');
  const download = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Експорт Excel' }).click();
  const file = await download;
  expect(file.suggestedFilename()).toContain(day + '_' + day + '.xlsx');
  expect(await file.failure()).toBeNull();
  await file.saveAs(test.info().outputPath('antibiotics.xlsx'));
  await page.getByRole('button', { name: 'Змінити пацієнта' }).click();
  await expect(report).toHaveCount(0);
  await login(request, 6);
  await expect.poll(async () => {
    const events = await request.get('/api/audit/events', {
      params: { module: 'medication', action: 'medication.dose.execute', targetId: dose.split('/').pop()! },
    });
    expect(events.status()).toBe(200);
    return (await events.json()).content.length;
  }, { timeout: 15000 }).toBe(1);
  expect(errors).toEqual([]);
});

test('Усі HTTP-операції ЛЛП зі звіркою проти матриці доступів', async ({ request, context, playwright, baseURL }) => {
  const doctor = request;
  const nurse = context.request;
  const admin = await playwright.request.newContext({ baseURL });
  await login(doctor, 1);
  await login(nurse, 3);
  await login(admin, 6);
  const covered = new Set<string>();
  const normalize = (path: string) => path.split('?')[0]
    .replace(/\/(?:[a-f0-9-]{36}|\d+|\{\w+\})(?=\/|$)/gi, '/{}');
  const expected = readFileSync('../docs/Access-Matrix.md', 'utf8').split(/\r?\n/)
    .filter(line => line.startsWith('| `medication-sheet` |') && line.includes('`/api/'))
    .map(line => {
      const [, , , method, route] = line.split('|').map(s => s.replaceAll('`', '').trim());
      return `${method} ${normalize(route)}`;
    });
  async function call(api: APIRequestContext, method: string, path: string, data?: object) {
    const route = `/api${path}`;
    const key = `${method} ${normalize(route)}`;
    const res = data instanceof FormData
      ? await api.fetch(route, { method, multipart: data })
      : await api.fetch(route, { method, data });
    expect(res.status(), key).toBeGreaterThanOrEqual(200);
    expect(res.status(), key).toBeLessThan(300);
    covered.add(key);
    const body = await res.body();
    if (body.length === 0) return null;
    if (res.headers()['content-type']?.includes('json')) return res.json();
    return body;
  }
  const rx = '/prescriptions';
  const catalog = '/admin/drug-interactions';
  const dataset = { drugs: [
    { id: 1, atc_code: 'N02BE01', generic_en: 'Paracetamol', ukrainian_raw: 'Парацетамол',
      confidence: 0.99, drug_interactions: [{ id: 1, atc_code: 'M01AE01', severity: 'high',
        interaction: 'Тестова взаємодія', interaction_id: 'LAB-01' }] },
    { id: 2, atc_code: 'M01AE01', generic_en: 'Ibuprofen', ukrainian_raw: 'Ібупрофен',
      confidence: 0.98, drug_interactions: [] },
  ] };
  const upload = new FormData();
  upload.append('file', new Blob([JSON.stringify(dataset)], { type: 'application/json' }), 'lab.json');
  await call(admin, 'POST', `${catalog}/import`, upload);
  expect((await call(admin, 'GET', catalog)).summary).toMatchObject({ drugs: 2, interactions: 1 });
  await admin.dispose();
  expect((await nurse.post('/api/prescriptions', { data: { patientId: '10101' } })).status()).toBe(403);
  const { id } = await call(doctor, 'POST', rx, { patientId: '10101' });
  const list = `${rx}/${id}`;
  expect(await call(doctor, 'GET', `${rx}?patientId=10101`)).toContainEqual(expect.objectContaining({ id }));
  expect((await call(nurse, 'GET', list)).id).toBe(id);
  const medicineName = 'Німезид 100 mg';
  expect((await call(doctor, 'GET', `${rx}/medicine-catalog?keyword=Німезид`)).length).toBeGreaterThan(0);
  const items = `${list}/items`;
  for (const medicineMethod of [undefined, ' ', 'IV']) {
    expect((await doctor.post(`/api${items}`, { data: { medicineName, medicineMethod } })).status()).toBe(400);
  }
  const item = await call(doctor, 'POST', items, { medicineName, medicineMethod: 'Пероральний' });
  expect(item.medicineMethod).toBe('Пероральний');
  expect(item.medicineCategoryId).toBe(5);
  expect((await call(doctor, 'GET', `${list}/antibiotics`)).cells).toEqual([]);
  const readParts = async () => {
    const rows: PrescriptionItem[] = await call(doctor, 'GET', items);
    return rows.find(i => i.id === item.id)!.dayParts!;
  };
  const parts = await readParts();
  const day = parts.map(p => p.dayDate!).sort()[0];
  const [first, second] = parts.filter(p => p.dayDate === day);
  const days = `${rx}/items/${item.id}/days`;
  const extended = await call(doctor, 'POST', days);
  expect(extended.dayParts).toHaveLength(parts.length + 4);
  const extra = extended.dayParts.find((p: PrescriptionDayPart) => !parts.some(old => old.dayId === p.dayId));
  await call(doctor, 'DELETE', `${days}/${extra.dayId}`);
  expect(await readParts()).toHaveLength(parts.length);
  const a = `${rx}/day-parts/${first.id}`;
  const b = `${rx}/day-parts/${second.id}`;
  const plan = { dose: '5mg' };
  await call(doctor, 'PUT', `${a}/plan`, plan);
  expect((await call(doctor, 'PUT', `${a}/cancel`)).isPlannedFinished).toBe(true);
  expect((await call(doctor, 'PUT', `${a}/replan`)).isPlannedFinished).toBe(false);
  expect((await call(doctor, 'PUT', `${a}/cancel-assignment`)).isPlanned).toBe(false);
  for (const part of [a, b]) await call(doctor, 'PUT', `${part}/plan`, plan);
  await call(nurse, 'POST', `${a}/execute`, { actualDose: plan.dose });
  await call(nurse, 'PUT', `${b}/complete`, { actualDose: plan.dose });
  const executed = (await readParts()).filter(p => p.isCompleted);
  expect(executed).toHaveLength(2);
  const fact = executed.find(p => p.id === first.id)!;
  const correction = `${rx}/executions/${fact.executionId}/actual-time`;
  const change = { version: fact.executionVersion, reason: 'Тест часу', administeredAt: `${day}T00:00:00` };
  await call(doctor, 'PUT', correction, change);
  expect((await doctor.put(`/api${correction}`, { data: change })).status()).toBe(409);
  expect((await readParts()).find(p => p.id === first.id)?.administeredAt).toBe(change.administeredAt);

  const vitals = '/vital-signs';
  const query = `?prescriptionListId=${id}`;
  const grid = await call(nurse, 'POST', `${vitals}/grid${query}`);
  expect(grid).toHaveLength(21);
  expect(await call(doctor, 'GET', `${vitals}${query}`)).toHaveLength(21);
  const dayId = grid[0].id;
  const { period, id: entryId } = grid[0].entries[0];
  await call(nurse, 'POST', vitals, { dayId, period, pulse: 77 });
  await call(nurse, 'PUT', `${vitals}/entries/${entryId}`, { pulse: 78 });
  await call(nurse, 'PUT', `${vitals}/cells?dayId=${dayId}&period=${period}`, { pulse: 79 });
  const entries = await call(doctor, 'GET', `${vitals}/days/${dayId}/entries`);
  expect(entries).toHaveLength(4);
  expect(entries).toContainEqual(expect.objectContaining({ id: entryId, pulse: 79 }));
  expect(await call(doctor, 'GET', `${vitals}/grid${query}`)).toHaveLength(21);
  for (const [medicineName, medicineAtcCode] of [['Paracetamol 500 mg', 'N02BE01'], ['Ibuprofen 200 mg', 'M01AE01']]) {
    const added = await call(doctor, 'POST', items, { medicineName, medicineMethod: 'Пероральний', medicineAtcCode });
    const rows: PrescriptionItem[] = await call(doctor, 'GET', items);
    const part = rows.find(i => i.id === added.id)!.dayParts!.find(p => p.dayDate === day)!;
    await call(doctor, 'PUT', `${rx}/day-parts/${part.id}/plan`, plan);
  }
  const alerts = await call(doctor, 'GET', `${list}/interactions`);
  expect(alerts.warnings[0].interactions[0].severity).toBe('high');
  await call(doctor, 'GET', `${list}/pdf/info`);
  for (const [path, signature] of [['document', '%PDF-'], ['pages/0', '%PDF-'], ['file', 'PK']]) {
    const bytes = await call(doctor, 'POST', `${list}/pdf/${path}`);
    expect(bytes.subarray(0, signature.length).toString('ascii')).toBe(signature);
  }
  const unused = await call(doctor, 'POST', items, { medicineName: 'Test', medicineMethod: 'Пероральний' });
  await call(doctor, 'DELETE', `${rx}/items/${unused.id}`);
  expect((await call(doctor, 'POST', `${list}/close`)).status).toBe('Finished');
  expect((await doctor.post(`/api${items}`, { data: { medicineName, medicineMethod: 'Пероральний' } })).status()).toBe(422);
  await call(doctor, 'DELETE', list);
  expect(await call(doctor, 'GET', `${rx}?patientId=10101`)).toHaveLength(0);
  expect([...covered].sort()).toEqual(expected.sort());
  console.log(`LLP HTTP: ${covered.size}/${expected.length}`);
});
