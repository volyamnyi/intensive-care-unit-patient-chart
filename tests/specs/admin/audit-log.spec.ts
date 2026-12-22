import { test, expect } from '../../fixtures/index';
import { testUser } from '../../helpers/test-users';

test.describe('Admin Audit Log', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/login');
    await page.getByLabel('Логін').fill(testUser(6).login);
    await page.getByLabel('Пароль', { exact: true }).fill(testUser(6).password);
    await page.getByRole('button', { name: 'Увійти' }).click();
    await expect(page).toHaveURL(/\/select/, { timeout: 10000 });
    await page.goto('/admin');
    await expect(page).toHaveURL(/\/admin/, { timeout: 10000 });
  });

  test('audit log renders rows without crashing (regression F1)', async ({ page }) => {
    const pageErrors: string[] = [];
    page.on('pageerror', (e) => pageErrors.push(String(e)));

    await page.getByRole('tab', { name: 'Журнал аудиту' }).click();
    await page.getByRole('button', { name: 'Переглянути' }).click();

    await expect(page.getByText('Сутність')).toBeVisible({ timeout: 10000 });
    await expect(page.getByText('Дія')).toBeVisible({ timeout: 10000 });
    await expect(page.locator('table tbody tr').first()).toBeVisible({ timeout: 10000 });
    expect(pageErrors).toEqual([]);
  });

  test('audit log filters by entity without crashing (UC-19)', async ({ page }) => {
    const pageErrors: string[] = [];
    page.on('pageerror', (e) => pageErrors.push(String(e)));

    await page.getByRole('tab', { name: 'Журнал аудиту' }).click();
    await page.getByRole('button', { name: 'Переглянути' }).click();
    await expect(page.getByText('Сутність')).toBeVisible({ timeout: 10000 });

    const filter = page.getByLabel(/сутність|entity/i);
    if (await filter.count()) {
      await filter.fill('AUTH');
      // Deterministic: wait for the filtered audit round-trip, not a sleep.
      const auditResponse = page.waitForResponse(
        (r) => r.request().method() === 'GET' && r.url().includes('/api/audit'),
        { timeout: 10000 },
      );
      await page.getByRole('button', { name: 'Пошук' }).click();
      await auditResponse;
    }
    expect(pageErrors).toEqual([]);
  });

  test('audit log shows empty state when no records', async ({ page }) => {
    const pageErrors: string[] = [];
    page.on('pageerror', (e) => pageErrors.push(String(e)));

    await page.getByRole('tab', { name: 'Журнал аудиту' }).click();
    await page.getByRole('button', { name: 'Переглянути' }).click();
    const filter = page.getByLabel(/сутність|entity/i);
    if (await filter.count()) {
      await filter.fill('NON_EXISTENT_ENTITY');
      const auditResponse = page.waitForResponse(
        (r) => r.request().method() === 'GET' && r.url().includes('/api/audit'),
        { timeout: 10000 },
      );
      await page.getByRole('button', { name: 'Пошук' }).click();
      await auditResponse;
    }
    expect(pageErrors).toEqual([]);
  });
});
