import { test, expect, Page } from '@playwright/test';
import { mkdirSync, existsSync, writeFileSync, appendFileSync } from 'fs';
import { completeUpperLimbWizard } from '../../helpers/upper-limb-wizard';
import { testUser } from '../../helpers/test-users';

// ============== CONFIGURATION ==============
const CONFIG = {
  screenshotDir: 'screenshots/prosthetics-spec-verification',
  bugReportFile: 'test-results/prosthetics-spec-bugs.json',
  logFile: 'test-results/prosthetics-spec-test-log.txt',
  maxWizardSteps: 50,
  baseUrl: 'http://localhost:5173',
};

// ============== BUG TRACKING ==============
interface BugReport {
  id: string;
  step: number;
  phase: string;
  severity: 'Critical' | 'Major' | 'Minor';
  description: string;
  expectedBehavior: string;
  actualBehavior: string;
  screenshot?: string;
  consoleErrors?: string[];
  networkErrors?: string[];
  timestamp: string;
}

const bugs: BugReport[] = [];
let stepCounter = 0;
let currentPhase = '';

// ============== LOGGING ==============
function log(message: string) {
  const timestamp = new Date().toISOString();
  const logMessage = `[${timestamp}] ${message}`;
  console.log(logMessage);

  const dir = 'test-results';
  if (!existsSync(dir)) mkdirSync(dir, { recursive: true });

  try {
    appendFileSync(CONFIG.logFile, logMessage + '\n');
  } catch {
    writeFileSync(CONFIG.logFile, logMessage + '\n');
  }
}

function logStep(action: string, details?: string) {
  stepCounter++;
  const message = `STEP ${stepCounter} [${currentPhase}]: ${action}${details ? ' | ' + details : ''}`;
  log(message);
  return stepCounter;
}

function reportBug(
  severity: 'Critical' | 'Major' | 'Minor',
  description: string,
  expectedBehavior: string,
  actualBehavior: string,
  screenshotPath?: string,
  consoleErrors?: string[]
) {
  const bug: BugReport = {
    id: `BUG-${String(bugs.length + 1).padStart(3, '0')}`,
    step: stepCounter,
    phase: currentPhase,
    severity,
    description,
    expectedBehavior,
    actualBehavior,
    screenshot: screenshotPath,
    consoleErrors,
    timestamp: new Date().toISOString(),
  };
  bugs.push(bug);
  log(`BUG REPORTED [${bug.id}] (${severity}): ${description}`);
}

// ============== SCREENSHOT HELPERS ==============
async function takeScreenshot(page: Page, name: string): Promise<string> {
  const dir = CONFIG.screenshotDir;
  if (!existsSync(dir)) mkdirSync(dir, { recursive: true });

  const filename = `${dir}/${String(stepCounter).padStart(3, '0')}-${name}.png`;
  await page.screenshot({ path: filename, fullPage: false });
  return filename;
}

// ============== CONSOLE & NETWORK MONITORING ==============
function setupPageMonitoring(page: Page, consoleErrors: string[], networkErrors: string[]) {
  page.on('console', msg => {
    if (msg.type() === 'error') {
      consoleErrors.push(msg.text());
    }
  });

  page.on('requestfailed', request => {
    networkErrors.push(`Failed: ${request.url()} - ${request.failure()?.errorText}`);
  });

  page.on('response', response => {
    if (response.status() >= 400) {
      networkErrors.push(`HTTP ${response.status()}: ${response.url()}`);
    }
  });
}

// ============== HELPER FUNCTIONS ==============
async function waitForPageLoad(page: Page) {
  await page.waitForLoadState('domcontentloaded', { timeout: 15000 }).catch(() => {});
}

// ============== TEST SUITE ==============
test.describe('Prosthetist Technical Chart — Specification Verification', () => {
  let consoleErrors: string[];
  let networkErrors: string[];

  test.beforeAll(async () => {
    const dir = 'test-results';
    if (!existsSync(dir)) mkdirSync(dir, { recursive: true });
    writeFileSync(CONFIG.logFile, `=== Prosthetics Specification Verification Test Log - ${new Date().toISOString()} ===\n\n`);
    log('Test suite started');
    log(`Configuration: maxWizardSteps=${CONFIG.maxWizardSteps}`);
  });

  // This suite drives the seed-bound journey (stub patients 900001/900002,
  // seed orders/templates). Against the MIS stub it is always runnable: the
  // roster carries eligible candidates (dept 19/27/37 + docs 120/121 + seed
  // local orders), so an empty candidate list is a real failure, not absent
  // data.
  test.beforeAll(async ({ request }) => {
    const loginRes = await request.post('http://localhost:8085/api/auth/login', {
      data: { login: testUser(7).login, password: testUser(7).password },
    });
    expect(loginRes.ok()).toBeTruthy();
    const token = (await loginRes.json()).token as string;
    const res = await request.get(
      'http://localhost:8085/api/prosthesis-manufacturing/patients/candidates',
      { headers: { Authorization: `Bearer ${token}` } },
    );
    expect(res.ok()).toBeTruthy();
    const candidates = (await res.json()) as Array<unknown>;
    expect(
      Array.isArray(candidates) && candidates.length > 0,
      'MIS stub must yield eligible prosthetics candidates (seed orders + stub docs)',
    ).toBeTruthy();
  });

  test.afterAll(async () => {
    const dir = 'test-results';
    if (!existsSync(dir)) mkdirSync(dir, { recursive: true });
    writeFileSync(CONFIG.bugReportFile, JSON.stringify(bugs, null, 2));

    log(`\n=== TEST SUITE COMPLETED ===`);
    log(`Total steps executed: ${stepCounter}`);
    log(`Total bugs reported: ${bugs.length}`);
    log(`  - Critical: ${bugs.filter(b => b.severity === 'Critical').length}`);
    log(`  - Major: ${bugs.filter(b => b.severity === 'Major').length}`);
    log(`  - Minor: ${bugs.filter(b => b.severity === 'Minor').length}`);
  });

  // ================================================================
  // MAIN E2E TEST: Complete workflow verification against specification
  // ================================================================
  test('Complete specification verification: All phases (1-6) with full validation', async ({ page, request }) => {
    // The full six-phase walkthrough (with per-step screenshots) sits close to
    // five minutes on CI runners; the Phase C suite additions shifted queue
    // timing past the old budget. Ten minutes covers worst-case variance.
    test.setTimeout(600000);
    consoleErrors = [];
    networkErrors = [];
    setupPageMonitoring(page, consoleErrors, networkErrors);

    // ============== QUICK LOGIN (Skip detailed auth validation) ==============
    currentPhase = 'LOGIN';
    log(`\n--- ${currentPhase} ---`);

    await test.step('Quick login as prosthetist', async () => {
      logStep('Quick login as prosthetist test account');
      await page.goto(`${CONFIG.baseUrl}/login`);
      await page.waitForSelector('#login', { timeout: 10000 });
      await page.locator('#login').fill(testUser(7).login);
      await page.locator('#password').fill(testUser(7).password);
      await page.getByRole('button', { name: 'Увійти' }).click();
      
      // Wait for navigation (may go to /select first)
      await page.waitForURL(/\/(prosthetics|select)/, { timeout: 15000 });
      
      // If on select page, navigate to prosthetics via the module card
      // (SPA navigation — page.goto here races the post-login router redirect)
      if (page.url().includes('/select')) {
        log('On select page, navigating to prosthetics');
        await page.getByText('Виробництво протезів', { exact: true }).first().click();
        await page.waitForURL('**/prosthetics**', { timeout: 10000 });
      }
      
      await takeScreenshot(page, '01-logged-in');
      log(`✓ Logged in successfully, on: ${page.url()}`);
    });

    // ============== PHASE 2: DASHBOARD (Screen 2) ==============
    currentPhase = 'PHASE 2: DASHBOARD (Screen 2)';
    log(`\n--- ${currentPhase} ---`);

    await test.step('2.1 Verify Dashboard UI Elements (Spec 2.2)', async () => {
      logStep('Verify all dashboard UI elements per spec 2.2');

      // Header elements
      const header = page.locator('header, [class*="header"], [class*="navbar"]').first();
      await expect(header).toBeVisible({ timeout: 10000 });
      log('✓ Header visible');

      // New Process button (Quick Action)
      const newProcessButton = page.getByRole('button', { name: /Новий процес/i }).or(page.getByText(/Новий процес/i)).first();
      await expect(newProcessButton).toBeVisible({ timeout:5000 });
      log('✓ "Новий процес" button visible');

      await takeScreenshot(page, '06-dashboard-full');

      // Statistics cards (Spec 2.2)
      const statsCards = await page.getByText(/Активні|Призупинені|Завершені|Провалені/i).count();
      if (statsCards >= 4) {
        log(`✓ Statistics cards visible (${statsCards} found)`);
      } else {
        log(`⚠ Only ${statsCards}/4 statistics cards found`);
      }

      const table = page.getByRole('table');
      const empty = page.getByText('Немає процесів за поточним фільтром');
      await expect(table.or(empty)).toBeVisible({ timeout: 15000 });
      if (await table.isVisible()) {
        for (const name of ['Процес', 'Пацієнт', 'Замовлення', 'Шаблон', 'Статус']) {
          await expect(table.getByRole('columnheader', { name, exact: true })).toBeVisible();
        }
      }
    });

    await test.step('2.2 Test filter tabs (Spec 2.2)', async () => {
      logStep('Test all filter tabs per spec 2.2');

      const filterTabs = ['Всі', 'Активні', 'Призупинені', 'Завершені', 'Провалені'];
      for (const tabName of filterTabs) {
        const tab = page.getByRole('tab', { name: tabName }).or(page.getByText(tabName)).first();
        if (await tab.isVisible({ timeout: 2000 }).catch(() => false)) {
          await tab.click();
          log(`✓ Filter tab "${tabName}" clicked`);
        } else {
          log(`⚠ Filter tab "${tabName}" not found`);
        }
      }

      // Reset to "Всі"
      const allTab = page.getByText('Всі').first();
      if (await allTab.isVisible({ timeout: 2000 }).catch(() => false)) {
        await allTab.click();
      }
      await takeScreenshot(page, '07-dashboard-filters-tested');
    });

    await test.step('2.3 Test search functionality (Spec 2.2)', async () => {
      logStep('Test search functionality per spec 2.2');

      const searchInput = page.getByPlaceholder(/Пошук/i).or(page.locator('input[type="search"], input[placeholder*="пошук" i]').first());
      if (await searchInput.isVisible({ timeout: 5000 }).catch(() => false)) {
        await searchInput.fill('ПВ-26');
        log('✓ Search executed with "ПВ-26"');
        await takeScreenshot(page, '08-search-results');

        // Clear search (client-side filter re-renders synchronously)
        await searchInput.fill('');
      } else {
        log('⚠ Search input not found');
      }
    });

    // ============== PHASE 3: CREATING NEW PROCESS (Screens 3-6) ==============
    currentPhase = 'PHASE 3: NEW PROCESS CREATION (Screens 3-6)';
    log(`\n--- ${currentPhase} ---`);

    // ----- Screen 3: Patient Selection (Spec 2.3.1) -----
    await test.step('3.1 Navigate to Patient Selection (Spec 2.3.1)', async () => {
      logStep('Click "Новий процес" to navigate to patient selection');

      const newProcessButton = page.getByRole('button', { name: /Новий процес/i }).or(page.getByText(/Новий процес/i)).first();
      await newProcessButton.click();

      await page.waitForURL('**/prosthetics/new/**', { timeout: 15000 });
      await waitForPageLoad(page);
      await takeScreenshot(page, '09-patient-selection');

      log(`✓ Navigated to patient selection: ${page.url()}`);
    });

    await test.step('3.2 Verify Patient Selection UI (Spec 2.3.1)', async () => {
      logStep('Verify patient selection screen elements per spec 2.3.1');

      // Step indicator (Крок 1 з 3)
      const stepIndicator = await page.getByText(/Крок 1 з 3/i).isVisible({ timeout: 5000 }).catch(() => false);
      if (stepIndicator) {
        log('✓ Step indicator "Крок 1 з 3" visible');
      } else {
        reportBug('Minor', 'Step indicator "Крок 1 з 3" not visible', 'Screen should show "Крок 1 з 3"', 'Step indicator not found');
      }

      // Search input
      const searchInput = page.getByPlaceholder(/Пошук|ПІБ|ID/i).or(page.locator('input[type="text"], input[type="search"]').first());
      await expect(searchInput.first()).toBeVisible({ timeout: 10000 });
      log('✓ Patient search input visible');

      // Empty state message (initial)
      const emptyState = await page.getByText(/Введіть|Порожньо|Немає результатів/i).isVisible({ timeout: 3000 }).catch(() => false);
      if (emptyState) {
        log('✓ Empty state message visible (initial state)');
      }

      // "Далі" button (should be disabled initially)
      const nextButton = page.getByRole('button', { name: /Далі/i }).first();
      const nextDisabled = await nextButton.isDisabled({ timeout: 3000 }).catch(() => false);
      if (nextDisabled) {
        log('✓ "Далі" button disabled (Hard Block working - no patient selected)');
      } else {
        reportBug('Major', '"Далі" button should be disabled when no patient selected', 'Hard Block: cannot proceed without selection', '"Далі" button is enabled without selection');
      }

      await takeScreenshot(page, '10-patient-selection-ui');
    });

    await test.step('3.3 Search for patient (Spec 2.3.1)', async () => {
      logStep('Search for patient "Сніжко"');

      const searchInput = page.getByPlaceholder(/Пошук|ПІБ|ID/i).or(page.locator('input[type="text"], input[type="search"]').first());
      await searchInput.first().fill('Сніжко');

      await expect(page.getByRole('row').filter({ hasText: 'Сніжко Іван Петрович' })).toBeVisible();
      await takeScreenshot(page, '11-patient-search-results');
    });

    await test.step('3.4 Test empty search result (Spec 2.3.1)', async () => {
      logStep('Test search with no matching results');

      const searchInput = page.getByPlaceholder(/Пошук|ПІБ|ID/i).or(page.locator('input[type="text"], input[type="search"]').first());
      await searchInput.first().fill('ZZZZZZZZZZZ');

      await expect(page.getByText('Пацієнтів не знайдено', { exact: true })).toBeVisible();
      await expect(page.getByRole('row').filter({ hasText: 'Сніжко Іван Петрович' })).toHaveCount(0);
      await takeScreenshot(page, '12-patient-search-empty');
      await searchInput.first().fill('Сніжко');
    });

    await test.step('3.5 Select patient (Spec 2.3.1)', async () => {
      logStep('Select patient from search results');

      const patient = page.getByRole('row').filter({ hasText: 'Сніжко Іван Петрович' });
      await patient.getByRole('button', { name: 'Обрати' }).click();
      await expect(page).toHaveURL(/select-order/);
      await takeScreenshot(page, '13-patient-selected');
    });

    await test.step('3.6 Navigate to Order Selection (Spec 2.3.2)', async () => {
      await waitForPageLoad(page);
      await takeScreenshot(page, '14-order-selection');
    });

    await test.step('3.7 Verify Order Selection UI (Spec 2.3.2)', async () => {
      logStep('Verify order selection screen elements per spec 2.3.2');

      // Step indicator (Крок 2 з 3)
      const stepIndicator = await page.getByText(/Крок 2 з 3/i).isVisible({ timeout: 5000 }).catch(() => false);
      if (stepIndicator) {
        log('✓ Step indicator "Крок 2 з 3" visible');
      }

      // Patient context card (Sticky Header)
      const patientContext = await page.getByText(/Пацієнт|Сніжко/i).first().isVisible({ timeout: 5000 }).catch(() => false);
      if (patientContext) {
        log('✓ Patient context card visible (sticky header)');
      } else {
        reportBug('Minor', 'Patient context card not visible', 'Screen should show patient info in sticky header', 'Patient context not found');
      }

      // Orders table
      const table = page.getByRole('table').or(page.locator('table')).first();
      const tableVisible = await table.isVisible({ timeout: 5000 }).catch(() => false);
      if (tableVisible) {
        const rows = await page.locator('tbody tr').count();
        log(`✓ Orders table visible with ${rows} orders`);

        // Verify table columns (Spec 2.3.2)
        const headers = await page.locator('th').allTextContents();
        log(`  Table headers: ${headers.join(', ')}`);
      } else {
        reportBug('Major', 'Orders table not visible', 'Screen should show orders table', 'Table not found');
      }

      await takeScreenshot(page, '15-order-selection-ui');
    });

    await test.step('3.8 Select order (Spec 2.3.2)', async () => {
      logStep('Select order from the list');

      await page.getByTestId('mis-order-documents').getByRole('row')
        .filter({ hasText: 'Замовлення на протез верхньої кінцівки' })
        .getByRole('button', { name: 'Обрати' }).click();

      await takeScreenshot(page, '16-order-selected');
    });

    // ----- Screen 5: Order Review (Spec 2.3.3) -----
    await test.step('3.9 Navigate to Order Review (Spec 2.3.3)', async () => {
      logStep('Navigate to order review screen');

      // Provisioning the MIS order navigates automatically once the request succeeds.
      await expect(page).toHaveURL(/\/prosthetics\/new\/review-order$/, { timeout: 15000 });
      await expect(page.getByRole('heading', { name: 'Перевірка замовлення' })).toBeVisible();
      await takeScreenshot(page, '17-order-review');
    });

    await test.step('3.10 Verify Order Review UI (Spec 2.3.3)', async () => {
      logStep('Verify order review screen elements per spec 2.3.3');

      // Step indicator (Крок 3 з 3)
      const stepIndicator = await page.getByText(/Крок 3 з 3/i).isVisible({ timeout: 5000 }).catch(() => false);
      if (stepIndicator) {
        log('✓ Step indicator "Крок 3 з 3" visible');
      }

      // Left panel - Patient info (Spec 2.3.3 Section 1)
      const patientInfo = await page.getByText(/ПІБ|Дата народження|Стать/i).first().isVisible({ timeout: 5000 }).catch(() => false);
      if (patientInfo) {
        log('✓ Patient info panel visible');
      }

      // Central panel - PDF viewer (Spec 2.3.3)
      const pdfViewer = await page.locator('iframe, embed, [class*="pdf"], [class*="viewer"]').first().isVisible({ timeout: 5000 }).catch(() => false);
      if (pdfViewer) {
        log('✓ PDF viewer visible');
      } else {
        reportBug('Minor', 'PDF viewer not visible', 'Screen should show embedded PDF viewer', 'PDF viewer not found');
      }

      // Right panel - Materials (Spec 2.3.3)
      const materialsPanel = await page.getByText(/Специфікація матеріалів|Матеріали/i).first().isVisible({ timeout: 3000 }).catch(() => false);
      if (materialsPanel) {
        log('✓ Materials panel visible');
      }

      // "Старт" button (should be disabled until PDF loads - Hard Block)
      const startButton = page.getByRole('button', { name: /Старт/i }).first();
      const startVisible = await startButton.isVisible({ timeout: 3000 }).catch(() => false);
      if (startVisible) {
        log('✓ "Старт" button visible');
      }

      await takeScreenshot(page, '18-order-review-ui');
    });

    await test.step('3.11 Pick the technology route and start (Spec 2.3.3/2.3.4)', async () => {
      logStep('Pick the route on the review screen, then click "Старт"');

      const routeGroup = page.getByRole('radiogroup', { name: 'Технологічні маршрути' });
      const route = routeGroup.getByRole('radio', { name: /TP-UL-01/ });
      await expect(route).toBeVisible({ timeout: 15000 });
      await routeGroup.locator('label').filter({ has: page.getByRole('radio', { name: /TP-UL-01/ }) }).click();
      await expect(route).toBeChecked();
      const startButton = page.getByRole('button', { name: 'Старт', exact: true });
      await expect(startButton).toBeEnabled({ timeout: 15000 });
      await startButton.click();
      log('✓ "Старт" clicked');
      await takeScreenshot(page, '19-after-start');
    });

    // ----- Process creation (no separate template screen, #449/#453) -----
    await test.step('3.12 Verify process creation from review (Spec 2.3.4)', async () => {
      logStep('Verify the process opened and the retired template screen is gone');

      await expect(page).toHaveURL(/\/prosthetics\/process\/[0-9a-f-]+/, { timeout: 15000 });
      expect(page.url()).not.toContain('select-template');
      log(`✓ Process URL: ${page.url()}`);

      await waitForPageLoad(page);
      await takeScreenshot(page, '20-process-created');
    });

    // ============== PHASE 4: PROCESS EXECUTION (Screens 7-8) ==============
    currentPhase = 'PHASE 4: PROCESS EXECUTION (Screens 7-8)';
    log(`\n--- ${currentPhase} ---`);

    await test.step('4.1 Navigate to Process/Tech Card Overview (Screen 7)', async () => {
      logStep('Navigate to process overview screen');

      const currentUrl = page.url();
      log(`Current URL after template selection: ${currentUrl}`);

      // Check if on process page
      if (currentUrl.includes('/prosthetics/process/')) {
        log('✓ On process page');
      } else {
        // Try to navigate to process page
        await page.goto(`${CONFIG.baseUrl}/prosthetics`);

        // Find and click on the new process
        const openButton = page.getByRole('button', { name: /Відкрити|Переглянути/i }).first();
        if (await openButton.isVisible({ timeout: 5000 }).catch(() => false)) {
          await openButton.click();
        }
      }

      await takeScreenshot(page, '23-process-overview');
    });

    await test.step('4.2 Verify Tech Card Overview UI (Spec 2.4.1)', async () => {
      logStep('Verify tech card overview screen elements per spec 2.4.1');

      // Check for process structure (left panel)
      const structureTree = await page.getByText(/Етап|Крок|Stage|Step/i).first().isVisible({ timeout: 5000 }).catch(() => false);
      if (structureTree) {
        log('✓ Process structure tree visible');
      }

      // Check for BPMN diagram (center panel)
      const diagram = await page.locator('[class*="diagram"], [class*="bpmn"], [class*="flow"]').first().isVisible({ timeout: 3000 }).catch(() => false);
      if (diagram) {
        log('✓ Process diagram visible');
      }

      // Check for metadata (right panel)
      const metadata = await page.getByText(/Пацієнт|Замовлення|Виконавець/i).first().isVisible({ timeout: 3000 }).catch(() => false);
      if (metadata) {
        log('✓ Process metadata visible');
      }

      // "Розпочати процес" button
      const startProcessButton = page.getByRole('button', { name: /Розпочати|Почати/i }).first();
      const startVisible = await startProcessButton.isVisible({ timeout: 3000 }).catch(() => false);
      if (startVisible) {
        log('✓ "Розпочати процес" button visible');
      }

      await takeScreenshot(page, '24-tech-card-overview-ui');
    });

    await test.step('4.3 Start process / Navigate to Wizard (Screen 8)', async () => {
      logStep('Start process to navigate to wizard execution');

      await page.getByRole('button', { name: 'Розпочати процес' }).click();
      await expect(page).toHaveURL(/\/wizard$/);
      await takeScreenshot(page, '25-wizard-start');
    });

    await test.step('4.4 Execute Wizard Steps (Spec 2.4.2)', async () => {
      await completeUpperLimbWizard(page, request, CONFIG.maxWizardSteps,
        step => takeScreenshot(page, `26-wizard-step-${step}`));
    });

    // ============== PHASE 5: FINAL STEPS (linear flow) ==============
    currentPhase = 'PHASE 5: FINAL STEPS';
    log(`\n--- ${currentPhase} ---`);

    await test.step('5.1 Confirm linear progress', async () => {
      logStep('Confirm the flow stays linear');

      await takeScreenshot(page, '27-mid-flow');
      const url = page.url();
      log(`Current URL: ${url}`);
      if (url.includes('/done')) {
        log('Process completed directly through the linear wizard');
      } else {
        log('Wizard still in progress — API completion follows');
      }

      await takeScreenshot(page, '28-mid-flow-done');
    });

    await test.step('5.2 Verify completion after reload', async () => {
      await page.reload();
      await expect(page).toHaveURL(/\/done$/);
    });

    // ============== PHASE 6: COMPLETION (Screens 11-15) ==============
    currentPhase = 'PHASE 6: COMPLETION (Screens 11-15)';
    log(`\n--- ${currentPhase} ---`);

    await test.step('6.1 Verify Process Completion (Spec 2.6.1)', async () => {
      logStep('Verify completion state per spec 2.6.1');

      const url = page.url();
      log(`Final URL: ${url}`);

      // Check for completion indicators
      const isDone = url.includes('/done');
      const isFailed = url.includes('/failed');
      const hasSuccessText = await page.getByText(/успішно завершено|Процес завершено|Завершено/i).isVisible({ timeout: 3000 }).catch(() => false);

      if (isDone || hasSuccessText) {
        log('Process completed successfully!');
        await takeScreenshot(page, '29-process-completed');

        // Verify completion screen elements (Spec 2.6.1)
        const processInfo = await page.getByText(/Пацієнт|Замовлення/i).first().isVisible({ timeout: 3000 }).catch(() => false);
        if (processInfo) {
          log('✓ Process info visible on completion screen');
        }

        const exportButton = page.getByRole('button', { name: /Експорт|PDF/i }).first();
        if (await exportButton.isVisible({ timeout: 3000 }).catch(() => false)) {
          log('✓ Export PDF button visible');
        }

      } else if (isFailed) {
        reportBug('Major', 'Process ended in failed state', 'Process should complete successfully with valid input', 'Process ended in /failed state', await takeScreenshot(page, 'bug-process-failed'));
      } else {
        log(`⚠ Final state unclear - URL: ${url}`);
      }
    });

    await test.step('6.2 Navigate back to Dashboard (Spec 2.6.1)', async () => {
      logStep('Navigate back to dashboard');

      // Click return button or navigate
      const returnButton = page.getByRole('button', { name: /Повернутися|Панель управління|Dashboard/i }).first();
      if (await returnButton.isVisible({ timeout: 3000 }).catch(() => false)) {
        await returnButton.click();
      } else {
        await page.goto(`${CONFIG.baseUrl}/prosthetics`);
      }

      await takeScreenshot(page, '30-back-to-dashboard');
      log('✓ Navigated to dashboard');
    });

    // ============== FINAL SUMMARY ==============
    currentPhase = 'VERIFICATION COMPLETE';
    await test.step('Final verification summary', async () => {
      logStep('Final test summary');
      await takeScreenshot(page, '31-test-complete');

      log('\n========================================');
      log('SPECIFICATION VERIFICATION SUMMARY');
      log('========================================');
      log(`Total steps executed: ${stepCounter}`);
      log(`Total bugs reported: ${bugs.length}`);
      log(`  Critical: ${bugs.filter(b => b.severity === 'Critical').length}`);
      log(`  Major: ${bugs.filter(b => b.severity === 'Major').length}`);
      log(`  Minor: ${bugs.filter(b => b.severity === 'Minor').length}`);
      expect(bugs.filter(bug => bug.severity !== 'Minor')).toEqual([]);
      log(`Console errors: ${consoleErrors.length}`);
      log(`Network errors: ${networkErrors.length}`);
      log('========================================');
    });
  });
});
