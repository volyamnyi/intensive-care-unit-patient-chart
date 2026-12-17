import { expect, test } from '@playwright/test';
import {
  ADMIN,
  DOCTOR1,
  DOCTOR2,
  NURSE,
  apiLogin,
  equipmentEnabled,
  openAs,
  setPersonalAccess,
  setRolePermission,
  uiLogin,
} from '../../helpers/equipment';

test.describe.configure({ mode: 'serial' });

test.describe('equipment access model', () => {
  let enabled = false;
  let adminToken = '';
  let doctor2Token = '';
  let nurseToken = '';

  test.beforeAll(async ({ request }) => {
    const admin = await apiLogin(request, ADMIN);
    adminToken = admin.token;
    enabled = await equipmentEnabled(request, adminToken);
    if (!enabled) return;
    doctor2Token = (await apiLogin(request, DOCTOR2)).token;
    nurseToken = (await apiLogin(request, NURSE)).token;
    await setPersonalAccess(request, adminToken, DOCTOR1.login, 'WORKER');
    await setPersonalAccess(request, adminToken, DOCTOR2.login, 'MANAGER');
    await setPersonalAccess(request, adminToken, NURSE.login, 'NONE');
  });

  test.afterAll(async ({ request }) => {
    if (!enabled) return;
    await setRolePermission(request, adminToken, 'DOCTOR', 'EQUIPMENT_CHECK', false);
    await setPersonalAccess(request, adminToken, DOCTOR1.login, 'NONE');
    await setPersonalAccess(request, adminToken, DOCTOR2.login, 'NONE');
    await setPersonalAccess(request, adminToken, NURSE.login, 'NONE');
  });

  test('WORKER and MANAGER get different tab sets, and re-login applies a revoked level', async ({ browser, request }) => {
    test.skip(!enabled, 'equipment feature is OFF outside the target branch');

    const worker = await uiLogin(browser, DOCTOR1, {
      viewport: { width: 390, height: 844 },
      isMobile: true,
      hasTouch: true,
    });
    await expect(worker.page.getByText('Перевірка обладнання')).toBeVisible();
    await worker.page.getByText('Перевірка обладнання').click();
    await expect(worker.page).toHaveURL(/\/equipment-checks/);
    await expect(worker.page.getByRole('button', { name: 'Нова перевірка' })).toBeVisible();
    await expect(worker.page.getByRole('button', { name: 'Графік перевірок' })).toBeVisible();
    await expect(worker.page.getByRole('button', { name: 'Журнал перевірок' })).toHaveCount(0);
    await expect(worker.page.getByRole('button', { name: 'Обладнання кабінетів' })).toHaveCount(0);
    await expect(worker.page.getByRole('button', { name: 'Звіт керівника' })).toHaveCount(0);
    await worker.context.close();

    const manager = await openAs(browser, doctor2Token, {
      viewport: { width: 768, height: 1024 },
      hasTouch: true,
    });
    await expect(manager.page.getByText('Перевірка обладнання')).toBeVisible();
    await manager.page.getByText('Перевірка обладнання').click();
    await expect(manager.page).toHaveURL(/\/equipment-checks/);
    for (const name of [
      'Нова перевірка',
      'Журнал перевірок',
      'Обладнання кабінетів',
      'Графік перевірок',
      'Звіт керівника',
    ]) {
      await expect(manager.page.getByRole('button', { name })).toBeVisible();
    }
    await manager.context.close();

    // The level is read on login: revoke it and prove a fresh login loses the card.
    await setPersonalAccess(request, adminToken, DOCTOR1.login, 'NONE');
    const revoked = await uiLogin(browser, DOCTOR1, {
      viewport: { width: 390, height: 844 },
      isMobile: true,
      hasTouch: true,
    });
    await expect(revoked.page.getByText('Перевірка обладнання')).toHaveCount(0);
    await revoked.context.close();
  });

  test('a saved role grant keeps access without a personal level, and removing it loses access', async ({ browser, request }) => {
    test.skip(!enabled, 'equipment feature is OFF outside the target branch');

    await setPersonalAccess(request, adminToken, DOCTOR1.login, 'NONE');
    await setRolePermission(request, adminToken, 'DOCTOR', 'EQUIPMENT_CHECK', true);

    const granted = await uiLogin(browser, DOCTOR1, {
      viewport: { width: 390, height: 844 },
      isMobile: true,
      hasTouch: true,
    });
    await expect(granted.page.getByText('Перевірка обладнання')).toBeVisible();
    await granted.page.getByText('Перевірка обладнання').click();
    await expect(granted.page.getByRole('button', { name: 'Нова перевірка' })).toBeVisible();
    await expect(granted.page.getByRole('button', { name: 'Графік перевірок' })).toBeVisible();
    await expect(granted.page.getByRole('button', { name: 'Журнал перевірок' })).toHaveCount(0);
    await granted.context.close();

    await setRolePermission(request, adminToken, 'DOCTOR', 'EQUIPMENT_CHECK', false);
    const revoked = await uiLogin(browser, DOCTOR1, {
      viewport: { width: 390, height: 844 },
      isMobile: true,
      hasTouch: true,
    });
    await expect(revoked.page.getByText('Перевірка обладнання')).toHaveCount(0);
    await revoked.context.close();

    await setPersonalAccess(request, adminToken, DOCTOR1.login, 'WORKER');
  });

  test('a user with no grant cannot open the module by URL', async ({ browser }) => {
    test.skip(!enabled, 'equipment feature is OFF outside the target branch');

    const noAccess = await openAs(browser, nurseToken);
    await expect(noAccess.page.getByText('Перевірка обладнання')).toHaveCount(0);
    await noAccess.page.goto('/equipment-checks');
    await noAccess.page.waitForURL(/\/select/, { timeout: 30000 });
    await expect(noAccess.page.getByText('Перевірка обладнання')).toHaveCount(0);
    await noAccess.context.close();
  });
});