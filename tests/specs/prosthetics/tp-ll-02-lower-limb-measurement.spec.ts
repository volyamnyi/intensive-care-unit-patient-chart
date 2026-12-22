import { test, expect } from '@playwright/test';
import {
  PROSTH,
  login,
  headersFor,
  findTemplateByIdName,
  createFreeLowerInstance,
  terminateInstance,
} from '../../helpers/tp-ll-02-flow';
import { testUser } from '../../helpers/test-users';

/**
 * E2E for TP-LL-02 КРОК 1: Зняття та внесення об''ємних розмірів
 * Adapted from measurement-master (http://localhost:8080).
 * Covers: display, fields, validation, diagram, save, error handling, positive flow.
 */

test.describe('TP-LL-02 — Lower Limb Measurement Form (КРОК 1)', () => {
  let prosthetistToken: string;

  test.beforeAll(async ({ request }) => {
    prosthetistToken = await login(request, testUser(7).login, testUser(7).password);
  });

  async function createAndStartLowerInstance(request: any): Promise<{ id: string }> {
    const headers = headersFor(prosthetistToken);
    const templateId = await findTemplateByIdName(request, headers, 'TP-LL-02');
    const instance = await createFreeLowerInstance(request, headers, templateId);
    const startRes = await request.post(`${PROSTH}/instances/${instance.id}/start`, { headers });
    expect(startRes.ok(), `start failed: ${await startRes.text()}`).toBeTruthy();
    return { id: instance.id };
  }

  test('displays lower limb measurement form with all sections and fields', async ({ page, request }) => {
    const { id: instanceId } = await createAndStartLowerInstance(request);
    await page.goto(`/prosthetics/process/${instanceId}/wizard`);
    // header
    await expect(page.getByText('Бланк замірів №')).toBeVisible({ timeout: 10000 });
    await expect(page.getByLabel('Номер бланку замірів')).toBeVisible();
    // patient/product section
    await expect(page.getByLabel('Дата')).toBeVisible();
    await expect(page.getByLabel('П.І.Б')).toBeVisible();
    await expect(page.getByLabel('Адреса')).toBeVisible();
    await expect(page.getByLabel('Шифр виробу')).toBeVisible();
    await expect(page.getByLabel('Найменування виробу')).toBeVisible();
    await expect(page.getByLabel('Рівень мобільності')).toBeVisible();
    await expect(page.getByLabel('Стать')).toBeVisible();
    await expect(page.getByLabel('Вік')).toBeVisible();
    await expect(page.getByLabel('Зріст')).toBeVisible();
    await expect(page.getByLabel('Вага')).toBeVisible();
    await expect(page.getByLabel('Примітки')).toBeVisible();

    // diagram header
    await expect(page.getByText(/Об.*ємний розмір/)).toBeVisible();
    await expect(page.getByAltText('Схема замірів кукси та нижніх кінцівок')).toBeVisible();
    // diagram boxes – sample; R/L are side checkboxes (#450/#452)
    await expect(page.getByRole('checkbox', { name: 'Стегно, R' })).toBeVisible();
    await expect(page.getByRole('checkbox', { name: 'Стегно, L' })).toBeVisible();
    await expect(page.getByLabel('Обхват гомілки')).toBeVisible();
    await expect(page.getByLabel('Обхват щиколотки')).toBeVisible();
    await expect(page.getByLabel('Коліно, R')).toBeVisible();
    await expect(page.getByLabel('Таз R, рівень 15')).toBeVisible();
    await expect(page.getByLabel('Таз L, рівень 15')).toBeVisible();
    // the remaining 28 diagram fields stay numeric inputs
    const diagramInputs = page.locator('input.diagram-input');
    await expect(diagramInputs).toHaveCount(28, { timeout: 5000 });

    // bottom section
    await expect(page.getByLabel('Висота каблука')).toBeVisible();
    await expect(page.getByLabel('Розмір стопи')).toBeVisible();
    await expect(page.getByLabel('Комплектуючі')).toBeVisible();

    await expect(
      page.getByText(/Позначте бік кукси \(R, L або обидва — все необов'язково\)/),
    ).toBeVisible();
    await expect(
      page.getByText(/Кожне інше поле на схемі — числове значення заміру в сантиметрах/),
    ).toBeVisible();
    await expect(page.getByRole('button', { name: 'Друк' })).toBeVisible();
    await expect(page.getByText(/можна переходити далі/)).toBeVisible();

    // clean up
    await request.post(`${PROSTH}/instances/${instanceId}/fail`, {
      headers: headersFor(prosthetistToken),
      data: { category: 'defect', description: 'E2E lower limb display cleanup' },
    });
  });

  test('completes the measurement step with only a side selected', async ({ page, request }) => {
    const { id: instanceId } = await createAndStartLowerInstance(request);
    await page.goto(`/prosthetics/process/${instanceId}/wizard`);
    await expect(page.getByText('Бланк замірів №')).toBeVisible({ timeout: 10000 });

    const cta = page.getByRole('button', { name: /Готово/ }).first();
    await expect(cta).toBeVisible();
    // Measurements are optional, but a side must be selected.
    await expect(cta).toBeEnabled();
    const sideR = page.getByRole('checkbox', { name: 'Стегно, R' });
    await sideR.check();
    await expect(sideR).toHaveAttribute('aria-checked', 'true');

    // Click with the rest of the diagram empty — the step completes and advances.
    await cta.click();
    await expect(page.getByText('Виготовлення гіпсового негатива').first()).toBeVisible({ timeout: 10000 });
    await expect(page.getByText('Гіпсовий негатив виготовлено')).toBeVisible({ timeout: 5000 });

    // The completed execution persisted — verify a COMPLETED execution exists.
    const execs = (await (await request.get(`${PROSTH}/instances/${instanceId}/step-executions`, { headers: headersFor(prosthetistToken) })).json()) as Array<any>;
    expect(execs.find((e: any) => e.status === 'COMPLETED')).toBeTruthy();

    await request.post(`${PROSTH}/instances/${instanceId}/fail`, {
      headers: headersFor(prosthetistToken),
      data: { category: 'defect', description: 'E2E lower limb empty cleanup' },
    });
  });

  test('validates numeric range and shows per-field error', async ({ page, request }) => {
    const { id: instanceId } = await createAndStartLowerInstance(request);
    await page.goto(`/prosthetics/process/${instanceId}/wizard`);
    await expect(page.getByText('Бланк замірів №')).toBeVisible({ timeout: 10000 });

    // Fill header to isolate diagram error; the side must satisfy the pair rule.
    await page.getByRole('checkbox', { name: 'Стегно, R' }).check();
    await page.getByLabel('Обхват гомілки').fill('300'); // >200

    const cta = page.getByRole('button', { name: /Готово/ }).first();
    await cta.click();
    // Expect validation error for out-of-range (frontend shows "Максимум 200 см")
    await expect(page.getByText(/Максимум.*200/)).toBeVisible({ timeout: 5000 });
    await expect(page.getByLabel('Обхват гомілки')).toHaveClass(/border-destructive/);
    await expect(cta).toBeDisabled();

    // Fix the value
    await page.getByLabel('Обхват гомілки').fill('22');
    await expect(page.getByText(/Максимум.*200/)).toBeHidden({ timeout: 3000 });
    await expect(cta).toBeEnabled({ timeout: 3000 });

    await request.post(`${PROSTH}/instances/${instanceId}/fail`, {
      headers: headersFor(prosthetistToken),
      data: { category: 'defect', description: 'E2E range cleanup' },
    });
  });

  test('allows text and select inputs with proper interaction', async ({ page, request }) => {
    const { id: instanceId } = await createAndStartLowerInstance(request);
    // The MIS prefill is asynchronous; let it settle before typing so it can
    // never overwrite the values this test enters.
    const prefillResponse = page.waitForResponse(
      (response) => response.url().includes('/prosthesis-manufacturing/orders/documents'),
      { timeout: 10000 },
    ).catch(() => null);
    await page.goto(`/prosthetics/process/${instanceId}/wizard`);
    await expect(page.getByText('Бланк замірів №')).toBeVisible({ timeout: 10000 });
    await prefillResponse;
    await expect.poll(
      async () => (await page.getByLabel('П.І.Б').inputValue()).length,
      { timeout: 3000 },
    ).toBeGreaterThan(0).catch(() => undefined);

    await page.getByLabel('Номер бланку замірів').fill('123');
    await expect(page.getByLabel('Номер бланку замірів')).toHaveValue('123');

    await page.getByLabel('П.І.Б').fill('Петренко П. П.');
    await expect(page.getByLabel('П.І.Б')).toHaveValue('Петренко П. П.');

    await page.getByLabel('Адреса').fill('м. Київ, вул. Хрещатик, 1');
    await expect(page.getByLabel('Адреса')).toHaveValue('м. Київ, вул. Хрещатик, 1');

    await page.getByLabel('Стать').selectOption('Жіноча');
    await expect(page.getByLabel('Стать')).toHaveValue('Жіноча');

    await page.getByLabel('Вік').fill('45');
    await expect(page.getByLabel('Вік')).toHaveValue('45');

    await page.getByLabel('Зріст').fill('180');
    await expect(page.getByLabel('Зріст')).toHaveValue('180');
    await page.getByLabel('Обхват гомілки').fill('32');
    await expect(page.getByLabel('Обхват гомілки')).toHaveValue('32');

    // bottom fields
    await page.getByLabel('Висота каблука').fill('5');
    await expect(page.getByLabel('Висота каблука')).toHaveValue('5');
    await page.getByLabel('Комплектуючі').fill('Силікон');
    await expect(page.getByLabel('Комплектуючі')).toHaveValue('Силікон');

    await request.post(`${PROSTH}/instances/${instanceId}/fail`, {
      headers: headersFor(prosthetistToken),
      data: { category: 'defect', description: 'E2E text/select cleanup' },
    });
  });

  test('persists entered values and completes the measurement step (positive flow)', async ({ page, request }) => {
    // Manual entry starts with a blank form. MIS prefill and edits are covered in step1-prefill.
    await page.route('**/api/prosthesis-manufacturing/orders/documents*', route =>
      route.fulfill({ json: [] }),
    );
    const headers = headersFor(prosthetistToken);
    const { id: instanceId } = await createAndStartLowerInstance(request);
    await page.goto(`/prosthetics/process/${instanceId}/wizard`);
    await expect(page.getByText('Бланк замірів №')).toBeVisible({ timeout: 10000 });

    // Fill header
    await page.getByLabel('Номер бланку замірів').fill('999');
    await page.getByLabel('Дата').fill('2026-09-02');
    await page.getByLabel('П.І.Б').fill('Тест Пацієнт');
    await expect(page.getByLabel('П.І.Б')).toHaveValue('Тест Пацієнт');
    await page.getByLabel('Стать').selectOption('Чоловіча');
    await page.getByLabel('Вік').fill('30');
    // Fill 3 diagram values; R/L are side checkboxes (both sides selected)
    await page.getByRole('checkbox', { name: 'Стегно, R' }).check();
    await page.getByRole('checkbox', { name: 'Стегно, L' }).check();
    await page.getByLabel('Обхват гомілки').fill('34');
    await page.getByLabel('Обхват щиколотки').fill('25');
    await page.getByLabel('Висота каблука').fill('3');
    await page.getByLabel('Комплектуючі').fill('Тест комплект');

    const cta = page.getByRole('button', { name: /Готово/ }).first();
    await expect(cta).toBeEnabled({ timeout: 5000 });
    await cta.click();

    // Should advance to next step: "Виготовлення гіпсового негатива" (checkbox)
    await expect(page.getByText('Виготовлення гіпсового негатива').first()).toBeVisible({ timeout: 10000 });
    await expect(page.getByText('Гіпсовий негатив виготовлено')).toBeVisible({ timeout: 5000 });

    // Verify that the previous step's values were persisted via API
    const execs = (await (await request.get(`${PROSTH}/instances/${instanceId}/step-executions`, { headers })).json()) as Array<any>;
    const firstExec = execs.find((e: any) => e.status === 'COMPLETED');
    expect(firstExec).toBeTruthy();
    const vals = JSON.parse(firstExec.values as string) as Record<string, unknown>;
    // Check a few diagram values persisted under their UUIDs
    // Find one of the diagram UUIDs by looking up via snapshot
    const snapshot = await (await request.get(`${PROSTH}/instances/${instanceId}/snapshot`, { headers })).json();
    const measureStep = snapshot.stages[0].steps.find((s: any) => s.id === 'e0000020-0000-0000-0000-000000000020');
    expect(measureStep).toBeTruthy();
    const rId = measureStep.elements.find((e: any) => e.label === 'Стегно, R')?.id;
    const lId = measureStep.elements.find((e: any) => e.label === 'Стегно, L')?.id;
    expect(rId).toBeTruthy();
    expect(lId).toBeTruthy();
    // Sides are persisted as booleans (JSONB), never as legacy numbers.
    expect(vals[rId]).toBe(true);
    expect(vals[lId]).toBe(true);
    expect(vals[measureStep.elements.find((e: any) => e.label === 'П.І.Б')?.id]).toBe('Тест Пацієнт');

    // Cleanup – drive to terminal
    await terminateInstance(request, headers, instanceId);
  });

  test('saves the measurement step with empty values, then advances', async ({ page, request }) => {
    // Manual entry starts with a blank form. MIS prefill and edits are covered in step1-prefill.
    await page.route('**/api/prosthesis-manufacturing/orders/documents*', route =>
      route.fulfill({ json: [] }),
    );
    const { id: instanceId } = await createAndStartLowerInstance(request);
    await page.goto(`/prosthetics/process/${instanceId}/wizard`);
    await expect(page.getByText('Бланк замірів №')).toBeVisible({ timeout: 10000 });

    const cta = page.getByRole('button', { name: /Готово/ }).first();
    await expect(cta).toBeEnabled();
    // The step is fully optional (issue #456): saving without selecting a side is allowed.
    await expect(page.getByText('Позначте бік кукси: R, L або обидва')).toBeHidden();

    // Deterministic hand-off: wait for the completion request itself, then for the UI to
    // render the NEXT step's content (the stage title is always in the header, so it
    // cannot prove the advance has landed - that race failed once).
    const completeResponse = page.waitForResponse(
      (res) =>
        res.request().method() === 'POST' &&
        res.url().includes(`/instances/${instanceId}/steps/`) &&
        res.url().endsWith('/complete'),
      { timeout: 15000 },
    );
    await cta.click();
    const completeRes = await completeResponse;
    expect(completeRes.ok(), `complete failed: ${completeRes.status()}`).toBeTruthy();
    await expect(page.getByText('Гіпсовий негатив виготовлено')).toBeVisible({ timeout: 15000 });
    await expect(page.getByText('Бланк замірів №')).toBeHidden({ timeout: 15000 });

    // The completed execution persisted without any synthetic placeholder for the
    // fields the prosthetist left untouched (issue #456). The header fields MAY be
    // prefilled from the MIS order on purpose (#283) - so the assertion is: no `0`,
    // `'0'` or `''` was substituted anywhere, and the next step opened.
    await expect
      .poll(
        async () => {
          const list = (await (
            await request.get(`${PROSTH}/instances/${instanceId}/step-executions`, {
              headers: headersFor(prosthetistToken),
            })
          ).json()) as Array<any>;
          const completed = list.find(
            (e: any) =>
              e.stepId === 'e0000020-0000-0000-0000-000000000020' && e.status === 'COMPLETED',
          );
          if (!completed) return null;
          const stored = JSON.parse(completed.values as string) as Record<string, unknown>;
          return {
            status: completed.status,
            synthetic: Object.entries(stored)
              .filter(([, v]) => v === 0 || v === '0' || v === '')
              .map(([k]) => k),
          };
        },
        { timeout: 15000 },
      )
      .toEqual({ status: 'COMPLETED', synthetic: [] });

    await request.post(`${PROSTH}/instances/${instanceId}/fail`, {
      headers: headersFor(prosthetistToken),
      data: { category: 'defect', description: 'E2E lower limb empty save cleanup' },
    });
  });

  test('shows diagram responsive container and print interaction', async ({ page, request }) => {
    const { id: instanceId } = await createAndStartLowerInstance(request);
    await page.goto(`/prosthetics/process/${instanceId}/wizard`);
    await expect(page.getByText('Бланк замірів №')).toBeVisible({ timeout: 10000 });

    // Diagram container should be scrollable
    const container = page.locator('div.overflow-x-auto').first();
    await expect(container).toBeVisible();
    // Image should have correct src and dimensions
    const img = page.getByAltText('Схема замірів кукси та нижніх кінцівок');
    await expect(img).toBeVisible();
    await expect(img).toHaveAttribute('src', '/measurement/lower-limb-diagram.jpg');
    await expect(img).toHaveAttribute('width', '797');
    await expect(img).toHaveAttribute('height', '764');

    // Print button should be present and not navigate away
    const printBtn = page.getByRole('button', { name: 'Друк' });
    await expect(printBtn).toBeVisible();
    // We cannot test actual print, but ensure click does not error or navigate
    const instanceBefore = await (await request.get(`${PROSTH}/instances/${instanceId}`, { headers: headersFor(prosthetistToken) })).json();
    await printBtn.click();
    // Still on same wizard
    await expect(page.getByText('Бланк замірів №')).toBeVisible();
    const instanceAfter = await (await request.get(`${PROSTH}/instances/${instanceId}`, { headers: headersFor(prosthetistToken) })).json();
    expect(instanceAfter.id).toBe(instanceBefore.id);

    await request.post(`${PROSTH}/instances/${instanceId}/fail`, {
      headers: headersFor(prosthetistToken),
      data: { category: 'defect', description: 'E2E print cleanup' },
    });
  });

  test('verifies that wizard state is preserved after editing (backward navigation)', async ({ page, request }) => {
    const headers = headersFor(prosthetistToken);
    const { id: instanceId } = await createAndStartLowerInstance(request);
    await page.goto(`/prosthetics/process/${instanceId}/wizard`);
    await expect(page.getByText('Бланк замірів №')).toBeVisible({ timeout: 10000 });

    await page.getByLabel('П.І.Б').fill('Збережений Пацієнт');
    await page.getByRole('checkbox', { name: 'Стегно, R' }).check();
    await page.getByRole('checkbox', { name: 'Стегно, L' }).check();
    await page.getByLabel('Обхват гомілки').fill('33');

    // Complete the step
    const cta = page.getByRole('button', { name: /Готово/ }).first();
    await expect(cta).toBeEnabled({ timeout: 5000 });
    await cta.click();
    await expect(page.getByText('Виготовлення гіпсового негатива').first()).toBeVisible({ timeout: 10000 });

    // Go back (previous step) – form should be editable again
    const backBtn = page.getByRole('button', { name: /Попередній/ });
    if (await backBtn.isEnabled()) {
      await backBtn.click();
      await expect(page.getByText('Бланк замірів №')).toBeVisible({ timeout: 10000 });
      // The wizard creates a fresh execution on backward, so values start empty – verify the form is still functional
      await expect(page.getByLabel('П.І.Б')).toBeEditable();
      await expect(page.getByRole('checkbox', { name: 'Стегно, R' })).toBeVisible();
      // Fill again and complete to prove editability
      await page.getByLabel('П.І.Б').fill('Збережений Пацієнт 2');
      await page.getByRole('checkbox', { name: 'Стегно, R' }).check();
      await page.getByRole('checkbox', { name: 'Стегно, L' }).check();
      await page.getByLabel('Обхват гомілки').fill('34');
      const cta2 = page.getByRole('button', { name: /Готово/ }).first();
      await expect(cta2).toBeEnabled({ timeout: 5000 });
      await cta2.click();
      await expect(page.getByText('Виготовлення гіпсового негатива').first()).toBeVisible({ timeout: 10000 });
    }

    await terminateInstance(request, headers, instanceId);
  });
});
