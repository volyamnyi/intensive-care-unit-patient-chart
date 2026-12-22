import { expect, type APIRequestContext, type Page } from '@playwright/test';
import { completeInstanceViaApi, dismissPpeScreen } from './prosthetics-flow';

export async function completeUpperLimbWizard(
  page: Page,
  request: APIRequestContext,
  maxSteps = 50,
  afterStep?: (step: number) => Promise<unknown>,
) {
  const activeId = page.url().match(/\/process\/([0-9a-f-]+)/)?.[1];
  try {
    const progress = page.getByText(/Крок \d+ з \d+ · загалом/);
    const complete = page.getByRole('button', { name: /Готово →|Завершити процес/ });
    expect(activeId).toBeDefined();
    for (let step = 0; step < maxSteps; step++) {
      await expect(progress).toBeVisible();
      const before = await progress.innerText();
      await fillRequiredFields(page);
      await expect(complete).toBeEnabled();
      const finalStep = (await complete.innerText()).includes('Завершити процес');
      const [response] = await Promise.all([
        page.waitForResponse(r => r.request().method() === 'POST'
          && r.url().includes(`/instances/${activeId}/steps/`) && r.url().endsWith('/complete'),
        { timeout: 10000 }),
        // A successful submission reloads the wizard document, even for the final step.
        page.waitForEvent('framenavigated', {
          predicate: frame => frame === page.mainFrame() && frame.url().endsWith('/wizard'),
          timeout: 15000,
        }),
        complete.click(),
      ]);
      expect(response.status(), before).toBe(200);
      if (finalStep) {
        const summary = page.getByRole('button', { name: 'Переглянути підсумок' });
        await expect(summary).toBeVisible();
        await summary.click();
        await expect(page).toHaveURL(/\/done$/);
        return;
      }
      await expect(progress).toBeVisible();
      await expect(progress).not.toHaveText(before);
      await afterStep?.(step + 1);
    }
    throw new Error('Wizard did not reach COMPLETED');
  } catch (error) {
    if (activeId) await completeInstanceViaApi(request, activeId);
    throw error;
  }
}

async function fillRequiredFields(page: Page) {
  // Upper-limb steps sit behind a standalone PPE screen (photos + «Готово»):
  // confirm it first, otherwise the step fields are not rendered at all.
  await dismissPpeScreen(page);

  // Fill measurement form fields first (inputmode=decimal, sanitized to digits) —
  // the «Зняття мірок (з пацієнтом)» step needs ≥3 non-blank values to advance.
  const measurementInputs = page.locator('input.measurement-field:visible, input[inputmode="decimal"]:visible');
  const measCount = await measurementInputs.count();
  for (let i = 0; i < measCount; i++) {
    const input = measurementInputs.nth(i);
    const value = await input.inputValue();
    if (!value) {
      await input.scrollIntoViewIfNeeded().catch(() => {});
      await input.fill('180');
    }
  }

  // Fill text inputs (measurement fields excluded — handled above)
  const textInputs = page.locator('input[type="text"]:not([inputmode]):visible, input:not([type]):visible');
  const textCount = await textInputs.count();
  for (let i = 0; i < textCount; i++) {
    const input = textInputs.nth(i);
    const value = await input.inputValue();
    if (!value) {
      // Resource inputs sit near the bottom of the viewport where Playwright's actionability
      // check fails (elementFromPoint at the element center is null) — scroll them into view first.
      await input.scrollIntoViewIfNeeded().catch(() => {});
      await input.fill(`Test value ${i + 1}`);
    }
  }

  // Fill numeric inputs (the «Вимірювання кукси» fields require 100–400 / 100–350; the inputs
  // carry no HTML min attribute, so use a fixed value valid for this template)
  const numericInputs = page.locator('input[type="number"]:visible');
  const numCount = await numericInputs.count();
  for (let i = 0; i < numCount; i++) {
    const input = numericInputs.nth(i);
    const value = await input.inputValue();
    if (!value) {
      await input.scrollIntoViewIfNeeded().catch(() => {});
      await input.fill('200');
    }
  }

  // Keep indices stable when toggling changes the set of unchecked controls.
  const checkboxes = page.getByRole('checkbox');
  for (let i = 0; i < await checkboxes.count(); i++) {
    const checkbox = checkboxes.nth(i);
    if (await checkbox.isDisabled() || await checkbox.isChecked()) continue;
    if (await checkbox.evaluate(el => !!el.closest('[data-testid="upper-limb-side-group"]'))) continue;
    await checkbox.evaluate(el => el.scrollIntoView({ block: 'center', behavior: 'instant' }));
    await checkbox.click();
    await expect(checkbox).toBeChecked();
  }

  // Fill textareas
  const textareas = page.locator('textarea:visible');
  const textareaCount = await textareas.count();
  for (let i = 0; i < textareaCount; i++) {
    const textarea = textareas.nth(i);
    await textarea.scrollIntoViewIfNeeded().catch(() => {});
    const value = await textarea.inputValue();
    if (!value) {
      await textarea.fill(`Test note ${i + 1}`);
    }
  }

  // Select dropdown options
  const selects = page.locator('select:visible');
  const selectCount = await selects.count();
  for (let i = 0; i < selectCount; i++) {
    const select = selects.nth(i);
    // Read-only steps (e.g. the measurement review) render a disabled blank;
    // selecting there would wait forever for the control to become enabled.
    if (!(await select.isVisible().catch(() => false))) continue;
    if (!(await select.isEnabled().catch(() => false))) continue;
    const options = await select.locator('option').count();
    if (options > 1) {
      await select.selectOption({ index: 1 });
    }
  }
}
