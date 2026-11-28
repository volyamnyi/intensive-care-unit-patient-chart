import { test, expect } from '@playwright/test';

/**
 * Opt-in full-stack acceptance. The launcher creates disposable databases, starts the real
 * backend and Vite, submits a synthetic empty handover through real cookie-authenticated HTTP,
 * and this spec performs the incoming doctor's source acknowledgement and acceptance in the UI.
 * No MIS/LDAP data and no production endpoint is used.
 */
const base = process.env.HANDOVER_E2E_BASE_URL ?? '';
const department = process.env.HANDOVER_E2E_DEPARTMENT ?? '';
const login = process.env.HANDOVER_E2E_LOGIN ?? '';
const password = process.env.HANDOVER_E2E_PASSWORD ?? '';

test('incoming doctor acknowledges the manual source and accepts through the real UI', async ({ page }) => {
  test.skip(!base || !department || !login || !password, 'Full-stack launcher context is required');
  await page.goto(`${base}/login`);
  await page.getByLabel('Логін').fill(login);
  await page.getByLabel('Пароль').fill(password);
  await page.getByRole('button', { name: 'Увійти' }).click();
  await page.waitForURL(url => !url.pathname.startsWith('/login'), { timeout: 45000 });

  await page.goto(`${base}/shift-handover`);
  await page.getByLabel('Відділення').selectOption(department);
  await page.getByRole('button', { name: 'Завантажити', exact: true }).click();
  await expect(page.getByText('Synthetic full-stack browser handover', { exact: false }).first()).toBeVisible();

  await page.getByRole('button', { name: 'Завантажити походження даних' }).click();
  await page.getByLabel('Особисто ознайомився з наведеним джерелом та його обмеженнями').check();
  await page.getByRole('button', { name: 'Підтвердити ознайомлення з джерелом' }).click();

  await page.getByLabel('Підтверджую контрольний перелік і особисте ознайомлення з усією передачею').check();
  await page.getByRole('button', { name: 'Зміну прийняв' }).click();

  await expect(page.getByRole('button', { name: 'Створити незмінний PDF' })).toBeEnabled();
  await expect(page.getByRole('button', { name: 'Зміну прийняв' })).toHaveCount(0);
});