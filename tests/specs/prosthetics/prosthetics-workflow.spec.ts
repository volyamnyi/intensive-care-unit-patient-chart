import { test, expect, Page } from '@playwright/test';
import { mkdirSync, existsSync, writeFileSync, appendFileSync } from 'fs';
import { completeUpperLimbWizard } from '../../helpers/upper-limb-wizard';
import { testUser } from '../../helpers/test-users';

const CONFIG = {
  screenshotDir: 'screenshots/prosthetics-workflow',
  logFile: 'test-results/prosthetics-workflow-log.txt',
  maxWizardSteps: 50,
  baseUrl: 'http://localhost:5173',
};

let stepCounter = 0;
let currentPhase = '';

function log(msg: string) {
  const ts = new Date().toISOString();
  const line = `[${ts}] ${msg}`;
  console.log(line);
  if (!existsSync('test-results')) mkdirSync('test-results', { recursive: true });
  try { appendFileSync(CONFIG.logFile, line + '\n'); } catch { writeFileSync(CONFIG.logFile, line + '\n'); }
}

function logStep(action: string, details?: string) {
  stepCounter++;
  log(`STEP ${stepCounter} [${currentPhase}]: ${action}${details ? ' | ' + details : ''}`);
}

async function screenshot(page: Page, name: string): Promise<string> {
  if (!existsSync(CONFIG.screenshotDir)) mkdirSync(CONFIG.screenshotDir, { recursive: true });
  const file = `${CONFIG.screenshotDir}/${String(stepCounter).padStart(3, '0')}-${name}.png`;
  await page.screenshot({ path: file });
  return file;
}

test.describe('Prosthetics Workflow Verification', () => {
  test.beforeAll(async () => {
    if (!existsSync('test-results')) mkdirSync('test-results', { recursive: true });
    writeFileSync(CONFIG.logFile, `=== Prosthetics Workflow Test - ${new Date().toISOString()} ===\n\n`);
  });

  test('Full prosthetics workflow: Dashboard → Patient → Order → Template → Wizard → Done', async ({ page, request }) => {
    test.setTimeout(300000);

    // ===== QUICK LOGIN =====
    // Resilient: with the prosthetist storage state the app is already authenticated
    // (a fresh /login visit redirects to /select), otherwise log in via the form.
    logStep('Quick login');
    await page.goto(`${CONFIG.baseUrl}/prosthetics`);
    if (await page.locator('#login').isVisible({ timeout: 5000 }).catch(() => false)) {
      await page.locator('#login').fill(testUser(7).login);
      await page.locator('#password').fill(testUser(7).password);
      await page.getByRole('button', { name: /Увійти/i }).first().click();
      await page.waitForURL('**/prosthetics**', { timeout: 15000 });
    }
    await screenshot(page, '01-logged-in');
    log('✓ Logged in');

    // ===== PHASE 1: DASHBOARD (Screen 2) =====
    currentPhase = 'DASHBOARD';
    log(`\n--- ${currentPhase} ---`);

    await test.step('Verify Dashboard (Spec 2.2)', async () => {
      logStep('Verify dashboard elements');
      const newProcessBtn = page.getByRole('button', { name: /Новий процес/i }).or(page.getByText(/Новий процес/i)).first();
      await expect(newProcessBtn).toBeVisible({ timeout: 10000 });
      log('✓ New Process button visible');
      await screenshot(page, '02-dashboard');
    });

    // ===== PHASE 2: PATIENT SELECTION (Screen 3) =====
    currentPhase = 'PATIENT SELECTION';
    log(`\n--- ${currentPhase} ---`);

    await test.step('Navigate to patient selection (Spec 2.3.1)', async () => {
      logStep('Click New Process');
      const btn = page.getByRole('button', { name: /Новий процес/i }).or(page.getByText(/Новий процес/i)).first();
      await btn.click();
      await page.waitForURL('**/select-patient**', { timeout: 10000 });
      await screenshot(page, '03-patient-selection');
      log('✓ On patient selection screen');
    });

    await test.step('Search and select patient (Spec 2.3.1)', async () => {
      logStep('Search for Сніжко');
      const searchInput = page.getByPlaceholder(/Пошук|ПІБ|ID/i).or(page.locator('input[type="text"], input[type="search"]').first());
      await searchInput.first().fill('Сніжко');
      const patient = page.getByRole('row').filter({ hasText: 'Сніжко Іван Петрович' });
      await patient.getByRole('button', { name: 'Обрати' }).click();
      await expect(page).toHaveURL(/select-order/);
    });

    // ===== PHASE 3: ORDER SELECTION (Screen 4) =====
    currentPhase = 'ORDER SELECTION';
    log(`\n--- ${currentPhase} ---`);

    await test.step('Select order (Spec 2.3.2)', async () => {
      logStep('Select order');
      const order = page.getByTestId('mis-order-documents').getByRole('row')
        .filter({ hasText: 'Замовлення на протез верхньої кінцівки' });
      await order.getByRole('button', { name: 'Обрати' }).click();
      await expect(page).toHaveURL(/review-order/, { timeout: 15000 });
    });

    // ===== PHASE 4: TECHNOLOGY ROUTE (review screen) =====
    currentPhase = 'TECHNOLOGY ROUTE';
    log(`\n--- ${currentPhase} ---`);

    await test.step('Pick the route and start the process (Spec 2.3.3/2.3.4)', async () => {
      logStep('Pick the route on review, then start');

      const routeGroup = page.getByRole('radiogroup', { name: 'Технологічні маршрути' });
      await routeGroup.locator('label').filter({ hasText: 'TP-UL-01' }).click();
      await expect(routeGroup.getByRole('radio', { name: /TP-UL-01/ })).toBeChecked();

      const startBtn = page.getByRole('button', { name: 'Старт' });
      await expect(startBtn).toBeEnabled({ timeout: 15000 });
      await startBtn.click();
      log('✓ «Старт» clicked — process creation requested');

      // The process overview opens after the instance is created.
      await expect(page).toHaveURL(/\/process\/[0-9a-f-]+$/, { timeout: 15000 });
    });

    // ===== PHASE 5: WIZARD EXECUTION (Screen 8) =====
    currentPhase = 'WIZARD EXECUTION';
    log(`\n--- ${currentPhase} ---`);

    await test.step('Execute wizard steps (Spec 2.4.2)', async () => {
      logStep('Execute wizard');
      await page.getByRole('button', { name: 'Розпочати процес' }).click();
      await expect(page).toHaveURL(/\/wizard$/);
      await completeUpperLimbWizard(page, request, CONFIG.maxWizardSteps);
      await screenshot(page, '04-wizard-complete');
    });

    await test.step('Verify completion (Spec 2.6.1)', async () => {
      await expect(page).toHaveURL(/\/prosthetics\/process\/[0-9a-f-]+\/done$/);
      await screenshot(page, '05-final-state');
      await expect(page.getByRole('heading', { name: /завершено/i }).first()).toBeVisible();
    });

    // ===== SUMMARY =====
    currentPhase = 'SUMMARY';
    log(`\n--- TEST COMPLETE ---`);
    logStep(`Total: ${stepCounter} steps`);
  });
});
