import { randomUUID } from 'node:crypto';
import { mkdirSync, statSync } from 'node:fs';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import { expect, test, type Page } from '@playwright/test';
import {
  ADMIN,
  DOCTOR1,
  DOCTOR2,
  EQUIPMENT_API,
  apiLogin,
  catalog,
  createCheck,
  equipmentEnabled,
  equipmentHeaders,
  history,
  openAs,
  roomsOf,
  setPersonalAccess,
  uiLogin,
  type CatalogItem,
} from '../../helpers/equipment';

test.describe.configure({ mode: 'serial' });

const RUN = Date.now();
const NOTE = `Синтетична несправність EQ-538: не тримає фіксацію ${RUN}`;
const CONFLICT_NOTE = `Синтетична конфліктна нотатка EQ-538 ${RUN}`;
const REASON = `Синтетичне виправлення EQ-538 ${RUN}`;
const CONFLICT_REASON = `Синтетичний конфліктний редактор EQ-538 ${RUN}`;

async function answerRoom(
  page: Page,
  items: CatalogItem[],
  faultItemId: number | null,
  note: string,
): Promise<void> {
  const rows = page.locator('.eq-item');
  for (const [index, item] of items.entries()) {
    const row = rows.nth(index);
    await row.getByLabel(item.id === faultItemId ? 'Ні, несправне' : 'Так, справне').check();
  }
  if (faultItemId !== null) {
    const index = items.findIndex((item) => item.id === faultItemId);
    const row = rows.nth(index);
    await row.getByRole('button', { name: 'Додати опис несправності' }).click();
    await row.getByLabel('Опис несправності', { exact: true }).fill(note);
  }
}

test.describe('equipment checks, journal, corrections and print', () => {
  let enabled = false;
  let adminToken = '';
  let doctor2Token = '';
  let room: { room: number; location: string; items: CatalogItem[] };
  let weeklyId = '';
  let weeklyFaultId = 0;
  const syntheticName = `EQ-538 синтетичне ${Date.now()}`;

  test.beforeAll(async ({ request }) => {
    const admin = await apiLogin(request, ADMIN);
    adminToken = admin.token;
    enabled = await equipmentEnabled(request, adminToken);
    if (!enabled) return;
    doctor2Token = (await apiLogin(request, DOCTOR2)).token;
    await setPersonalAccess(request, adminToken, DOCTOR1.login, 'WORKER');
    await setPersonalAccess(request, adminToken, DOCTOR2.login, 'MANAGER');
    const items = await catalog(request, adminToken);
    room = roomsOf(items).find((candidate) => candidate.items.length >= 2)
      ?? roomsOf(items)[0];
    weeklyFaultId = room.items[0].id;
  });

  test.afterAll(async ({ request }) => {
    if (!enabled) return;
    await setPersonalAccess(request, adminToken, DOCTOR1.login, 'NONE');
    await setPersonalAccess(request, adminToken, DOCTOR2.login, 'NONE');
  });

  test('a mobile worker saves a weekly fault, survives a catalog change and reloads', async ({ browser, request }) => {
    test.skip(!enabled, 'equipment feature is OFF outside the target branch');

    const worker = await uiLogin(browser, DOCTOR1, {
      viewport: { width: 390, height: 844 },
      isMobile: true,
      hasTouch: true,
    });
    await worker.page.getByText('Перевірка обладнання').click();
    await expect(worker.page.getByLabel('Кабінет / зона')).toBeVisible();
    await worker.page.getByLabel('Кабінет / зона').selectOption({ label: room.location });
    await answerRoom(worker.page, room.items, weeklyFaultId, NOTE);

    // A concurrent inventory change makes the open weekly form stale.
    const add = await request.post(`${EQUIPMENT_API}/inventory`, {
      headers: equipmentHeaders(adminToken),
      data: {
        requestId: randomUUID(),
        toRoom: room.room,
        name: syntheticName,
        reason: 'Синтетичне додавання EQ-538',
      },
    });
    expect(add.status()).toBe(204);

    await worker.page.getByRole('button', { name: 'Зберегти перевірку' }).click();
    await expect(worker.page.getByText(/перелік обладнання змінився/)).toBeVisible();
    await worker.page.getByRole('button', { name: 'Оновити перелік' }).click();
    await expect(worker.page.getByText(/Перелік обладнання оновлено/)).toBeVisible();

    const updated = (await catalog(request, adminToken))
      .filter((item) => item.room === room.room);
    expect(updated.length).toBe(room.items.length + 1);
    await worker.page.getByLabel('Кабінет / зона').selectOption({ label: room.location });
    await answerRoom(worker.page, updated, weeklyFaultId, NOTE);
    await worker.page.getByRole('button', { name: 'Зберегти перевірку' }).click();
    await expect(worker.page.getByText('Перевірку збережено.')).toBeVisible();

    const rows = await history(request, adminToken);
    const matching = rows.filter((row) => row.location === room.location
      && JSON.parse(row.items).some((item: { id: number; ok: boolean; note?: string }) =>
        item.id === weeklyFaultId && item.ok === false && item.note === NOTE));
    expect(matching).toHaveLength(1);
    weeklyId = matching[0].id;
    await worker.context.close();
  });

  test('a tablet manager retries an extra check with the same UUID after an unconfirmed response', async ({ browser, request }) => {
    test.skip(!enabled, 'equipment feature is OFF outside the target branch');

    const manager = await openAs(browser, doctor2Token, {
      viewport: { width: 768, height: 1024 },
      hasTouch: true,
    });
    await manager.page.getByText('Перевірка обладнання').click();
    await manager.page.getByLabel('Кабінет / зона').selectOption({ label: room.location });
    await manager.page.getByLabel('Вид перевірки').selectOption('extra');
    const item = room.items[1] ?? room.items[0];
    const itemIndex = room.items.findIndex((candidate) => candidate.id === item.id);
    await manager.page.locator('.eq-item').nth(itemIndex).getByLabel('Ні, несправне').check();

    let capturedId = '';
    let first = true;
    await manager.page.route('**/api/equipment-checks', async (route) => {
      if (route.request().method() !== 'POST') {
        await route.continue();
        return;
      }
      const data = route.request().postDataJSON() as { id: string };
      capturedId = data.id;
      if (first) {
        first = false;
        await route.fetch();
        await route.abort('failed');
      } else {
        await route.continue();
      }
    });

    await manager.page.getByRole('button', { name: 'Зберегти перевірку' }).click();
    await expect(manager.page.getByText(/Результат збереження не підтверджено/)).toBeVisible();
    await manager.page.getByRole('button', { name: 'Повторити збереження' }).click();
    await expect(manager.page.getByText('Перевірку збережено.')).toBeVisible();
    await manager.page.unroute('**/api/equipment-checks');

    const rows = (await history(request, adminToken)).filter((row) => row.id === capturedId);
    expect(rows).toHaveLength(1);
    expect(JSON.parse(rows[0].items)).toHaveLength(1);
    await manager.context.close();
  });

  test('desktop journal corrects with a reason, reproduces a conflict, shows history and prints A4', async ({ browser, request }) => {
    test.skip(!enabled, 'equipment feature is OFF outside the target branch');
    test.setTimeout(120000);
    if (!weeklyId) {
      weeklyId = await createCheck(
        request, adminToken, room.room, room.items, 'weekly', weeklyFaultId, NOTE,
      );
    }

    const artifacts = join(tmpdir(), 'opencode', 'eq538-artifacts');
    mkdirSync(artifacts, { recursive: true });
    const manager = await openAs(browser, doctor2Token, {
      viewport: { width: 1280, height: 900 },
    });
    await manager.context.addInitScript(() => {
      const state = window as typeof window & { __eqPrints?: number };
      window.print = () => {
        state.__eqPrints = (state.__eqPrints ?? 0) + 1;
      };
    });
    await manager.page.reload();
    await manager.page.getByText('Перевірка обладнання').click();
    await manager.page.getByRole('button', { name: 'Журнал перевірок' }).click();

    const roomToggle = manager.page.locator('.eq-room-toggle').filter({ hasText: room.location });
    await expect(roomToggle).toBeVisible({ timeout: 30000 });
    await roomToggle.click();

    const selector = manager.page.getByLabel('Перевірка');
    if (await selector.isVisible()) {
      await selector.selectOption(weeklyId);
    }
    const article = manager.page.locator(`article[data-check-id="${weeklyId}"]`);
    const checkId = (await article.getAttribute('data-check-id'))!;
    expect(checkId).toBe(weeklyId);
    const revision = Number(await article.getAttribute('data-revision'));

    await article.getByRole('button', { name: 'Виправити запис' }).click();
    const correction = manager.page.locator('.eq-correction form');
    const correctionSelects = correction.locator('select');
    await correctionSelects.nth(0).selectOption({ index: 1 });
    await correctionSelects.nth(1).selectOption('true');
    await correction.locator('textarea').last().fill(REASON);
    await correction.getByRole('button', { name: 'Зберегти виправлення' }).click();
    await expect(manager.page.getByText('Виправлення збережено.')).toBeVisible();
    await expect.poll(async () => Number(
      await manager.page.locator(`article[data-check-id="${weeklyId}"]`).getAttribute('data-revision'),
    )).toBeGreaterThan(revision);

    const beforeConflict = Number(
      await manager.page.locator(`article[data-check-id="${weeklyId}"]`).getAttribute('data-revision'),
    );
    const snapshot = JSON.parse((await history(request, adminToken))
      .find((row) => row.id === checkId)!.items) as { id: number }[];
    await manager.page.getByRole('button', { name: 'Виправити запис' }).click();
    const conflicting = manager.page.locator('.eq-correction form');
    const conflictSelects = conflicting.locator('select');
    await conflictSelects.nth(0).selectOption({ index: 1 });
    await conflictSelects.nth(1).selectOption('false');
    await conflicting.locator('textarea').first().fill(CONFLICT_NOTE);
    await conflicting.locator('textarea').last().fill(REASON);

    const competing = await request.post(`${EQUIPMENT_API}/${checkId}/corrections`, {
      headers: equipmentHeaders(adminToken),
      data: {
        requestId: randomUUID(),
        revision: beforeConflict,
        item: snapshot[0].id,
        ok: false,
        note: CONFLICT_NOTE,
        reason: CONFLICT_REASON,
      },
    });
    expect(competing.status()).toBe(204);

    await conflicting.getByRole('button', { name: 'Зберегти виправлення' }).click();
    await expect(manager.page.getByText(/Запис уже змінився/)).toBeVisible();
    await manager.page.getByRole('button', { name: 'Оновити журнал' }).click();
    await expect(manager.page.getByText(/Журнал оновлено/)).toBeVisible();

    const reloaded = manager.page.locator(`article[data-check-id="${weeklyId}"]`);
    await reloaded.getByRole('button', { name: /Виправлено · Історія/ }).click();
    await expect(manager.page.getByText(CONFLICT_REASON).first()).toBeVisible();
    await expect(manager.page.getByText(REASON).first()).toBeVisible();

    await reloaded.getByRole('button', { name: /Друкувати (виправлений лист|цей лист)/ }).click();
    await expect.poll(async () => manager.page.evaluate(
      () => (window as typeof window & { __eqPrints?: number }).__eqPrints ?? 0,
    )).toBe(1);
    await expect(manager.page.locator('.equipment-print-set')).toHaveCount(1);
    await manager.page.emulateMedia({ media: 'print' });
    await manager.page.locator('.equipment-print-set').screenshot({
      path: join(artifacts, 'equipment-print-selected.png'),
    });
    await manager.page.emulateMedia({ media: 'screen' });

    await manager.page.getByRole('button', { name: 'Друкувати за період' }).click();
    await expect.poll(async () => manager.page.evaluate(
      () => (window as typeof window & { __eqPrints?: number }).__eqPrints ?? 0,
    )).toBe(2);
    const pdf = join(artifacts, 'equipment-print-period.pdf');
    await manager.page.pdf({ path: pdf, format: 'A4', printBackground: true });
    expect(statSync(pdf).size).toBeGreaterThan(10000);

    await manager.context.close();
  });
});