import { expect, test, type APIRequestContext, type Page } from '@playwright/test';
import {
  completeCurrentStepViaApi,
  createInstanceForTemplate,
  dismissPpeScreen,
} from '../../helpers/prosthetics-flow';
import { headersFor, login, PROSTH, terminateInstance } from '../../helpers/tp-ll-02-flow';
import { testUser } from '../../helpers/test-users';

/**
 * #491 — TP-UL-01 / TP-UL-02 measurement form acceptance.
 *
 * Structure: left 10 fields, top-right 5 (2 squares + 3 circles, exact
 * Lovable reference), bottom-right 7 original fields; 22 independent inputs
 * for UL-02 and 17 keys for UL-01. Side is exclusive; four mm fields are optional; #490 restore
 * applies to the measurement step and to intermediate checklist steps.
 */
const UL01_STEP = 'e0000002-0000-0000-0000-000000000002';
const UL02_STEP = 'e0000100-0000-0000-0000-000000000100';
const UL02_REVIEW_STEP = 'e0000104-0000-0000-0000-000000000104';

const EXTRA_FIELDS = [
  { label: 'Довжина передпліччя контрлатеральної кінцівки (мм)', value: '250' },
  { label: "Обхват п'ястка контрлатеральної кінцівки (мм)", value: '210' },
  { label: 'Поперечний переріз в зоні надвиростків (мм)', value: '95' },
  { label: 'Поперечний переріз в зоні над надвиростками (мм)', value: '100' },
];

const created: string[] = [];
let ul02InstanceId = '';

async function authHeaders(request: APIRequestContext) {
  const token = await login(request, testUser(7).login, testUser(7).password);
  return headersFor(token);
}

async function instanceJson(request: APIRequestContext, headers: Record<string, string>, id: string) {
  const res = await request.get(`${PROSTH}/instances/${id}`, { headers });
  expect(res.ok(), `GET instance failed: ${res.status()}`).toBeTruthy();
  return res.json();
}

async function savedValues(
  request: APIRequestContext,
  headers: Record<string, string>,
  id: string,
  stepId: string,
): Promise<Record<string, unknown>> {
  const instance = await instanceJson(request, headers, id);
  const raw = instance.priorStepValues?.[stepId];
  expect(raw, `priorStepValues[${stepId}] must exist`).toBeTruthy();
  return JSON.parse(raw);
}

/**
 * Waits for the current wizard step to settle: either the standalone PPE screen
 * or the measurement blank. Confirms the PPE screen when it is shown, so the
 * caller always ends up on the step itself.
 */
async function awaitMeasurementStep(page: Page): Promise<boolean> {
  const screen = page.getByTestId('ppe-screen');
  const blank = page.getByTestId('upper-limb-side-group');
  await expect(screen.or(blank).first()).toBeVisible({ timeout: 20000 });
  const shown = (await screen.count()) > 0;
  if (shown) {
    await expect(screen).toHaveCount(1);
    await page.getByRole('button', { name: 'Готово', exact: true }).click();
    await expect(screen).toHaveCount(0);
  }
  await expect(blank).toBeVisible({ timeout: 20000 });
  return shown;
}

/**
 * Opens the wizard and skips the standalone PPE screen (upper-limb steps are
 * preceded by it; the step card is not rendered until «Готово» is pressed).
 * Returns whether a PPE screen was shown, so callers can assert the gate.
 */
async function openWizard(page: Page, instanceId: string): Promise<boolean> {
  await page.goto(`/prosthetics/process/${instanceId}/wizard`);
  return awaitMeasurementStep(page);
}

async function expectBlankPanels(page: Page) {
  const form1 = page.getByTestId('upper-limb-form1-panel');
  const stump = page.getByTestId('upper-limb-stump-panel');
  const form2 = page.getByTestId('upper-limb-form2-panel');
  await expect(form1).toBeVisible();
  await expect(stump).toBeVisible();
  await expect(form2).toBeVisible();
  await expect(form1.getByRole('textbox')).toHaveCount(10);
  await expect(stump.getByRole('textbox')).toHaveCount(5);
  await expect(form2.getByRole('textbox')).toHaveCount(7);
  await expect(page.locator('input.diagram-input')).toHaveCount(22);
  for (const field of EXTRA_FIELDS) {
    await expect(page.getByLabel(field.label, { exact: true })).toBeVisible();
  }
}

async function fillMeasurement(page: Page, route: 'UL01' | 'UL02') {
  await page
    .getByRole('combobox', { name: 'Сторона ампутації (R - права; L - ліва)' })
    .selectOption('R');
  await page.getByRole('checkbox', { name: 'Білатеральний' }).click();
  await page.getByLabel('Обхват грудей', { exact: true }).fill('95');
  await page.getByLabel('Обхват пахви', { exact: true }).fill('35');
  await page.getByLabel('Обхват передпліччя', { exact: true }).fill('25');

  const upper = page.getByLabel('Ширина передпліччя (схема кукси)', { exact: true });
  const lower = page.getByLabel('Ширина передпліччя', { exact: true });
  await upper.fill('95');
  if (route === 'UL02') {
    await expect(lower).toHaveValue('');
    await lower.fill('70');
    await expect(upper).toHaveValue('95');
  } else {
    await expect(lower).toHaveValue('95');
  }

  for (const field of EXTRA_FIELDS) {
    await page.getByLabel(field.label, { exact: true }).fill(field.value);
  }
}

test.describe.configure({ mode: 'serial' });

test.describe('TP-UL-01 / TP-UL-02 measurement form (#491)', () => {
  test.afterAll(async ({ playwright }) => {
    if (created.length === 0) return;
    const api = await playwright.request.newContext();
    try {
      const headers = await authHeaders(api);
      for (const id of created) {
        await terminateInstance(api, headers, id).catch(() => undefined);
      }
    } finally {
      await api.dispose();
    }
  });

  test('UL-02: structure, exclusive side and responsive layout', async ({ page, request }) => {
    ul02InstanceId = await createInstanceForTemplate(request, 'TP-UL-02');
    created.push(ul02InstanceId);
    const ppeShown = await openWizard(page, ul02InstanceId);

    // Upper-limb steps are preceded by the standalone PPE screen: the nitrile
    // photo is shown before the step, and the step card only follows «Готово».
    expect(ppeShown).toBe(true);

    await expect(page.getByRole('group', { name: 'Сторона ампутації' })).toBeVisible();
    const sideSelect = page.getByRole('combobox', {
      name: 'Сторона ампутації (R - права; L - ліва)',
    });
    const bilateral = page.getByRole('checkbox', { name: 'Білатеральний' });
    await expect(sideSelect).toBeVisible();
    await expect(bilateral).toBeVisible();
    await expect(sideSelect.locator('option')).toHaveCount(3); // placeholder + R + L
    await expectBlankPanels(page);

    // The dropdown holds exactly one side; the bilateral flag is independent.
    await sideSelect.selectOption('R');
    await expect(sideSelect).toHaveValue('R');
    await sideSelect.selectOption('L');
    await expect(sideSelect).toHaveValue('L');

    await bilateral.click();
    await expect(bilateral).toHaveAttribute('aria-checked', 'true');
    await expect(sideSelect).toHaveValue('L');

    await bilateral.click();
    await expect(bilateral).toHaveAttribute('aria-checked', 'false');

    for (const width of [360, 768, 1280]) {
      await page.setViewportSize({ width, height: 900 });
      // Crossing the 640px breakpoint swaps ProcessLayout trees, which remounts
      // the wizard (and drops its local state). Wait for the tree swap to settle
      // before touching the step, then confirm the PPE screen if it reappeared.
      const mobileNav = page.getByRole('navigation', { name: 'Навігація процесу' });
      if (width < 640) {
        await expect(mobileNav).toBeVisible({ timeout: 15000 });
      } else {
        await expect(mobileNav).toHaveCount(0, { timeout: 15000 });
      }
      await awaitMeasurementStep(page);
      await expect(page.getByTestId('upper-limb-side-group')).toBeVisible();
      for (const field of EXTRA_FIELDS) {
        await expect(page.getByLabel(field.label, { exact: true })).toBeVisible();
      }
      const overflow = await page.evaluate(
        () => document.documentElement.scrollWidth - window.innerWidth,
      );
      expect(overflow, `horizontal overflow at ${width}px`).toBeLessThanOrEqual(1);
    }
  });

  test('UL-02: persists values, read-only review and restores on backward', async ({
    page,
    request,
  }) => {
    const headers = await authHeaders(request);
    await openWizard(page, ul02InstanceId);
    await fillMeasurement(page, 'UL02');

    const completeResponse = page.waitForResponse(
      (response) =>
        response.request().method() === 'POST' &&
        /\/steps\/.+\/complete$/.test(response.url()),
    );
    await page.getByRole('button', { name: 'Готово →' }).click();
    expect((await completeResponse).ok()).toBeTruthy();
    await expect(page.getByText(/Виготовлення гіпсового негатива/).first()).toBeVisible({
      timeout: 20000,
    });

    const saved = await savedValues(request, headers, ul02InstanceId, UL02_STEP);
    expect(saved).toMatchObject({
      amputation_side: 'R',
      bilateral: true,
      chest_circumference: '95',
      axilla_circumference: '35',
      forearm_circumference: '25',
      stump_forearm_width: '95',
      forearm_width: '70',
      contralateral_forearm_length_mm: '250',
      contralateral_palm_circumference_mm: '210',
      epicondyle_cross_section_mm: '95',
      above_epicondyle_cross_section_mm: '100',
    });

    // Drive to the read-only review step (2.2) through the API.
    for (let i = 0; i < 3; i++) {
      await completeCurrentStepViaApi(request, ul02InstanceId);
    }
    const atReview = await instanceJson(request, headers, ul02InstanceId);
    expect(atReview.currentStepId).toBe(UL02_REVIEW_STEP);

    await openWizard(page, ul02InstanceId);
    const reviewSide = page.getByRole('combobox', {
      name: 'Сторона ампутації (R - права; L - ліва)',
    });
    await expect(reviewSide).toHaveValue('R');
    await expect(reviewSide).toBeDisabled();
    await expect(page.getByRole('checkbox', { name: 'Білатеральний' })).toHaveAttribute(
      'aria-checked',
      'true',
    );
    await expect(page.getByLabel('Обхват грудей', { exact: true })).toBeDisabled();
    await expect(page.getByLabel('Обхват грудей', { exact: true })).toHaveValue('95');
    await expect(page.getByLabel('Ширина передпліччя (схема кукси)', { exact: true })).toHaveValue('95');
    await expect(page.getByLabel('Ширина передпліччя', { exact: true })).toHaveValue('70');
    for (const field of EXTRA_FIELDS) {
      const input = page.getByLabel(field.label, { exact: true });
      await expect(input).toBeDisabled();
      await expect(input).toHaveValue(field.value);
    }

    // 2.2 -> 2.1 -> 1.3 -> 1.2 -> 1.1. #490 restores every step, so the 2.1
    // checklist must be checked as well.
    await page.getByRole('button', { name: /Попередній/ }).click();
    await expect(page.getByText(/Виготовлення гіпсового позитива/).first()).toBeVisible({
      timeout: 20000,
    });
    await dismissPpeScreen(page, 3000);
    const positiveRow = page
      .locator('label', { hasText: 'Гіпсовий позитив виготовлено' })
      .first();
    await expect(positiveRow.getByRole('checkbox')).toHaveAttribute('aria-checked', 'true');

    for (const stepName of [
      /Перевірка якості гіпсового негатива/,
      /Виготовлення гіпсового негатива/,
      /Зняття мірок/,
    ]) {
      await page.getByRole('button', { name: /Попередній/ }).click();
      await expect(page.getByText(stepName).first()).toBeVisible({ timeout: 20000 });
      // Re-entering a step shows its PPE screen again before the card (the step
      // values are restored behind it).
      await dismissPpeScreen(page, 3000);
    }

    // The last hop lands on the measurement step; make sure its PPE screen is
    // confirmed before asserting the restored blank.
    await awaitMeasurementStep(page);

    await expect(
      page.getByRole('combobox', { name: 'Сторона ампутації (R - права; L - ліва)' }),
    ).toHaveValue('R');
    await expect(page.getByRole('checkbox', { name: 'Білатеральний' })).toHaveAttribute(
      'aria-checked',
      'true',
    );
    await expect(page.getByLabel('Обхват грудей', { exact: true })).toHaveValue('95');
    await expect(page.getByLabel('Ширина передпліччя (схема кукси)', { exact: true })).toHaveValue('95');
    await expect(page.getByLabel('Ширина передпліччя', { exact: true })).toHaveValue('70');
    await expect(page.getByLabel('Обхват пахви', { exact: true })).toHaveValue('35');
    await expect(page.getByLabel('Обхват передпліччя', { exact: true })).toHaveValue('25');
    for (const field of EXTRA_FIELDS) {
      await expect(page.getByLabel(field.label, { exact: true })).toHaveValue(field.value);
    }

    const pdf = await request.post(`${PROSTH}/instances/${ul02InstanceId}/pdf`, { headers });
    expect(pdf.ok()).toBeTruthy();
    const bytes = await pdf.body();
    expect(bytes.subarray(0, 4).toString()).toBe('%PDF');
  });

  test('UL-01: standalone PPE screen, same blank and persistence', async ({ page, request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    created.push(instanceId);

    // The PPE screen is shown BEFORE the step, outside the step card: the
    // photo and «Готово», no step fields, no acknowledgment checkbox.
    await page.goto(`/prosthetics/process/${instanceId}/wizard`);
    const ppeScreen = page.getByTestId('ppe-screen');
    await expect(ppeScreen).toBeVisible({ timeout: 20000 });
    await expect(ppeScreen.getByText('Перевірте все необхідне').first()).toBeVisible();
    await expect(
      ppeScreen.getByAltText(/нестерильні оглядові нітрилові рукавички/i),
    ).toBeVisible();
    await expect(
      ppeScreen.getByText('Нестерильні оглядові нітрилові рукавички').first(),
    ).toBeVisible();
    await expect(page.getByTestId('upper-limb-form1-panel')).toHaveCount(0);
    await expect(page.getByRole('checkbox')).toHaveCount(0);

    await page.getByRole('button', { name: 'Готово', exact: true }).click();
    await expect(ppeScreen).toHaveCount(0);
    await expectBlankPanels(page);
    // The acknowledgment checkbox is gone from the step card.
    await expect(
      page.getByRole('checkbox', { name: /Нестерильні оглядові нітрилові рукавички/ }),
    ).toHaveCount(0);

    const completeButton = page.getByRole('button', { name: 'Готово →' });
    await fillMeasurement(page, 'UL01');
    await expect(completeButton).toBeEnabled();

    const completeResponse = page.waitForResponse(
      (response) =>
        response.request().method() === 'POST' &&
        /\/steps\/.+\/complete$/.test(response.url()),
    );
    await completeButton.click();
    expect((await completeResponse).ok()).toBeTruthy();
    await expect(page.getByText(/Виготовлення гіпсового негатива/).first()).toBeVisible({
      timeout: 20000,
    });

    const headers = await authHeaders(request);
    const saved = await savedValues(request, headers, instanceId, UL01_STEP);
    expect(saved).toMatchObject({
      'ppe-measurement-non-sterile-gloves': true,
      amputation_side: 'R',
      bilateral: true,
      chest_circumference: '95',
      axilla_circumference: '35',
      forearm_circumference: '25',
      contralateral_forearm_length_mm: '250',
      above_epicondyle_cross_section_mm: '100',
    });
  });

  test('API: invalid side/extra are rejected, legacy payload passes', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-02');
    created.push(instanceId);
    const headers = await authHeaders(request);
    const instance = await instanceJson(request, headers, instanceId);
    expect(instance.currentStepId).toBe(UL02_STEP);
    const executionId = instance.currentExecutionId;
    expect(executionId).toBeTruthy();
    const completeUrl = `${PROSTH}/instances/${instanceId}/steps/${executionId}/complete`;
    const base = {
      chest_circumference: '180',
      axilla_circumference: '180',
      forearm_circumference: '180',
    };

    const invalidSide = await request.post(completeUrl, {
      headers,
      data: { values: JSON.stringify({ ...base, amputation_side: 'INVALID' }) },
    });
    expect(invalidSide.status()).toBe(400);

    const invalidExtra = await request.post(completeUrl, {
      headers,
      data: { values: JSON.stringify({ ...base, contralateral_forearm_length_mm: 'abc' }) },
    });
    expect(invalidExtra.status()).toBe(400);

    const invalidBilateral = await request.post(completeUrl, {
      headers,
      data: { values: JSON.stringify({ ...base, bilateral: 'yes' }) },
    });
    expect(invalidBilateral.status()).toBe(400);

    const legacy = await request.post(completeUrl, {
      headers,
      data: { values: JSON.stringify(base) },
    });
    expect(legacy.ok()).toBeTruthy();
  });
});