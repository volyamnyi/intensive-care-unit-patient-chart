import { expect, test } from '@playwright/test';
import {
  ADMIN,
  EQUIPMENT_API,
  apiLogin,
  mailpitAvailable,
  mailpitMessages,
  openAs,
} from '../../helpers/equipment';

test.describe('equipment OFF mode', () => {
  test('has no equipment routes, permissions, card, tab or mail effects', async ({ browser, request }) => {
    const login = await apiLogin(request, ADMIN);
    const headers = {
      Authorization: `Bearer ${login.token}`,
      'X-Equipment-Build-Sha': 'off-mode-probe',
      'Content-Type': 'application/json',
    };

    const catalog = await request.get(`${EQUIPMENT_API}/catalog`, { headers });
    expect(catalog.status()).toBe(404);
    const schedule = await request.get(`${EQUIPMENT_API}/schedule`, { headers });
    expect(schedule.status()).toBe(404);
    const inventory = await request.get(`${EQUIPMENT_API}/inventory`, { headers });
    expect(inventory.status()).toBe(404);
    const report = await request.get(`${EQUIPMENT_API}/report`, { headers });
    expect(report.status()).toBe(404);

    const permissionsResponse = await request.get('/api/users/me/permissions', {
      headers: { Authorization: `Bearer ${login.token}` },
    });
    expect(permissionsResponse.status()).toBe(200);
    const permissions = (await permissionsResponse.json()) as string[];
    expect(permissions.filter((code) => code.startsWith('EQUIPMENT_'))).toHaveLength(0);

    const grant = await request.put('/api/admin/permissions', {
      headers: { Authorization: `Bearer ${login.token}`, 'Content-Type': 'application/json' },
      data: { role: 'DOCTOR', permissionCode: 'EQUIPMENT_CHECK', granted: true },
    });
    expect(grant.status()).toBe(400);

    const mailBefore = await mailpitAvailable() ? (await mailpitMessages()).total : undefined;
    if (mailBefore === undefined) test.info().annotations.push({ type: 'Mailpit unavailable' });
    const admin = await openAs(browser, login.token);
    await expect(admin.page.getByText('Перевірка обладнання')).toHaveCount(0);
    await admin.page.goto('/equipment-checks');
    await admin.page.waitForURL(/\/select/, { timeout: 30000 });
    await expect(admin.page.getByText('Перевірка обладнання')).toHaveCount(0);

    await admin.page.goto('/admin');
    await expect(admin.page.getByRole('heading', { level: 1 })).toBeVisible();
    await expect(admin.page.getByRole('tab', { name: 'Доступ до обладнання' })).toHaveCount(0);
    if (mailBefore !== undefined) expect((await mailpitMessages()).total).toBe(mailBefore);
    await admin.context.close();
  });
});