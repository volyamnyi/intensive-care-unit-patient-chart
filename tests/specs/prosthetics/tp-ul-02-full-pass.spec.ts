import { expect, test, type APIRequestContext } from '@playwright/test';
import { completeCurrentStepViaApi } from '../../helpers/prosthetics-flow';
import { testUser } from '../../helpers/test-users';

/**
 * #466 ([6/6]) — end-to-end acceptance pass for TP-UL-02.
 *
 * Drives a fresh prosthetist-owned instance through all 21 steps of the
 * TP-UL-02 route (template activated by prosth/040-activate-ul02.sql) and
 * asserts the instance reaches COMPLETED with no active execution.
 *
 * Runs under the serial `prosthetics-chromium` project.
 */
const BASE = 'http://localhost:8085/api/prosthesis-manufacturing';
const AUTH = 'http://localhost:8085/api/auth/login';

const ACTIVE_DUPLICATE_STATUSES = ['NEW', 'IN_PROGRESS', 'PAUSED', 'BLOCKED_PATIENT', 'BLOCKED_MATERIAL'];

async function login(request: APIRequestContext): Promise<string> {
  const res = await request.post(AUTH, { data: { login: testUser(7).login, password: testUser(7).password } });
  if (!res.ok()) throw new Error(`Login failed: HTTP ${res.status()}`);
  return (await res.json()).token;
}

async function createUl02Instance(request: APIRequestContext): Promise<string> {
  const token = await login(request);
  const headers = { Authorization: `Bearer ${token}` };

  const orders = (await (await request.get(`${BASE}/orders`, { headers })).json()) as Array<{ id: string }>;
  const templates = (await (await request.get(`${BASE}/templates`, { headers })).json()) as Array<{
    id: string; status: string; name?: string;
  }>;
  const instances = (await (await request.get(`${BASE}/instances`, { headers })).json()) as Array<{
    id: string; status: string; orderId: string;
  }>;

  const activeOrderIds = new Set(instances.filter((i) => ACTIVE_DUPLICATE_STATUSES.includes(i.status)).map((i) => i.orderId));
  const template = templates.find((t) => t.name === 'TP-UL-02' && t.status === 'ACTIVE');
  if (!template) throw new Error('TP-UL-02 is not ACTIVE (apply prosth/040-activate-ul02.sql first)');

  for (const order of orders) {
    if (activeOrderIds.has(order.id)) continue;
    const res = await request.post(`${BASE}/instances`, {
      headers,
      data: { orderId: order.id, templateId: template.id },
    });
    if (res.ok()) {
      const body = await res.json();
      await request.post(`${BASE}/instances/${body.id}/start`, { headers });
      return body.id;
    }
  }
  throw new Error('No free order available for a TP-UL-02 instance');
}

test.describe('TP-UL-02 full acceptance pass', () => {
  test('drives all 21 steps to COMPLETED', async ({ request }) => {
    const instanceId = await createUl02Instance(request);

    for (let i = 0; i < 25; i++) {
      const token = await login(request);
      const headers = { Authorization: `Bearer ${token}` };
      const inst = await (await request.get(`${BASE}/instances/${instanceId}`, { headers })).json();
      if (inst.status === 'COMPLETED') break;
      if (!inst.currentExecutionId) throw new Error('No active execution at step ' + (i + 1));
      await completeCurrentStepViaApi(request, instanceId);
    }

    const token = await login(request);
    const headers = { Authorization: `Bearer ${token}` };
    const final = await (await request.get(`${BASE}/instances/${instanceId}`, { headers })).json();
    expect(final.status).toBe('COMPLETED');
    expect(final.currentExecutionId ?? null).toBeNull();
  });
});