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

test('conflict comparison keeps local text until the explicit choice and errors preserve edits', async ({ page }) => {
  await page.getByRole('button', { name: 'Тестовий пацієнт А' }).click();
  await page.getByLabel('Поточний стан', { exact: true }).fill('Локальний синтетичний текст');
  await page.getByRole('button', { name: 'Симулювати конфлікт редакцій' }).click();
  const comparison = page.getByRole('region', { name: 'Порівняння редакцій (демо)' });
  await expect(comparison).toContainText('Локальний синтетичний текст');
  await expect(page.getByLabel('Поточний стан', { exact: true })).toBeDisabled();
  await page.getByRole('button', { name: 'Залишити мій текст (демо)' }).click();
  await expect(page.getByLabel('Поточний стан', { exact: true })).toHaveValue('Локальний синтетичний текст');
  await page.getByRole('button', { name: 'Повернутися до списку' }).click();
  await page.getByLabel('Стан завантаження (симуляція)').selectOption('error');
  await expect(page.getByRole('alert')).toContainText('Локальний текст не втрачено');
  await page.getByRole('button', { name: 'Повторити (демо)' }).click();
  await page.getByRole('button', { name: 'Тестовий пацієнт А' }).click();
  await expect(page.getByLabel('Поточний стан', { exact: true })).toHaveValue('Локальний синтетичний текст');
});

test('empty handover still needs both confirmations and amendments do not reopen it', async ({ page }) => {
  await page.getByLabel('Демонстраційний сценарій (зміна скидає сеанс)').selectOption('empty');
  await expect(page.getByRole('region', { name: 'Порожня передача' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Перевірити готовність (демо)' })).toBeDisabled();
  await page.getByLabel('Суттєвих питань немає (демо)').check();
  await page.getByRole('button', { name: 'Перевірити готовність (демо)' }).click();
  await page.getByRole('button', { name: 'Підтвердити: зміну здав (демо)' }).click();
  await page.getByLabel('Демонстраційна роль').selectOption('incoming');
  await expect(page.getByText('Переглянуто 0 із 0 карток')).toBeVisible();
  await page.getByLabel('Ризики, питання й наступні завдання обговорено (демо)').check();
  await page.getByRole('button', { name: 'Підтвердити: зміну прийняв (демо)' }).click();
  await expect(page.getByText('Демо: прийнято редакцію 1')).toBeVisible();
  await page.getByLabel('Демонстраційна роль').selectOption('outgoing');
  await page.getByLabel('Причина доповнення (демо)').fill('Уточнення для UX-рев’ю');
  await page.getByLabel('Уточнення (демо)', { exact: true }).fill('Окремий синтетичний текст');
  await page.getByRole('button', { name: 'Створити доповнення (демо)' }).click();
  await page.getByRole('button', { name: 'Подати доповнення 1 (демо)' }).click();
  await expect(page.getByText('Статус: Очікує ознайомлення/підтвердження')).toBeVisible();
  await page.getByLabel('Демонстраційна роль').selectOption('incoming');
  await page.getByRole('button', { name: 'Підтвердити доповнення 1 (демо)' }).click();
  await expect(page.getByText('Статус: Підтверджено (демо)')).toBeVisible();
  await expect(page.getByText('Демо: прийнято редакцію 1')).toBeVisible();
  await page.getByRole('button', { name: 'Архів передач' }).click();
  await page.getByText('Редакція 1: Завершена (демо)').click();
  await expect(page.getByText('Суттєвих питань немає (демо, явно зазначено).')).toBeVisible();
  await expect(page.getByText('Окремий синтетичний текст')).toBeVisible();
});

test('report preview contains the entire frozen revision without confirming an unfinished handover', async ({ page }) => {
  await page.getByRole('button', { name: 'Перевірити готовність (демо)' }).click();
  await page.getByRole('button', { name: 'Підтвердити: зміну здав (демо)' }).click();
  await page.getByLabel('Причина включення').selectOption('risk');
  await page.getByRole('button', { name: 'Попередній перегляд звіту (демо)' }).click();
  const report = page.getByRole('dialog', { name: 'Звіт за зміну — демонстрація макета' });
  await expect(report.getByRole('heading', { name: 'Тестовий пацієнт А' })).toBeVisible();
  await expect(report.getByRole('heading', { name: 'Тестовий пацієнт Б' })).toBeVisible();
  await expect(report.getByText('Передача не завершена (демо)', { exact: true })).toBeVisible();
  await expect(report.getByText('Зміну прийняв: Очікує прийняття.', { exact: true })).toBeVisible();
  await report.getByRole('button', { name: 'Close', exact: true }).click();
  await expect(page.getByText('Статус: AWAITING_ACCEPTANCE. Редакція: 1.', { exact: true })).toBeVisible();
});

test('reconstructive section requires explicit monitoring and a reason for a missing joint review', async ({ page }) => {
  await page.getByRole('button', { name: 'Тестовий пацієнт А' }).click();
  const card = page.getByRole('dialog', { name: 'Тестовий пацієнт А' });
  await card.locator('summary').filter({ hasText: /^Реконструктивні втручання та спільний огляд$/ }).click();
  const section = card.getByRole('group', { name: 'Реконструктивні втручання та спільний огляд', exact: true });
  await section.getByLabel('Застосовність: Реконструктивні втручання та спільний огляд', { exact: true }).selectOption('included');
  // Frequency is intentionally blank: the PNG must not auto-prescribe a regimen.
  await expect(section.getByLabel('Фактичне призначення / частота контролю', { exact: true })).toHaveValue('');
  for (const label of [
    'Опис, локалізація й межі клаптя', 'Час операції / невідомо',
    'Версія чинного локального протоколу', 'Методика та ознаки моніторингу',
    'Останній результат моніторингу й час', 'Зміни реконструктивного стану за зміну',
    'Фактичне призначення / частота контролю', 'Обґрунтоване відхилення від протоколу / немає',
    'Джерело / посилання або ручне походження',
  ]) await section.getByLabel(label, { exact: true }).fill(`Синтетичне значення для UX: ${label}`);
  await section.getByLabel('Спільний огляд', { exact: true }).selectOption('not_done');
  await expect(section.getByLabel('Фактичні дата й час спільного огляду', { exact: true })).toHaveCount(0);
  await card.getByRole('button', { name: 'Повернутися до списку' }).click();
  await expect(page.getByRole('button', { name: 'Перевірити готовність (демо)' })).toBeDisabled();
  await expect(page.getByText(
    'Тестовий пацієнт А: Реконструктивні втручання та спільний огляд: Причина відсутності спільного огляду',
    { exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Тестовий пацієнт А' }).click();
  await card.locator('summary').filter({ hasText: /^Реконструктивні втручання та спільний огляд$/ }).click();
  await section.getByLabel('Причина відсутності спільного огляду', { exact: true }).fill('Демо: питання залишається невирішеним.');
  await card.getByRole('button', { name: 'Повернутися до списку' }).click();
  await expect(page.getByRole('button', { name: 'Перевірити готовність (демо)' })).toBeEnabled();
});

test('meeting summary is frozen in the report and never supplies invented statistics', async ({ page }) => {
  await page.getByText('Підсумок наради — ручний демозапис', { exact: true }).click();
  await page.getByLabel('Обговорення та домовленості наради', { exact: true }).fill('Синтетичний підсумок для звіту');
  await page.getByLabel('Ситуація стосується', { exact: true }).selectOption('demo-risk');
  await expect(page.getByText('Температура / АТ / біль поза межами: правило не налаштоване.', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Перевірити готовність (демо)' }).click();
  await page.getByRole('button', { name: 'Підтвердити: зміну здав (демо)' }).click();
  await expect(page.getByLabel('Обговорення та домовленості наради', { exact: true })).toBeDisabled();
  await page.getByRole('button', { name: 'Попередній перегляд звіту (демо)' }).click();
  const report = page.getByRole('dialog', { name: 'Звіт за зміну — демонстрація макета' });
  await expect(report.getByText('Синтетичний підсумок для звіту', { exact: true })).toBeVisible();
  await expect(report.getByText('Прив’язка: Тестовий пацієнт А', { exact: true })).toBeVisible();
});

test('task and patient history tabs preserve the submitted structured snapshot after return', async ({ page }) => {
  await page.getByRole('button', { name: 'Тестовий пацієнт А' }).click();
  const card = page.getByRole('dialog', { name: 'Тестовий пацієнт А' });
  await card.getByRole('tab', { name: 'Невиконані завдання', exact: true }).click();
  await card.locator('summary').filter({ hasText: /^Невиконані завдання$/ }).click();
  const task = card.getByRole('group', { name: 'Невиконані завдання', exact: true });
  await task.getByLabel('Дія завдання', { exact: true }).fill('Первинний синтетичний текст завдання');
  await card.getByRole('button', { name: 'Повернутися до списку' }).click();
  await page.getByRole('button', { name: 'Перевірити готовність (демо)' }).click();
  await page.getByRole('button', { name: 'Підтвердити: зміну здав (демо)' }).click();
  await page.getByLabel('Демонстраційна роль').selectOption('incoming');
  await page.getByLabel('Причина повернення / перепризначення (демо)').fill('Демо: уточнити наступну дію');
  await page.getByRole('button', { name: 'Повернути на доопрацювання (демо)' }).click();
  await page.getByLabel('Демонстраційна роль').selectOption('outgoing');
  await page.getByRole('button', { name: 'Тестовий пацієнт А' }).click();
  await card.getByRole('tab', { name: 'Невиконані завдання', exact: true }).click();
  await card.locator('summary').filter({ hasText: /^Невиконані завдання$/ }).click();
  await task.getByLabel('Дія завдання', { exact: true }).fill('Уточнення для другої редакції');
  await card.getByRole('tab', { name: 'Історія передач', exact: true }).click();
  await card.locator('summary').filter({ hasText: /^Історична редакція 1$/ }).click();
  await expect(card.getByText('Первинний синтетичний текст завдання', { exact: true })).toBeVisible();
  await expect(card.getByText('taskId: demo-risk-TASK-1 (демо)', { exact: true })).toBeVisible();
  await expect(card.getByText('Уточнення для другої редакції', { exact: true })).toHaveCount(0);
});
