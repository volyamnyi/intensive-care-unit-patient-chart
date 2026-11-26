import { createHash } from 'node:crypto';
import { expect, test, type Page } from '@playwright/test';

const apiCalls = new WeakMap<Page, string[]>();

test.beforeEach(async ({ page }) => {
  // Fail any accidental API access; this entry must remain a synthetic-only prototype.
  const calls: string[] = [];
  apiCalls.set(page, calls);
  await page.route('**/api/**', route => {
    calls.push(route.request().url());
    return route.abort();
  });
  await page.goto('/handover-prototype.html');
  await expect(page.getByRole('heading', { name: 'Передача чергування — UX-прототип' })).toBeVisible();
});

test.afterEach(async ({ page }) => {
  expect(apiCalls.get(page)).toEqual([]);
});

test('explicit reviews and global acceptance work across filters', async ({ page }) => {
  const errors: string[] = [];
  page.on('pageerror', error => errors.push(error.message));
  await page.getByRole('button', { name: 'Перевірити готовність (демо)' }).click();
  await page.getByRole('button', { name: 'Підтвердити: зміну здав (демо)' }).click();
  await page.getByLabel('Демонстраційна роль').selectOption('incoming');
  await page.getByLabel('Причина включення').selectOption('risk');
  await page.getByRole('button', { name: 'Тестовий пацієнт А' }).click();
  const card = page.getByRole('dialog', { name: 'Тестовий пацієнт А' });
  await expect(card).toBeVisible();
  await expect(card.getByLabel('Поточний стан')).toBeDisabled();
  await card.getByRole('button', { name: 'Позначити як переглянуто (демо)' }).click();
  await card.getByRole('button', { name: 'Повернутися до списку' }).click();
  await expect(page.getByText('Переглянуто 1 із 2 карток')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Підтвердити: зміну прийняв (демо)' })).toBeDisabled();
  await page.getByLabel('Причина включення').selectOption('other');
  await page.getByRole('button', { name: 'Тестовий пацієнт Б' }).click();
  await page.getByRole('button', { name: 'Позначити як переглянуто (демо)' }).click();
  await page.getByRole('button', { name: 'Повернутися до списку' }).click();
  await page.getByLabel('Ризики, питання й наступні завдання обговорено (демо)').check();
  await page.getByRole('button', { name: 'Підтвердити: зміну прийняв (демо)' }).click();
  await expect(page.getByText('Демо: прийнято редакцію 1')).toBeVisible();
  await page.getByRole('button', { name: 'Архів передач' }).click();
  await page.getByText('Редакція 1: Завершена (демо)').click();
  await expect(page.getByRole('heading', { name: 'Тестовий пацієнт А' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Тестовий пацієнт Б' })).toBeVisible();
  expect(errors).toEqual([]);
});

test('original memo loads, zooms, closes with Escape and does not overflow the document', async ({ page, request }) => {
  const response = await request.get('/handover/algorithm.png');
  expect(response.ok()).toBeTruthy();
  expect(createHash('sha256').update(await response.body()).digest('hex'))
    .toBe('8815b68baa203a285af356159a11d4052c02f370d443214d2e0e4248bb481741');
  await page.getByRole('button', { name: 'Пам’ятка', exact: true }).click();
  const memo = page.getByRole('dialog', { name: 'Алгоритм передачі чергування лікарями' });
  await expect(memo).toBeVisible();
  await expect.poll(() => memo.locator('img').evaluate(image =>
    (image as HTMLImageElement).naturalWidth)).toBeGreaterThan(0);
  await memo.getByRole('slider').focus();
  await page.keyboard.press('End');
  await expect(memo.getByRole('slider')).toHaveValue('300');
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1)).toBe(true);
  await page.keyboard.press('Escape');
  await expect(memo).toBeHidden();
  await expect(page.getByRole('button', { name: 'Пам’ятка', exact: true })).toBeFocused();
});

test('field completeness and source fallback block readiness without inventing zeros', async ({ page }) => {
  await page.getByText('Симуляція джерел — лише UX', { exact: true }).click();
  await page.getByLabel('Джерело недоступне (демо)').check();
  await expect(page.getByRole('button', { name: 'Перевірити готовність (демо)' })).toBeDisabled();
  await expect(page.getByText('Дані недоступні', { exact: true })).toHaveCount(4);
  await page.getByLabel('Причина й походження ручного резерву (демо)').fill('Демо: ручний підсумок замість недоступного джерела.');
  await expect(page.getByRole('button', { name: 'Перевірити готовність (демо)' })).toBeEnabled();
  await page.getByRole('button', { name: 'Тестовий пацієнт А' }).click();
  await page.getByLabel('Поточний стан', { exact: true }).fill('');
  await page.getByRole('button', { name: 'Повернутися до списку' }).click();
  await expect(page.getByText('Тестовий пацієнт А: Поточний стан', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Перевірити готовність (демо)' })).toBeDisabled();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1)).toBe(true);
});
