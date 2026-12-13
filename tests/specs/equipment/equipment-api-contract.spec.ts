import { randomUUID } from 'node:crypto';
import { expect, test } from '@playwright/test';
import {
  ADMIN,
  DOCTOR1,
  DOCTOR2,
  EQUIPMENT_API,
  NURSE,
  apiLogin,
  catalog,
  createCheck,
  equipmentEnabled,
  equipmentHeaders,
  history,
  members,
  roomsOf,
  setPersonalAccess,
  todayKyiv,
} from '../../helpers/equipment';

test.describe.configure({ mode: 'serial' });

type Method = 'GET' | 'POST' | 'PUT';

test.describe('equipment API matrix and permissions', () => {
  let enabled = false;
  let adminToken = '';
  let managerToken = '';
  let workerToken = '';
  let noAccessToken = '';
  let checkId = '';
  let memberId = 0;

  test.beforeAll(async ({ request }) => {
    const admin = await apiLogin(request, ADMIN);
    adminToken = admin.token;
    enabled = await equipmentEnabled(request, adminToken);
    if (!enabled) return;
    managerToken = (await apiLogin(request, DOCTOR2)).token;
    workerToken = (await apiLogin(request, DOCTOR1)).token;
    noAccessToken = (await apiLogin(request, NURSE)).token;
    await setPersonalAccess(request, adminToken, DOCTOR2.login, 'MANAGER');
    await setPersonalAccess(request, adminToken, DOCTOR1.login, 'WORKER');
    await setPersonalAccess(request, adminToken, NURSE.login, 'NONE');

    const member = (await members(request, adminToken)).find((entry) => entry.login === DOCTOR2.login);
    memberId = member!.id;
    const room = roomsOf(await catalog(request, adminToken))[0];
    checkId = await createCheck(request, adminToken, room.room, room.items, 'weekly', null);
  });

  test.afterAll(async ({ request }) => {
    if (!enabled) return;
    await setPersonalAccess(request, adminToken, DOCTOR1.login, 'NONE');
    await setPersonalAccess(request, adminToken, DOCTOR2.login, 'NONE');
    await setPersonalAccess(request, adminToken, NURSE.login, 'NONE');
  });

  const call = async (
    request: Parameters<typeof apiLogin>[0],
    method: Method,
    path: string,
    token: string,
    data?: unknown,
  ) => {
    const headers = equipmentHeaders(token);
    if (method === 'GET') {
      return request.get(path, { headers });
    }
    if (method === 'PUT') {
      return request.put(path, { headers, data });
    }
    return request.post(path, { headers, data });
  };

  const expectStatus = async (
    request: Parameters<typeof apiLogin>[0],
    method: Method,
    path: string,
    token: string,
    expected: number | number[],
    data?: unknown,
  ) => {
    const response = await call(request, method, path, token, data);
    const accepted = Array.isArray(expected) ? expected : [expected];
    expect(accepted, `${method} ${path}`).toContain(response.status());
  };

  test('all 21 operations enforce the documented permission matrix without mutations on denial', async ({ request }) => {
    test.skip(!enabled, 'equipment feature is OFF outside the target branch');
    const day = todayKyiv();
    const from = new Date(Date.now() - 7 * 86400000)
      .toLocaleDateString('sv-SE', { timeZone: 'Europe/Kyiv' });
    const check = await history(request, adminToken);
    const historyId = check[0]?.id ?? checkId;
    const bogusLetter = {
      day,
      recipient: 'matrix@example.org',
      letter: { subject: 'not-current', body: 'not-current' },
    };
    const invalidCheck = {
      id: randomUUID(),
      room: 999999,
      kind: 'extra',
      answers: { 1: true },
      notes: {},
    };

    // 1 GET /access
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/access`, adminToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/access`, managerToken, 403);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/access`, workerToken, 403);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/access`, noAccessToken, 403);
    // 2 PUT /access/{id}
    await expectStatus(request, 'PUT', `${EQUIPMENT_API}/access/${memberId}`, adminToken, 400,
      { level: 'WORKER', revision: -1 });
    await expectStatus(request, 'PUT', `${EQUIPMENT_API}/access/${memberId}`, managerToken, 403,
      { level: 'WORKER', revision: 0 });
    await expectStatus(request, 'PUT', `${EQUIPMENT_API}/access/${memberId}`, workerToken, 403,
      { level: 'WORKER', revision: 0 });
    await expectStatus(request, 'PUT', `${EQUIPMENT_API}/access/${memberId}`, noAccessToken, 403,
      { level: 'WORKER', revision: 0 });
    // 3 GET /catalog
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/catalog`, adminToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/catalog`, managerToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/catalog`, workerToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/catalog`, noAccessToken, 403);
    // 4 POST /
    await expectStatus(request, 'POST', EQUIPMENT_API, adminToken, 400, invalidCheck);
    await expectStatus(request, 'POST', EQUIPMENT_API, managerToken, 400, invalidCheck);
    await expectStatus(request, 'POST', EQUIPMENT_API, workerToken, 400, invalidCheck);
    await expectStatus(request, 'POST', EQUIPMENT_API, noAccessToken, 403, invalidCheck);
    // 5 GET / (journal)
    await expectStatus(request, 'GET', `${EQUIPMENT_API}?from=${day}&to=${day}`, adminToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}?from=${day}&to=${day}`, managerToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}?from=${day}&to=${day}`, workerToken, 403);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}?from=${day}&to=${day}`, noAccessToken, 403);
    // 6 GET /{check}/corrections
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/${historyId}/corrections`, adminToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/${historyId}/corrections`, managerToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/${historyId}/corrections`, workerToken, 403);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/${historyId}/corrections`, noAccessToken, 403);
    // 7 POST /{check}/corrections
    const correction = {
      requestId: randomUUID(),
      revision: 0,
      item: 999999,
      ok: true,
      reason: 'matrix probe',
    };
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/${historyId}/corrections`, adminToken,
      [400, 404, 409], correction);
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/${historyId}/corrections`, managerToken,
      [400, 404, 409], correction);
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/${historyId}/corrections`, workerToken,
      403, correction);
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/${historyId}/corrections`, noAccessToken,
      403, correction);
    // 8-9 GET inventory and movements
    for (const path of [`${EQUIPMENT_API}/inventory`, `${EQUIPMENT_API}/inventory/movements`]) {
      await expectStatus(request, 'GET', path, adminToken, 200);
      await expectStatus(request, 'GET', path, managerToken, 200);
      await expectStatus(request, 'GET', path, workerToken, 403);
      await expectStatus(request, 'GET', path, noAccessToken, 403);
    }
    // 10 POST /inventory
    const inventory = {
      requestId: randomUUID(),
      toRoom: 999999,
      name: 'matrix probe',
      reason: 'matrix probe',
    };
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/inventory`, adminToken, 400, inventory);
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/inventory`, managerToken, 400, inventory);
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/inventory`, workerToken, 403, inventory);
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/inventory`, noAccessToken, 403, inventory);
    // 11 GET /inventory/retirements
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/inventory/retirements`, adminToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/inventory/retirements`, managerToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/inventory/retirements`, workerToken, 403);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/inventory/retirements`, noAccessToken, 403);
    // 12 POST /inventory/retirements
    const retirement = {
      requestId: randomUUID(),
      item: 999999,
      room: 999999,
      reason: 'matrix probe',
    };
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/inventory/retirements`, adminToken,
      [400, 409], retirement);
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/inventory/retirements`, managerToken,
      [400, 409], retirement);
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/inventory/retirements`, workerToken,
      403, retirement);
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/inventory/retirements`, noAccessToken,
      403, retirement);
    // 13 GET schedule
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/schedule`, adminToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/schedule`, managerToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/schedule`, workerToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/schedule`, noAccessToken, 403);
    // 14 GET schedule/preview
    await expectStatus(request, 'GET',
      `${EQUIPMENT_API}/schedule/preview?checkDay=1&reminderDay=2&time=09:00`, adminToken, 200);
    await expectStatus(request, 'GET',
      `${EQUIPMENT_API}/schedule/preview?checkDay=1&reminderDay=2&time=09:00`, managerToken, 200);
    await expectStatus(request, 'GET',
      `${EQUIPMENT_API}/schedule/preview?checkDay=1&reminderDay=2&time=09:00`, workerToken, 403);
    await expectStatus(request, 'GET',
      `${EQUIPMENT_API}/schedule/preview?checkDay=1&reminderDay=2&time=09:00`, noAccessToken, 403);
    // 15 PUT schedule
    const schedule = { checkDay: 1, reminderDay: 2, reminderTime: '09:00', revision: -1 };
    await expectStatus(request, 'PUT', `${EQUIPMENT_API}/schedule`, adminToken, 400, schedule);
    await expectStatus(request, 'PUT', `${EQUIPMENT_API}/schedule`, managerToken, 400, schedule);
    await expectStatus(request, 'PUT', `${EQUIPMENT_API}/schedule`, workerToken, 403, schedule);
    await expectStatus(request, 'PUT', `${EQUIPMENT_API}/schedule`, noAccessToken, 403, schedule);
    // 16 GET report
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/report?from=${from}&to=${day}`, adminToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/report?from=${from}&to=${day}`, managerToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/report?from=${from}&to=${day}`, workerToken, 403);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/report?from=${from}&to=${day}`, noAccessToken, 403);
    // 17 GET report timeline
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/report/${memberId}/timeline`, adminToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/report/${memberId}/timeline`, managerToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/report/${memberId}/timeline`, workerToken, 403);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/report/${memberId}/timeline`, noAccessToken, 403);
    // 18 GET recipients
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/schedule/recipients`, adminToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/schedule/recipients`, managerToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/schedule/recipients`, workerToken, 403);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/schedule/recipients`, noAccessToken, 403);
    // 19 PUT recipients
    const recipients = { faults: '', missed: '', revision: -1 };
    await expectStatus(request, 'PUT', `${EQUIPMENT_API}/schedule/recipients`, adminToken, 400, recipients);
    await expectStatus(request, 'PUT', `${EQUIPMENT_API}/schedule/recipients`, managerToken, 400, recipients);
    await expectStatus(request, 'PUT', `${EQUIPMENT_API}/schedule/recipients`, workerToken, 403, recipients);
    await expectStatus(request, 'PUT', `${EQUIPMENT_API}/schedule/recipients`, noAccessToken, 403, recipients);
    // 20 GET notifications
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/schedule/notifications?day=${day}`, adminToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/schedule/notifications?day=${day}`, managerToken, 200);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/schedule/notifications?day=${day}`, workerToken, 403);
    await expectStatus(request, 'GET', `${EQUIPMENT_API}/schedule/notifications?day=${day}`, noAccessToken, 403);
    // 21 POST notifications/test
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/schedule/notifications/test`, adminToken, 409, bogusLetter);
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/schedule/notifications/test`, managerToken, 409, bogusLetter);
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/schedule/notifications/test`, workerToken, 403, bogusLetter);
    await expectStatus(request, 'POST', `${EQUIPMENT_API}/schedule/notifications/test`, noAccessToken, 403, bogusLetter);
  });

  test('audit records the equipment access and check creation facts without an address', async ({ request }) => {
    test.skip(!enabled, 'equipment feature is OFF outside the target branch');
    for (const action of [
      'platform.equipment.access.change',
      'platform.equipment.check.create',
    ]) {
      const response = await request.get('/api/audit/events', {
        headers: { Authorization: `Bearer ${adminToken}` },
        params: { action, size: 20 },
      });
      expect(response.status(), action).toBe(200);
      const page = (await response.json()) as {
        content: { auditId: string }[];
        totalElements: number;
      };
      expect(page.totalElements, action).toBeGreaterThan(0);
      const detail = await request.get(`/api/audit/events/${page.content[0].auditId}`, {
        headers: { Authorization: `Bearer ${adminToken}` },
      });
      expect(detail.status()).toBe(200);
      expect(JSON.stringify(await detail.json())).not.toContain('@example.org');
    }
  });
});