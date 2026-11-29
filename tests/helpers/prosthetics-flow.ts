import { expect, type APIRequestContext, type Page } from '@playwright/test';
import { testUser } from './test-users';

/**
 * Shared API helpers for the prosthetics E2E specs.
 *
 * The flow is linear (no Quality Gate): these helpers drive an instance to
 * COMPLETED through the backend API so that a test leaves no active instance
 * behind (the "new process" review screen blocks orders that already have
 * an active process).
 */

const BASE = 'http://localhost:8085/api/prosthesis-manufacturing';
const AUTH = 'http://localhost:8085/api/auth/login';

/**
 * Upper-limb wizard steps are preceded by a standalone PPE screen (photos +
 * «Готово»); the step card is not rendered until it is confirmed. No-op for
 * every other route/template. Call it after opening the wizard and before
 * touching step fields.
 */
export async function dismissPpeScreen(page: Page, waitMs = 0): Promise<boolean> {
  const screen = page.getByTestId('ppe-screen');
  if (waitMs > 0) {
    await screen
      .first()
      .waitFor({ state: 'visible', timeout: waitMs })
      .catch(() => undefined);
  }
  if ((await screen.count()) === 0) return false;
  if (!(await screen.first().isVisible().catch(() => false))) return false;
  await page.getByRole('button', { name: 'Готово', exact: true }).click();
  await expect(screen).toHaveCount(0);
  return true;
}

const UL01_MEASUREMENT_STEP = 'e0000002-0000-0000-0000-000000000002';
const UL02_MEASUREMENT_STEP = 'e0000100-0000-0000-0000-000000000100';

async function login(request: APIRequestContext, login: string, password: string): Promise<string> {
  const res = await request.post(AUTH, { data: { login, password } });
  if (!res.ok()) {
    throw new Error(`Login failed for ${login}: HTTP ${res.status()}`);
  }
  return (await res.json()).token;
}

/**
 * Creates and starts an instance on a free order for an ACTIVE template name.
 * Returns the instance id; the caller owns the cleanup (complete or fail it).
 */
export async function createInstanceForTemplate(
  request: APIRequestContext,
  templateName: string,
): Promise<string> {
  const token = await login(request, testUser(7).login, testUser(7).password);
  const headers = { Authorization: `Bearer ${token}` };

  const [ordersRes, templatesRes] = await Promise.all([
    request.get(`${BASE}/orders`, { headers }),
    request.get(`${BASE}/templates`, { headers }),
  ]);
  if (!ordersRes.ok() || !templatesRes.ok()) {
    throw new Error('Failed to load orders or templates');
  }

  const orders = (await ordersRes.json()) as Array<{ id: string }>;
  const templates = (await templatesRes.json()) as Array<{
    id: string;
    name?: string;
    status: string;
  }>;

  const template = templates.find((t) => t.name === templateName && t.status === 'ACTIVE');
  if (!template) {
    throw new Error(`${templateName} is not ACTIVE`);
  }

  // Try each order until the backend accepts the create. A 400 "active
  // instance already exists" means another order is busy; the list endpoint is
  // paginated, so filtering by it would miss active instances beyond page 1.
  for (const order of orders) {
    const createRes = await request.post(`${BASE}/instances`, {
      headers,
      data: { orderId: order.id, templateId: template.id },
    });
    if (createRes.ok()) {
      const created = (await createRes.json()) as { id: string };
      const startRes = await request.post(`${BASE}/instances/${created.id}/start`, { headers });
      if (!startRes.ok()) {
        throw new Error(`Start instance failed: ${startRes.status()}: ${await startRes.text()}`);
      }
      return created.id;
    }
    const body = await createRes.text();
    if (createRes.status() === 400 && /active instance/i.test(body)) {
      continue;
    }
    throw new Error(`Create instance failed: ${createRes.status()}: ${body}`);
  }
  throw new Error(`No free order for ${templateName}`);
}

/** Builds a values payload for a snapshot step, satisfying required elements. */
export function buildValues(
  elements: Array<{ id: string; elementType: string; minValue?: number | null; maxValue?: number | null }> | undefined,
  stepType?: string,
  stepId?: string,
): string {
  const values: Record<string, unknown> = {};
  for (const element of elements ?? []) {
    if (element.elementType === 'CHECKBOX') {
      values[element.id] = true;
    } else if (element.elementType === 'NUMERIC_INPUT') {
      // Respect the element's min/max bounds (e.g. circumference 100–400)
      const min = element.minValue ?? 0;
      const max = element.maxValue;
      values[element.id] = max != null ? Math.round(min + (max - min) / 2) : 10;
    } else if (element.elementType === 'SIGNATURE_CAPTURE') {
      values[element.id] = 'Електронний підпис';
    } else {
      values[element.id] = 'test';
    }
  }
  // Phase 3: soft-liner step e0000029 — keep default as variant A (visual && tactile && !notRequired).
  const NOT_REQUIRED_KEY = 'f0000240-0000-0000-0000-000000000240';
  if (NOT_REQUIRED_KEY in values) {
    values[NOT_REQUIRED_KEY] = false;
  }
  if (stepType === 'MEASUREMENT') {
    // The measurement step collects values via the visual measurement forms
    // (not DB elements) and requires ≥3 diagram values. The step's only DB
    // element is a STEP_MESSAGE, so inject the values directly.
    for (const key of ['chest_circumference', 'axilla_circumference', 'forearm_circumference']) {
      values[key] = '180';
    }
    const isUl01 = stepId === UL01_MEASUREMENT_STEP;
    const isUl02 = stepId === UL02_MEASUREMENT_STEP;
    if (isUl01) {
      // UL-01 keeps its hardcoded ЗІЗ acknowledgment gate.
      values['ppe-measurement-non-sterile-gloves'] = true;
    }
    if (isUl01 || isUl02) {
      values['amputation_side'] = 'R';
      values['contralateral_forearm_length_mm'] = '250';
      values['contralateral_palm_circumference_mm'] = '210';
      values['epicondyle_cross_section_mm'] = '95';
      values['above_epicondyle_cross_section_mm'] = '100';
    }
  }
  return JSON.stringify(values);
}

/**
 * Drives an instance to COMPLETED via the backend API:
 * resume when paused → complete pending step executions (as the prosthetist test account) →
 * repeat until COMPLETED.
 */
export async function completeInstanceViaApi(request: APIRequestContext, instanceId: string): Promise<void> {
  const prosthetistToken = await login(request, testUser(7).login, testUser(7).password);
  const prosthetistHeaders = { Authorization: `Bearer ${prosthetistToken}` };

  for (let i = 0; i < 30; i++) {
    const instanceRes = await request.get(`${BASE}/instances/${instanceId}`, { headers: prosthetistHeaders });
    const instance = await instanceRes.json();

    if (instance.status === 'COMPLETED') {
      return;
    }

    if (instance.status === 'PAUSED' || instance.status === 'BLOCKED_PATIENT' || instance.status === 'BLOCKED_MATERIAL') {
      const resumeRes = await request.post(`${BASE}/instances/${instanceId}/resume`, { headers: prosthetistHeaders });
      if (!resumeRes.ok()) {
        throw new Error(`Resume failed: HTTP ${resumeRes.status()}`);
      }
      continue;
    }

    // IN_PROGRESS / NEW — complete the first pending step execution.
    const stepsRes = await request.get(`${BASE}/instances/${instanceId}/step-executions`, { headers: prosthetistHeaders });
    const steps = (await stepsRes.json()) as Array<{ id: string; stepId: string; status: string }>;
    const pending = steps.find((step) => step.status === 'IN_PROGRESS' || step.status === 'NOT_STARTED');
    if (!pending) {
      throw new Error(`No pending step execution (status=${instance.status})`);
    }
    const snapshotRes = await request.get(`${BASE}/instances/${instanceId}/snapshot`, { headers: prosthetistHeaders });
    const snapshot = await snapshotRes.json();
    const step = (snapshot.stages ?? [])
      .flatMap((stage: { steps?: Array<{ id: string; stepType?: string; elements: Array<{ id: string; elementType: string }> }> }) => stage.steps ?? [])
      .find((candidate: { id: string }) => candidate.id === pending.stepId);
    const completeRes = await request.post(`${BASE}/instances/${instanceId}/steps/${pending.id}/complete`, {
      headers: prosthetistHeaders,
      data: { values: buildValues(step?.elements, step?.stepType, step?.id) },
    });
    if (!completeRes.ok()) {
      throw new Error(`Step complete failed: HTTP ${completeRes.status()}: ${await completeRes.text()}`);
    }
  }

  throw new Error(`Instance ${instanceId} did not reach COMPLETED in time`);
}

/** Completes the instance's current (first pending) step execution via the API. */
export async function completeCurrentStepViaApi(
  request: APIRequestContext,
  instanceId: string,
): Promise<void> {
  const token = await login(request, testUser(7).login, testUser(7).password);
  const headers = { Authorization: `Bearer ${token}` };

  const stepsRes = await request.get(`${BASE}/instances/${instanceId}/step-executions`, {
    headers,
  });
  const steps = (await stepsRes.json()) as Array<{ id: string; stepId: string; status: string }>;
  const pending = steps.find((step) => step.status === 'IN_PROGRESS' || step.status === 'NOT_STARTED');
  if (!pending) {
    throw new Error(`No pending step execution for instance ${instanceId}`);
  }
  const snapshotRes = await request.get(`${BASE}/instances/${instanceId}/snapshot`, { headers });
  const snapshot = await snapshotRes.json();
  const step = (snapshot.stages ?? [])
    .flatMap((stage: { steps?: Array<{ id: string; stepType?: string; elements: Array<{ id: string; elementType: string }> }> }) => stage.steps ?? [])
    .find((candidate: { id: string }) => candidate.id === pending.stepId);
  const completeRes = await request.post(`${BASE}/instances/${instanceId}/steps/${pending.id}/complete`, {
    headers,
    data: { values: buildValues(step?.elements, step?.stepType, step?.id) },
  });
  if (!completeRes.ok()) {
    throw new Error(`Step complete failed: HTTP ${completeRes.status()}: ${await completeRes.text()}`);
  }
}

/** Clicks «Розпочати процес» when the wizard shows the NEW-instance start screen. */
export async function startProcessIfNeeded(page: Page): Promise<void> {
  const startButton = page.getByRole('button', { name: /Розпочати процес/ });
  if (await startButton.isVisible({ timeout: 3000 }).catch(() => false)) {
    await startButton.click();
    // Deterministic: the start screen must be gone once the process starts —
    // wait for the transition instead of a sleep.
    await expect(startButton).toBeHidden({ timeout: 10000 });
  }
}
