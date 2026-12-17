import { randomUUID } from 'node:crypto';
import { expect, test } from '@playwright/test';
import {
  ADMIN,
  DOCTOR2,
  EQUIPMENT_API,
  apiLogin,
  catalog,
  createCheck,
  equipmentEnabled,
  equipmentHeaders,
  history,
  inventory,
  openAs,
  roomsOf,
  setPersonalAccess,
  todayKyiv,
  type CatalogItem,
} from '../../helpers/equipment';

test.describe.configure({ mode: 'serial' });

const RUN = Date.now();
const MOVED = `EQ-538 переміщене ${RUN}`;
const REPLACE_OLD = `EQ-538 замінене старе ${RUN}`;
const REPLACE_NEW = `EQ-538 замінене нове ${RUN}`;
const RETIRED = `EQ-538 виведене ${RUN}`;
const REASON = `Синтетична інвентаризація EQ-538 ${RUN}`;

interface Room {
  room: number;
  location: string;
  items: CatalogItem[];
}

test.describe('equipment inventory and report', () => {
  let enabled = false;
  let adminToken = '';
  let managerToken = '';
  let roomA: Room;
  let roomB: Room;
  let movedId = 0;
  let weeklyId = '';

  test.beforeAll(async ({ request }) => {
    const admin = await apiLogin(request, ADMIN);
    adminToken = admin.token;
    enabled = await equipmentEnabled(request, adminToken);
    if (!enabled) return;
    managerToken = (await apiLogin(request, DOCTOR2)).token;
    await setPersonalAccess(request, adminToken, DOCTOR2.login, 'MANAGER');
    const rooms = roomsOf(await catalog(request, adminToken));
    roomA = rooms.find((candidate) => candidate.items.length >= 2) ?? rooms[0];
    roomB = rooms.find((candidate) => candidate.room !== roomA.room) ?? rooms[1] ?? roomA;
  });

  test.afterAll(async ({ request }) => {
    if (!enabled) return;
    await setPersonalAccess(request, adminToken, DOCTOR2.login, 'NONE');
  });

  test('adds a same-name item, moves it, keeps the historical room and returns it', async ({ browser, request }) => {
    test.skip(!enabled, 'equipment feature is OFF outside the target branch');

    const manager = await openAs(browser, managerToken, {
      viewport: { width: 1280, height: 900 },
    });
    await manager.page.getByText('Перевірка обладнання').click();
    await manager.page.getByRole('button', { name: 'Обладнання кабінетів' }).click();
    await manager.page.getByLabel('Кабінет / зона').selectOption({ label: roomA.location });
    await manager.page.getByRole('button', { name: 'Додати обладнання' }).click();
    const addForm = manager.page.locator('.eq-inventory-form');
    await addForm.locator('input').first().fill(MOVED);
    await addForm.locator('textarea').first().fill(REASON);
    await addForm.getByRole('button', { name: 'Зберегти' }).click();
    await expect(manager.page.getByText('Обладнання додано.')).toBeVisible();

    const afterAdd = await inventory(request, managerToken);
    const created = afterAdd.find((row) => row.name === MOVED);
    expect(created?.id).toBeTruthy();
    movedId = created!.id!;

    // Re-read the room so the weekly snapshot contains the added item.
    const roomAItems = (await catalog(request, adminToken))
      .filter((item) => item.room === roomA.room);
    weeklyId = await createCheck(
      request, adminToken, roomA.room, roomAItems, 'weekly', null,
    );

    await manager.page.getByLabel('Кабінет / зона').selectOption({ label: roomA.location });
    const row = manager.page.locator('.eq-item').filter({ hasText: MOVED });
    await row.getByRole('button', { name: 'Перемістити' }).click();
    const moveForm = manager.page.locator('.eq-inventory-form');
    await moveForm.getByLabel('До якого кабінету').selectOption({ label: roomB.location });
    await moveForm.locator('textarea').first().fill(REASON);
    await moveForm.getByRole('button', { name: 'Зберегти' }).click();
    await expect(manager.page.getByText('Обладнання переміщено.')).toBeVisible();

    const moved = (await inventory(request, managerToken)).find((item) => item.id === movedId);
    expect(moved?.room).toBe(roomB.room);
    const historical = (await history(request, adminToken)).find((entry) => entry.id === weeklyId);
    expect(historical?.location).toBe(roomA.location);

    await manager.page.getByRole('button', { name: 'Історія обладнання' }).click();
    const movement = manager.page.locator('.eq-movements li').filter({ hasText: MOVED });
    await expect(movement).toBeVisible();
    await movement.getByRole('button', { name: 'Повернути назад' }).click();
    const returnForm = manager.page.locator('.eq-inventory-form');
    await returnForm.locator('textarea').first().fill(REASON);
    await returnForm.getByRole('button', { name: 'Підтвердити повернення' }).click();
    await expect(manager.page.getByText(`Обладнання повернуто: ${roomA.location}.`)).toBeVisible();

    const returned = (await inventory(request, managerToken)).find((item) => item.id === movedId);
    expect(returned?.room).toBe(roomA.room);
    const movements = await request.get(`${EQUIPMENT_API}/inventory/movements`, {
      headers: equipmentHeaders(managerToken),
    });
    const rows = (await movements.json()) as { item: number; source: string; destination: string }[];
    expect(rows.filter((entry) => entry.item === movedId).length).toBeGreaterThanOrEqual(2);
    await manager.context.close();
  });

  test('replaces one item and retires another with new stable identities', async ({ browser, request }) => {
    test.skip(!enabled, 'equipment feature is OFF outside the target branch');

    const add = async (name: string) => {
      const response = await request.post(`${EQUIPMENT_API}/inventory`, {
        headers: equipmentHeaders(adminToken),
        data: {
          requestId: randomUUID(),
          toRoom: roomB.room,
          name,
          reason: REASON,
        },
      });
      expect(response.status()).toBe(204);
      return (await inventory(request, managerToken)).find((row) => row.name === name)!.id!;
    };
    const replaceOld = await add(REPLACE_OLD);
    const retireOld = await add(RETIRED);
    expect(replaceOld).toBeGreaterThan(0);
    expect(retireOld).toBeGreaterThan(0);

    const manager = await openAs(browser, managerToken, {
      viewport: { width: 1280, height: 900 },
    });
    await manager.page.getByText('Перевірка обладнання').click();
    await manager.page.getByRole('button', { name: 'Обладнання кабінетів' }).click();
    await manager.page.getByLabel('Кабінет / зона').selectOption({ label: roomB.location });

    const replaceRow = manager.page.locator('.eq-item').filter({ hasText: REPLACE_OLD });
    await replaceRow.getByRole('button', { name: 'Замінити' }).click();
    const replaceForm = manager.page.locator('.eq-inventory-form');
    await replaceForm.locator('input').first().fill(REPLACE_NEW);
    await replaceForm.locator('textarea').first().fill(REASON);
    await replaceForm.getByRole('button', { name: /Замінити/ }).click();
    await expect(manager.page.getByText('Обладнання замінено.')).toBeVisible();

    const retireRow = manager.page.locator('.eq-item').filter({ hasText: RETIRED });
    await retireRow.getByRole('button', { name: 'Вивести з експлуатації' }).click();
    const retireForm = manager.page.locator('.eq-inventory-form');
    await retireForm.locator('textarea').first().fill(REASON);
    await retireForm.getByRole('button', { name: 'Вивести з експлуатації' }).click();
    await expect(manager.page.getByText('Обладнання виведено з експлуатації.')).toBeVisible();

    const after = await inventory(request, managerToken);
    expect(after.some((row) => row.id === replaceOld)).toBe(false);
    expect(after.some((row) => row.id === retireOld)).toBe(false);
    const replacement = after.find((row) => row.name === REPLACE_NEW);
    expect(replacement?.id).toBeTruthy();
    expect(replacement!.id).not.toBe(replaceOld);

    const retirements = await request.get(`${EQUIPMENT_API}/inventory/retirements`, {
      headers: equipmentHeaders(managerToken),
    });
    const rows = (await retirements.json()) as {
      item: number;
      replacementId: number | null;
      replacementName: string | null;
    }[];
    const replacementEntry = rows.find((row) => row.item === replaceOld);
    expect(replacementEntry?.replacementId).toBe(replacement!.id);
    expect(replacementEntry?.replacementName).toBe(REPLACE_NEW);
    const retiredEntry = rows.find((row) => row.item === retireOld);
    expect(retiredEntry?.replacementId).toBeNull();
    await manager.context.close();
  });

  test('report shows the current state, period faults, plan and a timeline', async ({ browser, request }) => {
    test.skip(!enabled, 'equipment feature is OFF outside the target branch');

    const currentRoomA = (await catalog(request, adminToken))
      .filter((item) => item.room === roomA.room);
    await createCheck(
      request, adminToken, roomA.room, currentRoomA, 'extra', movedId,
      `Синтетична поломка EQ-538 ${RUN}`,
    );

    const day = todayKyiv();
    const from = new Date(Date.now() - 7 * 86400000)
      .toLocaleDateString('sv-SE', { timeZone: 'Europe/Kyiv' });
    const reportResponse = await request.get(`${EQUIPMENT_API}/report`, {
      headers: equipmentHeaders(managerToken),
      params: { from, to: day },
    });
    expect(reportResponse.status()).toBe(200);
    const report = (await reportResponse.json()) as {
      items: { id: number; name: string; active: boolean; room: string; ok: boolean | null; faults: number }[];
      mondays: { day: string; room: string; done: boolean; late: boolean | null }[];
    };
    const movedItem = report.items.find((item) => item.id === movedId);
    expect(movedItem?.ok).toBe(false);
    expect(movedItem?.room).toBe(roomA.location);
    expect(movedItem?.faults).toBeGreaterThanOrEqual(1);
    expect(report.mondays.length).toBeGreaterThan(0);

    const timeline = await request.get(`${EQUIPMENT_API}/report/${movedId}/timeline`, {
      headers: equipmentHeaders(managerToken),
    });
    expect(timeline.status()).toBe(200);
    const timelineRows = (await timeline.json()) as { ok: boolean | null; room: string }[];
    expect(timelineRows.some((row) => row.room === roomA.location)).toBe(true);

    const manager = await openAs(browser, managerToken, {
      viewport: { width: 1280, height: 900 },
    });
    await manager.page.getByText('Перевірка обладнання').click();
    await manager.page.getByRole('button', { name: 'Звіт керівника' }).click();
    await expect(manager.page.getByText('Несправні зараз')).toBeVisible();
    await expect(manager.page.getByText('Випадки несправності за період')).toBeVisible();
    await expect(manager.page.getByText('Планові перевірки за графіком')).toBeVisible();
    await manager.context.close();
  });
});